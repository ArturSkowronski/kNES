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

import knes.emulator.ByteBuffer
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
 * - Nametables: either half of the console's RAM, the extended RAM or a fill pattern
 *   in each of the four slots ($5105, $5106, $5107)
 * - 1KB of extended RAM at $5C00-$5FFF, used according to $5104 as a nametable, as
 *   extended attributes — a 4KB CHR bank and a palette for every background tile —
 *   or as plain RAM
 * - Vertical split: a strip down the left or right of the screen that is drawn from
 *   the extended RAM, does not scroll sideways and has its own vertical scroll and its
 *   own CHR bank ($5200-$5202)
 * - Scanline counter with IRQ ($5203, $5204), and the "in frame" flag
 * - 8x8 -> 16 bit multiplier ($5205, $5206)
 *
 * The registers live at $5000-$5BFF. All but a few are write-only, and reading one of
 * those returns open bus, approximated here by the high byte of the address.
 *
 * A cartridge with CHR-RAM instead of CHR-ROM gets 8KB of it, unbanked. No licensed
 * game was built that way.
 *
 * Not emulated:
 * - TODO: expansion audio ($5000-$5015): two pulse channels and a PCM channel. Writes
 *   are accepted and ignored, and the status registers read as silent. Castlevania III
 *   (US) does not use it; Just Breed, Metal Slader Glory and a few others do, and will
 *   be missing those voices.
 * - Battery saves. PRG-RAM lasts as long as the session and goes into savestates, but
 *   kNES has no mechanism for writing a cartridge's RAM to disk yet.
 *
 * Reference: https://www.nesdev.org/wiki/MMC5
 */
class MapperMMC5(nes: NES) : MapperDefault(nes), PpuBusExtension {

    // Configuration ($5100-$5107). Reset values as the hardware has them: 8KB PRG
    // banks, PRG-RAM locked, extended RAM read-only.
    private var prgMode: Int = 3
    private var chrMode: Int = 0
    private var ramProtect1: Int = 1
    private var ramProtect2: Int = 2
    private var exramMode: Int = 3
    private var nametableMapping: Int = 0
    private var fillTile: Int = 0
    private var fillColor: Int = 0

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

    // Whether set B was the one written last. It matters to $2007 alone, and only
    // while sprites are 8x16: with 8x8 sprites the MMC5 does not keep track.
    private var lastChrSetB: Boolean = false

    // What the MMC5 has overheard of the PPU's own registers
    private var sprites8x16: Boolean = false // $2000 bit 5
    private var substitutions: Boolean = false // $2001 bits 3 and 4: rendering is on

    // Vertical split ($5200-$5202)
    private var splitEnabled: Boolean = false
    private var splitOnRight: Boolean = false
    private var splitThreshold: Int = 0 // in tiles from the left edge of the screen
    private var splitScroll: Int = 0
    private var splitBank: Int = 0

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

    // The MMC5's own 1KB of RAM, $5C00-$5FFF. A copy is kept in CPU memory for tools
    // that read it directly, whether or not the game itself may read it at the time.
    private val exram: IntArray = IntArray(0x400)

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

        updateNametables()
        updateExramTable()
        updateFillTable()

        // Trigger reset
        cpu!!.requestIrq(CPU.IRQ_RESET)
    }

    override fun stateSave(buf: ByteBuffer?) {
        super.stateSave(buf) // version byte and joypad state
        buf!!.putInt(STATE_FORMAT)

        buf.putInt(prgMode)
        buf.putInt(chrMode)
        buf.putInt(ramProtect1)
        buf.putInt(ramProtect2)
        buf.putInt(exramMode)
        buf.putInt(nametableMapping)
        buf.putInt(fillTile)
        buf.putInt(fillColor)
        for (reg in prgRegs) buf.putInt(reg)
        for (reg in chrRegs) buf.putInt(reg)
        buf.putInt(chrHigh)
        buf.putBoolean(lastChrSetB)
        buf.putBoolean(sprites8x16)
        buf.putBoolean(substitutions)
        buf.putInt(irqTarget)
        buf.putBoolean(irqEnabled)
        buf.putBoolean(irqPending)
        buf.putBoolean(inFrame)
        buf.putInt(scanlineCounter)
        buf.putInt(multiplicand)
        buf.putInt(multiplier)
        buf.putBoolean(splitEnabled)
        buf.putBoolean(splitOnRight)
        buf.putInt(splitThreshold)
        buf.putInt(splitScroll)
        buf.putInt(splitBank)
        for (byte in exram) buf.putByte(byte)
        // All of PRG-RAM: CPU memory, saved separately, holds only the banks in view
        buf.putByteArray(prgRam)
    }

    override fun stateLoad(buf: ByteBuffer?) {
        super.stateLoad(buf)
        if (buf!!.readInt() != STATE_FORMAT) {
            // Not a state this version wrote. The console steps over the rest of it.
            return
        }

        prgMode = buf.readInt()
        chrMode = buf.readInt()
        ramProtect1 = buf.readInt()
        ramProtect2 = buf.readInt()
        exramMode = buf.readInt()
        nametableMapping = buf.readInt()
        fillTile = buf.readInt()
        fillColor = buf.readInt()
        for (i in prgRegs.indices) prgRegs[i] = buf.readInt()
        for (i in chrRegs.indices) chrRegs[i] = buf.readInt()
        chrHigh = buf.readInt()
        lastChrSetB = buf.readBoolean()
        sprites8x16 = buf.readBoolean()
        substitutions = buf.readBoolean()
        irqTarget = buf.readInt()
        irqEnabled = buf.readBoolean()
        irqPending = buf.readBoolean()
        inFrame = buf.readBoolean()
        scanlineCounter = buf.readInt()
        multiplicand = buf.readInt()
        multiplier = buf.readInt()
        splitEnabled = buf.readBoolean()
        splitOnRight = buf.readBoolean()
        splitThreshold = buf.readInt()
        splitScroll = buf.readInt()
        splitBank = buf.readInt()
        for (i in exram.indices) exram[i] = buf.readByte().toInt() and 0xFF
        buf.readByteArray(prgRam)

        // Everything the registers imply is rebuilt from them, so that the mapper's
        // bookkeeping, CPU memory and the PPU agree whatever was loaded before
        windowBank.fill(UNMAPPED)
        updatePRGBanks()
        spritePages.fill(UNMAPPED)
        backgroundPages.fill(UNMAPPED)
        dataPages.fill(UNMAPPED)
        updateCHRBanks()
        updateNametables()
        updateExramTable()
        updateFillTable()
        for (i in exram.indices) cpuMem.mem[0x5C00 + i] = exram[i].toShort()
        // The CPU does not save the state of its /IRQ line; it is the MMC5's to hold
        updateIrqLine()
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
                    // With 8x8 sprites the second set of bank registers is out of
                    // use, and the MMC5 forgets that it was ever written last
                    if (!sprites8x16) lastChrSetB = false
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
        if (address >= 0x5C00) {
            writeExram(address and 0x3FF, data)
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
            0x5104 -> {
                val wasNametable = exramMode < 2
                // Extended attributes may be coming or going
                ppu!!.triggerRendering()
                exramMode = data and 0x03
                if (wasNametable != (exramMode < 2)) {
                    updateExramTable()
                }
            }
            0x5105 -> if (nametableMapping != data) {
                nametableMapping = data
                updateNametables()
            }
            0x5106 -> if (fillTile != data) {
                fillTile = data
                updateFillTable()
            }
            0x5107 -> if (fillColor != (data and 0x03)) {
                fillColor = data and 0x03
                updateFillTable()
            }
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
                // Which set was written last decides where $2007 reads from, but only
                // 8x16 sprites give the second set a say: with 8x8 it is not noted
                lastChrSetB = sprites8x16 && address >= 0x5128
                updateCHRBanks()
            }
            0x5130 -> chrHigh = data and 0x03
            0x5200 -> {
                ppu!!.triggerRendering()
                splitEnabled = (data and 0x80) != 0
                splitOnRight = (data and 0x40) != 0
                splitThreshold = data and 0x1F
            }
            0x5201 -> {
                ppu!!.triggerRendering()
                splitScroll = data
            }
            0x5202 -> {
                ppu!!.triggerRendering()
                splitBank = data
            }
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
        if (addr >= 0x5C00) {
            // Extended RAM can be read back only while it is in use as RAM
            return (if (exramMode >= 2) exram[addr and 0x3FF] else addr shr 8).toShort()
        }

        return when (addr) {
            0x5204 -> {
                // Bit 7: IRQ pending. Bit 6: in frame. Reading acknowledges the IRQ.
                val status = (if (irqPending) 0x80 else 0) or (if (inFrame) 0x40 else 0)
                irqPending = false
                updateIrqLine()
                status
            }
            // Expansion audio is not emulated: no PCM IRQ, and both pulse channels'
            // length counters at zero, which is what a game waiting on them wants to see
            0x5010, 0x5015 -> 0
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

    /** A write to $5C00-$5FFF. What it does depends on what the extended RAM is being used for. */
    private fun writeExram(offset: Int, data: Int) {
        when (exramMode) {
            // Nametable or attribute data, which the MMC5 only lets through while the
            // PPU is drawing. At any other time a zero is stored instead.
            0, 1 -> storeExram(offset, if (inFrame) data else 0)
            // Plain RAM
            2 -> storeExram(offset, data)
            // 3: read-only
        }
    }

    private fun storeExram(offset: Int, data: Int) {
        if (exram[offset] == data) return

        if (exramMode < 2) {
            // It is on screen, as a nametable or as extended attributes, and the lines
            // drawn so far keep the old byte
            ppu!!.triggerRendering()
            ppu!!.pokeNametable(EXRAM_TABLE, offset, data)
        }
        exram[offset] = data
        cpuMem.mem[0x5C00 + offset] = data.toShort()
    }

    private fun updateNametables() {
        // Two bits a slot. The four values are numbered the way the PPU's tables are:
        // the console's two, then the extended RAM, then the fill pattern.
        val mapping = nametableMapping
        ppu!!.setNametableLayout(mapping and 3, (mapping shr 2) and 3, (mapping shr 4) and 3, (mapping shr 6) and 3)
    }

    /** The extended RAM as a nametable — which reads as blank while it is in use as plain RAM. */
    private fun updateExramTable() {
        ppu!!.triggerRendering()
        val isNametable = exramMode < 2
        for (i in 0 until 0x400) {
            ppu!!.pokeNametable(EXRAM_TABLE, i, if (isNametable) exram[i] else 0)
        }
    }

    /** The fill-mode nametable: one tile everywhere, in one palette. */
    private fun updateFillTable() {
        ppu!!.triggerRendering()
        for (i in 0 until 0x3C0) {
            ppu!!.pokeNametable(FILL_TABLE, i, fillTile)
        }
        // An attribute byte holds four palette numbers; all four are the fill colour
        val attribute = fillColor * 0x55
        for (i in 0x3C0 until 0x400) {
            ppu!!.pokeNametable(FILL_TABLE, i, attribute)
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

    override fun backgroundTile(fetch: Int, column: Int, row: Int, pattern: Int): Tile? {
        // The MMC5 only answers for the PPU while it believes the PPU is rendering
        if (!substitutions) return null

        if (inSplit(fetch)) {
            // The split region: the extended RAM is its nametable, read by where the
            // tile is on the screen — whatever cell the PPU thinks it is fetching —
            // and the patterns come from a 4KB bank of the region's own.
            val name = exram[((splitLine() shr 3) shl 5) + (fetch and 0x1F)]
            return if (chrPageCount == 0) {
                ppu!!.ptTile!![((splitBank and 1) shl 8) or name]
            } else {
                rom!!.getVromBankTiles(splitBank % rom!!.getVromBankCount())[name]
            }
        }

        if (exramMode == 1) {
            // Extended attributes: the byte of extended RAM for this cell names a 4KB
            // bank for this tile alone, with $5130 as the top two bits. The bank
            // registers, the CHR mode and the pattern table select are all ignored.
            val bank = (exram[(row shl 5) + column] and 0x3F) or (chrHigh shl 6)
            val index = pattern and 0xFF
            return if (chrPageCount == 0) {
                // CHR-RAM: 8KB, so the bank can only pick a half
                ppu!!.ptTile!![((bank and 1) shl 8) or index]
            } else {
                rom!!.getVromBankTiles(bank % rom!!.getVromBankCount())[index]
            }
        }

        // With 8x16 sprites the background has banks of its own
        return if (sprites8x16) backgroundTiles[pattern] else null
    }

    override fun backgroundAttribute(fetch: Int, column: Int, row: Int): Int {
        if (!substitutions) return -1

        if (inSplit(fetch)) {
            // The attribute byte is the split region's own, from the last 64 bytes of
            // the extended RAM, and so is the choice of which quarter of it applies:
            // both go by where the tile is in the region, not by the cell the PPU
            // believes it is fetching.
            val tileRow = splitLine() shr 3
            val tileColumn = fetch and 0x1F
            val attribute = exram[0x3C0 + ((tileRow shr 2) shl 3) + (tileColumn shr 2)]
            val shift = ((tileRow and 2) shl 1) or (tileColumn and 2)
            return ((attribute shr shift) and 3) shl 2
        }

        // Extended attributes: the top two bits of the same byte are the palette, for
        // this tile alone rather than for a 16x16 block
        if (exramMode == 1) {
            return (exram[(row shl 5) + column] shr 6) shl 2
        }
        return -1
    }

    /**
     * Whether the [fetch]th tile of a scanline belongs to the vertical split region.
     *
     * The MMC5 finds the boundary by counting the PPU's fetches, so it is a place on
     * the screen, not in a nametable. The region needs the extended RAM to be holding
     * nametable data, which it is in modes 0 and 1.
     */
    private fun inSplit(fetch: Int): Boolean {
        if (!splitEnabled || exramMode >= 2) return false
        return if (splitOnRight) fetch >= splitThreshold else fetch < splitThreshold
    }

    /**
     * The line of the split region's nametable that the current scanline shows.
     *
     * A counter of the MMC5's own: it starts each frame at $5201 and steps once a
     * scanline, wrapping from 239 to 0 as a nametable does. Started beyond 239 it runs
     * on through the attribute bytes first, as the PPU's own scroll would.
     *
     * It chooses the row of tiles and no more. Which of a tile's eight lines is drawn
     * stays with the PPU, as it does on every board Nintendo made (they are wired in
     * what the MMC5's documentation calls CL mode): a game is expected to keep the low
     * three bits of $5201 in step with the PPU's fine scroll, and tiles roll if not.
     */
    private fun splitLine(): Int {
        val line = splitScroll + scanlineCounter
        return if (splitScroll < 240) line % 240 else if (line < 256) line else (line - 256) % 240
    }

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

        if (splitEnabled) {
            // The split region moves through its nametable at its own pace, so the
            // row of tiles fetched for the scanline before may not do for this one
            ppu!!.refetchBackground()
        }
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

    override fun nametableWrite(table: Int, offset: Int, value: Int): Boolean {
        return when (table) {
            EXRAM_TABLE -> {
                // Reachable through $2007 only while it is serving as a nametable
                if (exramMode >= 2) return false
                exram[offset] = value
                cpuMem.mem[0x5C00 + offset] = value.toShort()
                true
            }
            // The fill pattern is generated, not stored
            FILL_TABLE -> false
            else -> true
        }
    }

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
        splitEnabled = false
        splitOnRight = false
        splitThreshold = 0
        splitScroll = 0
        if (rom != null && exramMode != 3) {
            exramMode = 3
            updateExramTable()
        }
        updatePRGBanks()
        updateIrqLine()
    }

    companion object {
        /** 8KB windows in $6000-$FFFF. */
        private const val WINDOWS: Int = 5

        private const val PRG_RAM_BANKS: Int = 8
        private const val PRG_RAM_SIZE: Int = PRG_RAM_BANKS * 0x2000

        private const val UNMAPPED: Int = -1

        /** Written after the base mapper's state; bumped whenever what follows changes. */
        private const val STATE_FORMAT: Int = 2

        // The PPU's nametables as $5105 numbers them: 0 and 1 are the console's RAM
        private const val EXRAM_TABLE: Int = 2
        private const val FILL_TABLE: Int = 3
    }
}
