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
import knes.emulator.Tile
import knes.emulator.cpu.CPU
import knes.emulator.ppu.PpuBusExtension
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
 * - CHR-ROM: switchable in 1KB, 2KB, 4KB or 8KB banks ($5101, $5120-$5127, $5130),
 *   with a second set of banks for the background when sprites are 8x16 ($5128-$512B)
 * - Scanline counter with IRQ ($5203, $5204), and the "in frame" flag
 * - 8x8 -> 16 bit multiplier ($5205, $5206)
 *
 * The registers live at $5000-$5BFF. All but a few are write-only, and reading one of
 * those returns open bus, approximated here by the high byte of the address.
 *
 * A cartridge with CHR-RAM instead of CHR-ROM gets 8KB of it, unbanked. No licensed
 * game was built that way.
 *
 * Reference: https://www.nesdev.org/wiki/MMC5
 */
class MapperMMC5(nes: NES) : MapperDefault(nes), PpuBusExtension {

    // Configuration ($5100-$5103). Reset values as the hardware has them: 8KB PRG
    // banks, and PRG-RAM locked.
    private var prgMode: Int = 3
    private var chrMode: Int = 0
    private var ramProtect1: Int = 1
    private var ramProtect2: Int = 2

    // PRG bank registers $5113-$5117. Only $5117 has a defined power-on value: the last
    // bank, which is where every game keeps its reset vector. The other ROM registers
    // are given the same.
    private val prgRegs: IntArray = intArrayOf(0x00, 0xFF, 0xFF, 0xFF, 0xFF)

    // CHR bank registers: $5120-$5127 are set A, $5128-$512B set B. Each holds ten
    // bits, a 1KB page number. How the byte written fills those bits depends on the
    // CHR mode at the time, and so does which of them the mode in force later uses —
    // the rest come straight from the PPU's address lines.
    private val chrRegs: IntArray = IntArray(12)
    private var chrHigh: Int = 0 // $5130
    private var lastChrSetB: Boolean = false

    // What the MMC5 has overheard of the PPU's own registers
    private var sprites8x16: Boolean = false // $2000 bit 5
    private var substitutions: Boolean = false // $2001 bits 3 and 4: rendering is on

    // Scanline counter ($5203, $5204). The MMC5 counts the scanlines it sees the PPU
    // fetch, starting from zero at the first, and raises "pending" when the count
    // reaches the target. Pending reaches the CPU only while the IRQ is enabled.
    private var irqTarget: Int = 0
    private var irqEnabled: Boolean = false
    private var irqPending: Boolean = false
    private var inFrame: Boolean = false
    private var scanlineCounter: Int = 0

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

    // What each 1KB of the pattern tables shows. Sprites always read set A and find it
    // in the PPU's own tiles. The background reads set B once sprites are 8x16, and
    // $2007 reads whichever set was written last, so those two are kept apart.
    private val spritePages: IntArray = IntArray(8) { UNMAPPED }
    private val backgroundPages: IntArray = IntArray(8) { UNMAPPED }
    private val dataPages: IntArray = IntArray(8) { UNMAPPED }
    private val backgroundTiles: Array<Tile?> = arrayOfNulls(512)

    private var prgBankCount: Int = 0
    private var chrPageCount: Int = 0

    override fun loadROM(romData: ROMData?) {
        this.rom = romData

        if (!rom!!.isValid() || rom!!.getRomBankCount() < 1) {
            return
        }

        prgBankCount = rom!!.getRomBankCount() * 2
        chrPageCount = rom!!.getVromBankCount() * 4

        // Map the power-on banks: with $5114-$5117 at $FF that is the last 8KB of the
        // ROM in every window, so the reset vector is in reach whatever the game does
        // first.
        windowBank.fill(UNMAPPED)
        updatePRGBanks()

        spritePages.fill(UNMAPPED)
        backgroundPages.fill(UNMAPPED)
        dataPages.fill(UNMAPPED)
        updateCHRBanks()

        // Trigger reset
        cpu!!.requestIrq(CPU.IRQ_RESET)
    }

    override fun write(address: Int, value: Short) {
        val data = value.toInt() and 0xFF

        if (address < 0x5000) {
            // RAM and the console's own registers — use default handling. The MMC5
            // listens in on a few of them, and only at their real addresses: a write to
            // one of the PPU's mirrors reaches the PPU and goes unheard here.
            super.write(address, value)
            when (address) {
                0x2000 -> {
                    sprites8x16 = (data and 0x20) != 0
                    updateCHRBanks()
                }
                0x2001 -> {
                    val rendering = (data and 0x18) != 0
                    if (!rendering) {
                        // The PPU stops fetching, so the frame is over as far as
                        // the MMC5 can tell
                        inFrame = false
                    } else if (!substitutions) {
                        // Rendering switched on: scanlines count from zero again
                        leaveFrame()
                    }
                    substitutions = rendering
                }
                0x4014 -> leaveFrame() // sprite DMA
            }
            return
        }

        if (address >= 0x6000) {
            writePRG(address, data)
            return
        }

        when (address) {
            0x5100 -> {
                prgMode = data and 0x03
                updatePRGBanks()
            }
            0x5101 -> {
                chrMode = data and 0x03
                updateCHRBanks()
            }
            0x5102 -> ramProtect1 = data and 0x03
            0x5103 -> ramProtect2 = data and 0x03
            0x5113, 0x5114, 0x5115, 0x5116, 0x5117 -> {
                prgRegs[address - 0x5113] = data
                updatePRGBanks()
            }
            in 0x5120..0x512B -> {
                // The byte lands in the ten bits according to the size of a bank
                chrRegs[address - 0x5120] = when (chrMode) {
                    0 -> ((data and 0x7F) shl 3) or (data and 1)
                    1 -> (data shl 2) or (data and 1)
                    2 -> ((chrHigh and 1) shl 9) or (data shl 1) or (data and 1)
                    else -> (chrHigh shl 8) or data
                }
                lastChrSetB = address >= 0x5128
                updateCHRBanks()
            }
            0x5130 -> chrHigh = data and 0x03
            0x5203 -> irqTarget = data
            0x5204 -> {
                irqEnabled = (data and 0x80) != 0
                updateIrqLine()
            }
            0x5205 -> multiplicand = data
            0x5206 -> multiplier = data
        }
    }

    override fun load(address: Int): Short {
        val addr = address and 0xFFFF

        if (addr >= 0x6000) {
            if (addr == 0xFFFA || addr == 0xFFFB) {
                // The CPU is fetching the NMI vector, which the MMC5 takes to mean
                // vertical blank has begun
                leaveFrame()
            }
            // PRG-ROM or PRG-RAM, whichever is mapped
            return cpuMemArray!![addr]
        }
        if (addr < 0x5000) {
            return super.load(addr)
        }

        return when (addr) {
            0x5204 -> {
                // Bit 7: IRQ pending. Bit 6: in frame. Reading acknowledges the IRQ.
                val status = (if (irqPending) 0x80 else 0) or (if (inFrame) 0x40 else 0)
                irqPending = false
                updateIrqLine()
                status
            }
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

    private fun updateCHRBanks() {
        if (rom == null || chrPageCount == 0) return

        // A bank is 8, 4, 2 or 1 pages. Within one, the PPU's address picks the page.
        val within = (8 shr chrMode) - 1
        val dataFromB = sprites8x16 && lastChrSetB

        var changed = false
        for (slot in 0..7) {
            // Set A has a register for every slot; a bigger bank uses the last of its
            // slots. Set B has four, so it repeats in both halves of the pattern tables.
            val a = chrPage(chrRegs[slot or within], slot, within)
            val b = chrPage(chrRegs[8 + ((slot or within) and 3)], slot, within)
            val data = if (dataFromB) b else a

            if (spritePages[slot] == a && backgroundPages[slot] == b && dataPages[slot] == data) continue
            if (!changed) {
                // Whatever is on screen so far was drawn with the old banks
                ppu!!.triggerRendering()
                changed = true
            }

            if (spritePages[slot] != a) {
                spritePages[slot] = a
                System.arraycopy(rom!!.getVromBankTiles(a shr 2), (a and 3) shl 6, ppu!!.ptTile!!, slot shl 6, 64)
            }
            if (backgroundPages[slot] != b) {
                backgroundPages[slot] = b
                System.arraycopy(rom!!.getVromBankTiles(b shr 2), (b and 3) shl 6, backgroundTiles, slot shl 6, 64)
            }
            if (dataPages[slot] != data) {
                dataPages[slot] = data
                System.arraycopy(rom!!.getVromBank(data shr 2), (data and 3) shl 10, ppuMem.mem, slot shl 10, 0x400)
            }
        }
    }

    private fun chrPage(reg: Int, slot: Int, within: Int): Int {
        return ((reg and within.inv()) or (slot and within)) % chrPageCount
    }

    // --- The PPU's side of the cartridge ---

    override fun backgroundTile(column: Int, row: Int, pattern: Int): Tile? {
        // With 8x16 sprites the background has banks of its own. The MMC5 only makes
        // the switch while it believes the PPU is rendering.
        return if (sprites8x16 && substitutions) backgroundTiles[pattern] else null
    }

    override fun backgroundAttribute(column: Int, row: Int): Int = -1

    override fun scanlineStarted(line: Int) {
        if (!inFrame) {
            // The first scanline since rendering began. The count starts here, at
            // zero, wherever on the screen that happens to be.
            inFrame = true
            scanlineCounter = 0
            irqPending = false
        } else {
            scanlineCounter = (scanlineCounter + 1) and 0xFF
            // A target of zero never matches
            if (scanlineCounter == irqTarget && irqTarget != 0) {
                irqPending = true
            }
        }
        updateIrqLine()
    }

    override fun renderingStopped() {
        // Pending survives the end of the frame; only an acknowledgement clears it
        inFrame = false
    }

    /** Vertical blank, as far as the MMC5 can tell: out of frame, IRQ acknowledged, count reset. */
    private fun leaveFrame() {
        inFrame = false
        irqPending = false
        scanlineCounter = 0
        updateIrqLine()
    }

    /** The MMC5 holds /IRQ low for as long as an IRQ is both pending and enabled. */
    private fun updateIrqLine() {
        cpu!!.irqLine = irqPending && irqEnabled
    }

    override fun nametableWrite(table: Int, offset: Int, value: Int): Boolean = true

    override fun patternWrite(address: Int, value: Int): Boolean {
        // CHR-ROM cannot be written; only a cartridge with CHR-RAM takes the byte
        return chrPageCount == 0
    }

    override fun reset() {
        super.reset()
        // What the MMC5 does when it detects a reset: these and nothing else
        prgMode = 3
        ramProtect1 = 1
        ramProtect2 = 2
        prgRegs[4] = 0xFF
        chrHigh = 0
        irqEnabled = false
        updatePRGBanks()
        updateIrqLine()
    }

    companion object {
        /** 8KB windows in $6000-$FFFF. */
        private const val WINDOWS: Int = 5

        private const val PRG_RAM_BANKS: Int = 8
        private const val PRG_RAM_SIZE: Int = PRG_RAM_BANKS * 0x2000

        private const val UNMAPPED: Int = -1
    }
}
