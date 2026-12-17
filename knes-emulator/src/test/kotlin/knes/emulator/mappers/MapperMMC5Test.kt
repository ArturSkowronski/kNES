package knes.emulator.mappers

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import knes.emulator.ROM
import knes.emulator.TestCartridge
import knes.emulator.TestConsole
import knes.emulator.Tile
import java.util.IdentityHashMap

/**
 * A console with an MMC5 cartridge in it.
 *
 * Every 8 KB of PRG-ROM is filled with its own bank number and every 1 KB of CHR-ROM
 * with its own page number, so a single read says what is mapped where.
 */
private class Mmc5Bench(prgBanks: Int = 8, chrBanks: Int = 4) {
    val console = TestConsole()
    val nes = console.nes
    val mapper = MapperMMC5(nes)
    private val pageOfTile = IdentityHashMap<Tile, Int>()

    init {
        val rom = ROM({}, {})
        rom.load(TestCartridge(mapper = 5, prgBanks, chrBanks).numberPrgBanks().numberChrPages().file().absolutePath)
        for (bank in 0 until rom.getVromBankCount()) {
            rom.getVromBankTiles(bank).forEachIndexed { index, tile -> pageOfTile[tile] = bank * 4 + index / 64 }
        }
        mapper.loadROM(rom)
        nes.cpu.setMapper(mapper)
        nes.ppu.setMapper(mapper)
        nes.memoryMapper = mapper
    }

    fun write(address: Int, value: Int) = mapper.write(address, value.toShort())

    fun read(address: Int): Int = mapper.load(address).toInt() and 0xFF

    // The pattern tables are eight 1 KB slots. These say which 1 KB page of CHR-ROM
    // each of the PPU's three kinds of access finds in a slot.

    /** The page sprites are drawn from. */
    fun spritePage(slot: Int): Int = pageOfTile.getValue(nes.ppu.ptTile!![slot * 64])

    /** The page the background is drawn from. */
    fun backgroundPage(slot: Int): Int =
        pageOfTile.getValue(mapper.backgroundTile(0, 0, slot * 64) ?: nes.ppu.ptTile!![slot * 64])

    /** The page a read through `$2007` finds. */
    fun dataPage(slot: Int): Int {
        val memory = nes.ppuMemory
        return (memory.load(slot * 0x400).toInt() and 0xFF) or ((memory.load(slot * 0x400 + 1).toInt() and 0xFF) shl 8)
    }

    fun spritePages(): List<Int> = (0..7).map { spritePage(it) }

    fun backgroundPages(): List<Int> = (0..7).map { backgroundPage(it) }

    fun dataPages(): List<Int> = (0..7).map { dataPage(it) }

    fun unlockRam() {
        write(0x5102, 0x02)
        write(0x5103, 0x01)
    }

    /** The PPU fetches visible scanlines [lines], as it reports them to the cartridge. */
    fun scanlines(lines: IntRange) {
        for (line in lines) mapper.scanlineStarted(line)
    }

    /** Whether the cartridge is holding the CPU's /IRQ line low. */
    val irq: Boolean get() = nes.cpu.irqLine
}

class MapperMMC5Test : FunSpec({

    context("PRG banking") {
        // 128 KB of PRG: sixteen 8 KB banks, numbered 0 to 15.

        test("powers on in 8 KB mode with the last bank at \$E000") {
            val bench = Mmc5Bench()

            bench.read(0xE000) shouldBe 15
            bench.read(0xFFFF) shouldBe 15
        }

        test("mode 3 gives each of the four registers an 8 KB bank") {
            val bench = Mmc5Bench()
            bench.write(0x5100, 3)

            bench.write(0x5114, 0x81)
            bench.write(0x5115, 0x82)
            bench.write(0x5116, 0x83)
            bench.write(0x5117, 0x84)

            bench.read(0x8000) shouldBe 1
            bench.read(0x9FFF) shouldBe 1
            bench.read(0xA000) shouldBe 2
            bench.read(0xC000) shouldBe 3
            bench.read(0xE000) shouldBe 4
            bench.read(0xFFFF) shouldBe 4
        }

        test("mode 2 has 16 KB at \$8000, then 8 KB at \$C000 and at \$E000") {
            val bench = Mmc5Bench()
            bench.write(0x5100, 2)

            bench.write(0x5115, 0x85) // bit 0 is ignored: banks 4 and 5
            bench.write(0x5116, 0x87)
            bench.write(0x5117, 0x89)

            bench.read(0x8000) shouldBe 4
            bench.read(0xA000) shouldBe 5
            bench.read(0xC000) shouldBe 7
            bench.read(0xE000) shouldBe 9
        }

        test("mode 1 has 16 KB at \$8000 and 16 KB at \$C000") {
            val bench = Mmc5Bench()
            bench.write(0x5100, 1)

            bench.write(0x5115, 0x83) // banks 2 and 3
            bench.write(0x5117, 0x8D) // banks 12 and 13

            bench.read(0x8000) shouldBe 2
            bench.read(0xA000) shouldBe 3
            bench.read(0xC000) shouldBe 12
            bench.read(0xE000) shouldBe 13
        }

        test("mode 0 has one 32 KB bank") {
            val bench = Mmc5Bench()
            bench.write(0x5100, 0)

            bench.write(0x5117, 0x87) // bits 1 and 0 are ignored: banks 4 to 7

            bench.read(0x8000) shouldBe 4
            bench.read(0xA000) shouldBe 5
            bench.read(0xC000) shouldBe 6
            bench.read(0xE000) shouldBe 7
        }

        test("a bank number past the end of the ROM wraps round") {
            val bench = Mmc5Bench()

            bench.write(0x5114, 0x80 or 21)

            bench.read(0x8000) shouldBe 21 - 16
        }

        test("changing the mode re-reads the registers as they stand") {
            val bench = Mmc5Bench()
            bench.write(0x5114, 0x81)
            bench.write(0x5115, 0x86)
            bench.read(0x8000) shouldBe 1

            bench.write(0x5100, 2) // now $5115 covers $8000 as well

            bench.read(0x8000) shouldBe 6
            bench.read(0xA000) shouldBe 7
        }

        test("\$5117 maps ROM whatever its top bit says") {
            val bench = Mmc5Bench()
            bench.unlockRam()

            bench.write(0x5117, 0x03)
            bench.write(0xE000, 0x55)

            bench.read(0xE000) shouldBe 3
        }

        test("the bank shows in CPU memory too, for tools that read it directly") {
            val bench = Mmc5Bench()

            bench.write(0x5114, 0x86)

            bench.nes.cpuMemory.load(0x8000).toInt() shouldBe 6
        }

        test("a reset brings back 8 KB mode and the last bank at \$E000") {
            val bench = Mmc5Bench()
            bench.write(0x5100, 0)
            bench.write(0x5117, 0x80)

            bench.mapper.reset()

            bench.read(0xE000) shouldBe 15
        }
    }

    context("PRG-RAM") {
        test("is locked at power-on") {
            val bench = Mmc5Bench()

            bench.write(0x6000, 0x55)

            bench.read(0x6000) shouldBe 0
        }

        test("needs both keys before it can be written") {
            val bench = Mmc5Bench()

            bench.write(0x5102, 0x02)
            bench.write(0x6000, 0x11)
            bench.read(0x6000) shouldBe 0

            bench.write(0x5102, 0x00)
            bench.write(0x5103, 0x01)
            bench.write(0x6000, 0x22)
            bench.read(0x6000) shouldBe 0

            bench.write(0x5102, 0x02)
            bench.write(0x6000, 0x33)
            bench.read(0x6000) shouldBe 0x33
        }

        test("\$5113 selects one of eight banks at \$6000") {
            val bench = Mmc5Bench()
            bench.unlockRam()

            for (bank in 0..7) {
                bench.write(0x5113, bank)
                bench.write(0x6000, 0xA0 + bank)
            }

            for (bank in 0..7) {
                bench.write(0x5113, bank)
                bench.read(0x6000) shouldBe 0xA0 + bank
            }
        }

        test("can be mapped in place of ROM, and is the same RAM seen at \$6000") {
            val bench = Mmc5Bench()
            bench.unlockRam()

            bench.write(0x5114, 0x02) // top bit clear: RAM bank 2 at $8000
            bench.write(0x8123, 0x77)

            bench.read(0x8123) shouldBe 0x77
            bench.write(0x5113, 0x02)
            bench.read(0x6123) shouldBe 0x77
        }

        test("a write through one window shows at once through another on the same bank") {
            val bench = Mmc5Bench()
            bench.unlockRam()
            bench.write(0x5113, 0x01)
            bench.write(0x5116, 0x01)

            bench.write(0x6010, 0xAB)

            bench.read(0xC010) shouldBe 0xAB
        }

        test("comes in pairs of banks when mapped into a 16 KB window") {
            val bench = Mmc5Bench()
            bench.unlockRam()
            bench.write(0x5100, 2)

            bench.write(0x5115, 0x05) // bit 0 is ignored: RAM banks 4 and 5
            bench.write(0x8000, 0x44)
            bench.write(0xA000, 0x55)

            bench.write(0x5113, 4)
            bench.read(0x6000) shouldBe 0x44
            bench.write(0x5113, 5)
            bench.read(0x6000) shouldBe 0x55
        }

        test("keeps its contents while ROM is mapped over it") {
            val bench = Mmc5Bench()
            bench.unlockRam()
            bench.write(0x5114, 0x03)
            bench.write(0x8000, 0x5A)

            bench.write(0x5114, 0x81)
            bench.read(0x8000) shouldBe 1
            bench.write(0x5114, 0x03)

            bench.read(0x8000) shouldBe 0x5A
        }

        test("is as locked above \$8000 as it is below") {
            val bench = Mmc5Bench()
            bench.write(0x5114, 0x00)

            bench.write(0x8000, 0x66)

            bench.read(0x8000) shouldBe 0
        }

        test("ROM cannot be written, locked or not") {
            val bench = Mmc5Bench()
            bench.unlockRam()
            bench.write(0x5114, 0x84)

            bench.write(0x8000, 0x99)

            bench.read(0x8000) shouldBe 4
        }

        test("a reset locks it again") {
            val bench = Mmc5Bench()
            bench.unlockRam()

            bench.mapper.reset()
            bench.write(0x6000, 0x55)

            bench.read(0x6000) shouldBe 0
        }
    }

    context("CHR banking") {
        // 32 KB of CHR: thirty-two 1 KB pages, numbered 0 to 31.

        test("mode 3 gives each of \$5120-\$5127 a 1 KB page") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)

            for (i in 0..7) bench.write(0x5120 + i, 10 + i)

            bench.spritePages() shouldBe listOf(10, 11, 12, 13, 14, 15, 16, 17)
            bench.dataPages() shouldBe listOf(10, 11, 12, 13, 14, 15, 16, 17)
        }

        test("mode 2 has four 2 KB banks, numbered in 2 KB units") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 2)

            bench.write(0x5121, 3)
            bench.write(0x5123, 5)
            bench.write(0x5125, 0)
            bench.write(0x5127, 15)

            bench.spritePages() shouldBe listOf(6, 7, 10, 11, 0, 1, 30, 31)
        }

        test("mode 1 has two 4 KB banks, numbered in 4 KB units") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 1)

            bench.write(0x5123, 2)
            bench.write(0x5127, 7)

            bench.spritePages() shouldBe listOf(8, 9, 10, 11, 28, 29, 30, 31)
        }

        test("mode 0 has one 8 KB bank") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 0)

            bench.write(0x5127, 3)

            bench.spritePages() shouldBe listOf(24, 25, 26, 27, 28, 29, 30, 31)
        }

        test("a register the mode has no use for changes nothing") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 1)
            bench.write(0x5123, 2)
            bench.write(0x5127, 7)

            bench.write(0x5120, 5)
            bench.write(0x5125, 6)

            bench.spritePages() shouldBe listOf(8, 9, 10, 11, 28, 29, 30, 31)
        }

        test("a page number past the end of the ROM wraps round") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)

            bench.write(0x5120, 32 + 9)

            bench.spritePage(0) shouldBe 9
        }

        test("a register keeps the page it was given when the mode changes") {
            // Each register is ten bits wide and the mode decides which of them count,
            // so a value written under one bank size is not reinterpreted under another.
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            bench.write(0x5127, 19) // page 19

            bench.write(0x5101, 0) // one 8 KB bank: the one page 19 is in

            bench.spritePages() shouldBe listOf(16, 17, 18, 19, 20, 21, 22, 23)
        }

        test("the background shares the sprites' banks while sprites are 8x8") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            for (i in 0..7) bench.write(0x5120 + i, i)
            for (i in 0..3) bench.write(0x5128 + i, 20 + i)
            bench.write(0x2000, 0x00)
            bench.write(0x2001, 0x18)

            bench.spritePages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)
            bench.backgroundPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)
            bench.dataPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)
        }

        test("with 8x16 sprites the background has \$5128-\$512B to itself") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            for (i in 0..7) bench.write(0x5120 + i, i)
            for (i in 0..3) bench.write(0x5128 + i, 20 + i)
            bench.write(0x2001, 0x18)

            bench.write(0x2000, 0x20)

            bench.spritePages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)
            bench.backgroundPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)
        }

        test("the background set follows the bank size too") {
            val bench = Mmc5Bench()
            bench.write(0x2000, 0x20)
            bench.write(0x2001, 0x18)

            bench.write(0x5101, 2)
            bench.write(0x5129, 4)
            bench.write(0x512B, 9)
            bench.backgroundPages() shouldBe listOf(8, 9, 18, 19, 8, 9, 18, 19)

            bench.write(0x5101, 1)
            bench.write(0x512B, 6)
            bench.backgroundPages() shouldBe listOf(24, 25, 26, 27, 24, 25, 26, 27)

            bench.write(0x5101, 0)
            bench.write(0x512B, 2)
            bench.backgroundPages() shouldBe listOf(16, 17, 18, 19, 20, 21, 22, 23)
        }

        test("the background keeps the sprites' banks until rendering is switched on") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            for (i in 0..7) bench.write(0x5120 + i, i)
            for (i in 0..3) bench.write(0x5128 + i, 20 + i)
            bench.write(0x2000, 0x20)

            bench.write(0x2001, 0x00)
            bench.backgroundPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)

            bench.write(0x2001, 0x08)
            bench.backgroundPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)
        }

        test("with 8x16 sprites \$2007 reads from whichever set was written last") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            bench.write(0x2000, 0x20)
            for (i in 0..7) bench.write(0x5120 + i, i)

            for (i in 0..3) bench.write(0x5128 + i, 20 + i)
            bench.dataPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)

            bench.write(0x5120, 0)
            bench.dataPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)
        }

        test("with 8x8 sprites \$2007 reads the sprites' set whichever was written last") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            for (i in 0..7) bench.write(0x5120 + i, i)

            for (i in 0..3) bench.write(0x5128 + i, 20 + i)

            bench.dataPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)
        }

        test("the sprite size is only heard at \$2000 itself, not at its mirrors") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            for (i in 0..3) bench.write(0x5128 + i, 20 + i)
            for (i in 0..7) bench.write(0x5120 + i, i)
            bench.write(0x2001, 0x18)

            bench.write(0x2008, 0x20) // the PPU switches to 8x16; the MMC5 does not notice

            bench.backgroundPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)
        }

        test("CHR-ROM cannot be written through \$2007") {
            val bench = Mmc5Bench()

            bench.mapper.patternWrite(0x0000, 0xFF) shouldBe false
        }
    }

    context("CHR banking with more than 256 KB") {
        // 1 MB of CHR: 1024 pages, more than eight bits can number.

        test("\$5130 supplies the top two bits of a 1 KB page number") {
            val bench = Mmc5Bench(chrBanks = 128)
            bench.write(0x5101, 3)

            bench.write(0x5130, 0x02)
            bench.write(0x5120, 0x05)

            bench.dataPage(0) shouldBe 0x205
        }

        test("\$5130 supplies the top bit of a 2 KB bank number") {
            val bench = Mmc5Bench(chrBanks = 128)
            bench.write(0x5101, 2)

            bench.write(0x5130, 0x01)
            bench.write(0x5121, 0x82)

            bench.dataPage(0) shouldBe 0x182 * 2
            bench.dataPage(1) shouldBe 0x182 * 2 + 1
        }

        test("\$5130 is taken when the bank register is written, not when it is used") {
            val bench = Mmc5Bench(chrBanks = 128)
            bench.write(0x5101, 3)
            bench.write(0x5130, 0x03)
            bench.write(0x5120, 0x10)

            bench.write(0x5130, 0x00)

            bench.dataPage(0) shouldBe 0x310
        }

        test("4 KB and 8 KB banks reach the whole megabyte without \$5130") {
            val bench = Mmc5Bench(chrBanks = 128)
            bench.write(0x5130, 0x03) // ignored at these sizes

            bench.write(0x5101, 1)
            bench.write(0x5123, 0xFF)
            bench.dataPage(0) shouldBe 0xFF * 4

            bench.write(0x5101, 0)
            bench.write(0x5127, 0x7F)
            bench.dataPage(0) shouldBe 0x7F * 8
        }
    }

    context("a cartridge with CHR-RAM") {
        test("lets the pattern tables be written, and the bank registers leave them alone") {
            val bench = Mmc5Bench(chrBanks = 0)
            bench.mapper.patternWrite(0x0000, 0xFF) shouldBe true
            bench.nes.ppuMemory.write(0x0010, 0x5A)

            bench.write(0x5101, 3)
            for (i in 0..7) bench.write(0x5120 + i, i + 1)

            bench.nes.ppuMemory.load(0x0010).toInt() shouldBe 0x5A
            bench.mapper.backgroundTile(0, 0, 0) shouldBe null
        }
    }

    context("scanline IRQ") {
        test("fires when the count of scanlines reaches the target") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 3)
            bench.write(0x5204, 0x80)

            bench.scanlines(0..2)
            bench.irq shouldBe false

            bench.scanlines(3..3)
            bench.irq shouldBe true
        }

        test("stays asserted until the status register is read") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 3)
            bench.write(0x5204, 0x80)

            bench.scanlines(0..10)
            bench.irq shouldBe true

            bench.read(0x5204) shouldBe 0xC0 // pending, in frame
            bench.irq shouldBe false
            bench.read(0x5204) shouldBe 0x40 // acknowledged by the first read
        }

        test("becomes pending while disabled, and reaches the CPU once enabled") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 3)
            bench.write(0x5204, 0x00)

            bench.scanlines(0..3)
            bench.irq shouldBe false

            bench.write(0x5204, 0x80)
            bench.irq shouldBe true
        }

        test("is withdrawn from the CPU when disabled, but stays pending") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 3)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..3)

            bench.write(0x5204, 0x00)

            bench.irq shouldBe false
            bench.read(0x5204) shouldBe 0xC0
        }

        test("never fires for a target of zero") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 0)
            bench.write(0x5204, 0x80)

            bench.scanlines(0..239)

            bench.irq shouldBe false
            bench.read(0x5204) shouldBe 0x40
        }

        test("can fire again further down the same frame") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 10)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..10)
            bench.read(0x5204)

            bench.write(0x5203, 20)
            bench.scanlines(11..19)
            bench.irq shouldBe false

            bench.scanlines(20..20)
            bench.irq shouldBe true
        }

        test("counts from the first scanline seen, not from the top of the screen") {
            // Rendering switched on part of the way down: the MMC5 has no idea where
            // the PPU is, only that fetches have started.
            val bench = Mmc5Bench()
            bench.write(0x5203, 2)
            bench.write(0x5204, 0x80)

            bench.scanlines(100..101)
            bench.irq shouldBe false

            bench.scanlines(102..102)
            bench.irq shouldBe true
        }

        test("starts counting again in the next frame") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 5)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..239)
            bench.read(0x5204)
            bench.mapper.renderingStopped()

            bench.scanlines(0..4)
            bench.irq shouldBe false

            bench.scanlines(5..5)
            bench.irq shouldBe true
        }

        test("the in-frame flag follows the PPU into and out of the picture") {
            val bench = Mmc5Bench()
            bench.read(0x5204) shouldBe 0x00

            bench.scanlines(0..0)
            bench.read(0x5204) shouldBe 0x40

            bench.scanlines(1..239)
            bench.mapper.renderingStopped()
            bench.read(0x5204) shouldBe 0x00
        }

        test("an IRQ nobody acknowledged is dropped when the next frame's first scanline arrives") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 5)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..239)
            bench.mapper.renderingStopped()
            bench.irq shouldBe true

            bench.scanlines(0..0)

            bench.irq shouldBe false
        }

        test("the CPU fetching the NMI vector ends the frame and acknowledges the IRQ") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 5)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..5)
            bench.irq shouldBe true

            bench.read(0xFFFA)

            bench.irq shouldBe false
            bench.read(0x5204) shouldBe 0x00
        }

        test("a sprite DMA does the same") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 5)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..5)

            bench.write(0x4014, 0x02)

            bench.irq shouldBe false
            bench.read(0x5204) shouldBe 0x00
        }

        test("switching rendering off takes the MMC5 out of the frame") {
            val bench = Mmc5Bench()
            bench.write(0x2001, 0x18)
            bench.scanlines(0..50)

            bench.write(0x2001, 0x00)

            bench.read(0x5204) shouldBe 0x00
        }

        test("switching rendering back on restarts the count and acknowledges the IRQ") {
            val bench = Mmc5Bench()
            bench.write(0x2001, 0x18)
            bench.write(0x5203, 5)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..5)
            bench.irq shouldBe true
            bench.write(0x2001, 0x00)

            bench.write(0x2001, 0x08)
            bench.irq shouldBe false

            // The next scanline is number 0 again, so the fifth after it is the target.
            bench.scanlines(60..64)
            bench.irq shouldBe false
            bench.scanlines(65..65)
            bench.irq shouldBe true
        }

        test("a reset disables the IRQ") {
            val bench = Mmc5Bench()
            bench.write(0x5203, 3)
            bench.write(0x5204, 0x80)
            bench.scanlines(0..3)

            bench.mapper.reset()

            bench.irq shouldBe false
        }

        test("is driven by the PPU's own scanlines") {
            val bench = Mmc5Bench()
            bench.write(0x2001, 0x08) // background on
            bench.write(0x5203, 100)
            bench.write(0x5204, 0x80)
            val ppu = bench.nes.ppu

            // 21 scanlines of vertical blank and pre-render, then lines 0 to 99: the
            // dot before line 100 begins, nothing has happened yet.
            ppu.setCycles((21 + 100) * 341 - 1)
            ppu.emulateCycles()
            bench.irq shouldBe false

            ppu.setCycles(1)
            ppu.emulateCycles()
            bench.irq shouldBe true
        }
    }

    context("multiplier") {
        test("gives the 16-bit product of the two bytes written") {
            val bench = Mmc5Bench()

            bench.write(0x5205, 12)
            bench.write(0x5206, 34)

            bench.read(0x5205) shouldBe 0x98 // 12 x 34 = 408 = $0198
            bench.read(0x5206) shouldBe 0x01
        }

        test("is unsigned across the whole range") {
            val bench = Mmc5Bench()

            bench.write(0x5205, 0xFF)
            bench.write(0x5206, 0xFF)

            bench.read(0x5205) shouldBe 0x01
            bench.read(0x5206) shouldBe 0xFE
        }

        test("follows either operand as soon as it changes") {
            val bench = Mmc5Bench()
            bench.write(0x5205, 200)
            bench.write(0x5206, 3)

            bench.write(0x5205, 100)

            bench.read(0x5205) shouldBe 0x2C // 100 x 3 = 300 = $012C
            bench.read(0x5206) shouldBe 0x01
        }
    }

    context("registers") {
        test("a write-only register reads back as open bus, not as what was written") {
            val bench = Mmc5Bench()

            bench.write(0x5100, 0x02)

            bench.read(0x5100) shouldBe 0x51
        }
    }
})
