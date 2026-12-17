/*
 *
 *  * Copyright (C) 2025 Artur Skowroński
 *  * This file is part of kNES, a fork of vNES (GPLv3) rewritten in Kotlin.
 *  *
 *  * vNES was originally developed by Brian F. R. (bfirsh) and released under the GPL-3.0 license.
 *  * This project is a reimplementation and extension of that work.
 *  *
 *  * kNES is licensed under the GNU General Public License v3.0.
 *  * See the LICENSE file for more details.
 *
 */

package knes.emulator.mappers

import knes.emulator.NES
import knes.emulator.cpu.CPU
import knes.emulator.rom.ROMData

/**
 * MMC5 (Mapper 5) - Nintendo's ExROM boards.
 *
 * Used by Castlevania III (US), Just Breed, Metal Slader Glory, Uncharted Waters and
 * Koei's strategy games.
 *
 * Features:
 * - PRG-ROM: switchable in 8KB, 16KB or 32KB banks, four modes ($5100, $5114-$5117)
 * - PRG-RAM: 64KB in 8KB banks at $6000-$7FFF ($5113), and mappable in place of ROM
 *   anywhere in $8000-$DFFF; writable only when unlocked ($5102, $5103)
 * - 8x8 -> 16 bit multiplier ($5205, $5206)
 *
 * The registers live at $5000-$5BFF. All but a few are write-only, and reading one of
 * those returns open bus, approximated here by the high byte of the address.
 *
 * Reference: https://www.nesdev.org/wiki/MMC5
 */
class MapperMMC5(nes: NES) : MapperDefault(nes) {

    // Configuration ($5100-$5103). Reset values as the hardware has them: 8KB PRG
    // banks, and PRG-RAM locked.
    private var prgMode: Int = 3
    private var ramProtect1: Int = 1
    private var ramProtect2: Int = 2

    // PRG bank registers $5113-$5117. Only $5117 has a defined power-on value: the last
    // bank, which is where every game keeps its reset vector. The other ROM registers
    // are given the same.
    private val prgRegs: IntArray = intArrayOf(0x00, 0xFF, 0xFF, 0xFF, 0xFF)

    // Multiplier operands ($5205, $5206)
    private var multiplicand: Int = 0
    private var multiplier: Int = 0

    // PRG-RAM. Boards carried none, 8KB, 16KB or 32KB; 64KB is a superset of them all,
    // because no game reads a bank back through a number other than the one it wrote.
    private val prgRam: ShortArray = ShortArray(PRG_RAM_SIZE)

    // What each 8KB window of $6000-$FFFF currently shows. The contents are copied
    // into CPU memory when the mapping changes, as the other mappers do it, so
    // anything that reads CPU memory directly sees the banks the game sees.
    private val windowIsRam: BooleanArray = BooleanArray(WINDOWS)
    private val windowBank: IntArray = IntArray(WINDOWS) { UNMAPPED }

    private var prgBankCount: Int = 0

    override fun loadROM(romData: ROMData?) {
        this.rom = romData

        if (!rom!!.isValid() || rom!!.getRomBankCount() < 1) {
            return
        }

        prgBankCount = rom!!.getRomBankCount() * 2

        // Map the power-on banks: with $5114-$5117 at $FF that is the last 8KB of the
        // ROM in every window, so the reset vector is in reach whatever the game does
        // first.
        windowBank.fill(UNMAPPED)
        updatePRGBanks()

        // Trigger reset
        cpu!!.requestIrq(CPU.IRQ_RESET)
    }

    override fun write(address: Int, value: Short) {
        if (address < 0x5000) {
            // RAM and the console's own registers — use default handling
            super.write(address, value)
            return
        }

        val data = value.toInt() and 0xFF

        if (address >= 0x6000) {
            writePRG(address, data)
            return
        }

        when (address) {
            0x5100 -> {
                prgMode = data and 0x03
                updatePRGBanks()
            }
            0x5102 -> ramProtect1 = data and 0x03
            0x5103 -> ramProtect2 = data and 0x03
            0x5113, 0x5114, 0x5115, 0x5116, 0x5117 -> {
                prgRegs[address - 0x5113] = data
                updatePRGBanks()
            }
            0x5205 -> multiplicand = data
            0x5206 -> multiplier = data
        }
    }

    override fun load(address: Int): Short {
        val addr = address and 0xFFFF

        if (addr >= 0x6000) {
            // PRG-ROM or PRG-RAM, whichever is mapped
            return cpuMemArray!![addr]
        }
        if (addr < 0x5000) {
            return super.load(addr)
        }

        return when (addr) {
            0x5205 -> (multiplicand * multiplier) and 0xFF
            0x5206 -> (multiplicand * multiplier) shr 8
            else -> addr shr 8 // write-only or unused: open bus
        }.toShort()
    }

    /** A write to $6000-$FFFF: stored if RAM is mapped there and unlocked, otherwise lost. */
    private fun writePRG(address: Int, data: Int) {
        val window = (address - 0x6000) shr 13
        if (!windowIsRam[window]) return
        // Both registers have to hold their key at once, so a crashing game cannot
        // scribble over a save by accident.
        if (ramProtect1 != 0x02 || ramProtect2 != 0x01) return

        val bank = windowBank[window]
        val offset = address and 0x1FFF
        prgRam[(bank shl 13) + offset] = data.toShort()

        // The same bank can be showing through more than one window
        for (w in 0 until WINDOWS) {
            if (windowIsRam[w] && windowBank[w] == bank) {
                cpuMem.mem[0x6000 + (w shl 13) + offset] = data.toShort()
            }
        }
    }

    private fun updatePRGBanks() {
        if (rom == null) return

        // $6000-$7FFF is always RAM
        mapWindow(0, true, prgRegs[0])

        when (prgMode) {
            0 -> {
                // One 32KB ROM bank; the low two bits of $5117 are ignored
                val bank = prgRegs[4] and 0x7C
                for (i in 0..3) mapWindow(1 + i, false, bank or i)
            }
            1 -> {
                // 16KB ROM/RAM at $8000, 16KB ROM at $C000
                map16kWindow(1, prgRegs[2])
                val bank = prgRegs[4] and 0x7E
                mapWindow(3, false, bank)
                mapWindow(4, false, bank or 1)
            }
            2 -> {
                // 16KB ROM/RAM at $8000, 8KB ROM/RAM at $C000, 8KB ROM at $E000
                map16kWindow(1, prgRegs[2])
                map8kWindow(3, prgRegs[3])
                mapWindow(4, false, prgRegs[4])
            }
            3 -> {
                // 8KB ROM/RAM at $8000, $A000 and $C000, 8KB ROM at $E000
                map8kWindow(1, prgRegs[1])
                map8kWindow(2, prgRegs[2])
                map8kWindow(3, prgRegs[3])
                mapWindow(4, false, prgRegs[4])
            }
        }
    }

    /** Bit 7 of a bank register chooses ROM (1) or RAM (0). */
    private fun map8kWindow(window: Int, reg: Int) {
        mapWindow(window, (reg and 0x80) == 0, reg)
    }

    /** A 16KB bank ignores bit 0 of its register; the address line picks the half. */
    private fun map16kWindow(window: Int, reg: Int) {
        val isRam = (reg and 0x80) == 0
        mapWindow(window, isRam, reg and 0xFE)
        mapWindow(window + 1, isRam, reg or 0x01)
    }

    private fun mapWindow(window: Int, isRam: Boolean, reg: Int) {
        val bank = if (isRam) reg and (PRG_RAM_BANKS - 1) else (reg and 0x7F) % prgBankCount
        if (windowIsRam[window] == isRam && windowBank[window] == bank) return

        windowIsRam[window] = isRam
        windowBank[window] = bank

        val address = 0x6000 + (window shl 13)
        if (isRam) {
            System.arraycopy(prgRam, bank shl 13, cpuMem.mem, address, 0x2000)
        } else {
            load8kRomBank(bank, address)
        }
    }

    override fun reset() {
        super.reset()
        // What the MMC5 does when it detects a reset: these and nothing else
        prgMode = 3
        ramProtect1 = 1
        ramProtect2 = 2
        prgRegs[4] = 0xFF
        updatePRGBanks()
    }

    companion object {
        /** 8KB windows in $6000-$FFFF. */
        private const val WINDOWS: Int = 5

        private const val PRG_RAM_BANKS: Int = 8
        private const val PRG_RAM_SIZE: Int = PRG_RAM_BANKS * 0x2000

        private const val UNMAPPED: Int = -1
    }
}
