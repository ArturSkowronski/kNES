package knes.emulator.mappers

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import knes.emulator.ByteBuffer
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
private class Mmc5Bench(prgBanks: Int = 8, chrBanks: Int = 4, prepare: TestCartridge.() -> Unit = {}) {
    val console = TestConsole()
    val nes = console.nes
    val mapper: MapperMMC5
    private val pageOfTile = IdentityHashMap<Tile, Int>()

    init {
        val cartridge = TestCartridge(mapper = 5, prgBanks, chrBanks).numberPrgBanks().numberChrPages().apply(prepare)
        check(nes.loadRom(cartridge.file().absolutePath)) { "the test cartridge did not load" }
        mapper = nes.memoryMapper as MapperMMC5

        val rom = mapper.rom!!
        for (bank in 0 until rom.getVromBankCount()) {
            rom.getVromBankTiles(bank).forEachIndexed { index, tile -> pageOfTile[tile] = bank * 4 + index / 64 }
        }
    }

    fun write(address: Int, value: Int) = mapper.write(address, value.toShort())

    fun read(address: Int): Int = mapper.load(address).toInt() and 0xFF

    // The pattern tables are eight 1 KB slots. These say which 1 KB page of CHR-ROM
    // each of the PPU's three kinds of access finds in a slot.

    /** The page sprites are drawn from. */
    fun spritePage(slot: Int): Int = pageOfTile.getValue(nes.ppu.ptTile!![slot * 64])

    /** The page the background is drawn from. */
    fun backgroundPage(slot: Int): Int =
        pageOfTile.getValue(mapper.backgroundTile(0, 0, 0, slot * 64) ?: nes.ppu.ptTile!![slot * 64])

    /** The page a read through `$2007` finds. */
    fun dataPage(slot: Int): Int {
        val memory = nes.ppuMemory
        return (memory.load(slot * 0x400).toInt() and 0xFF) or ((memory.load(slot * 0x400 + 1).toInt() and 0xFF) shl 8)
    }

    /** The page the background cell at [column], [row] is drawn from when the nametable holds [pattern] there. */
    fun backgroundPageAt(column: Int, row: Int, pattern: Int): Int =
        pageOfTile.getValue(suppliedTile(column, row, pattern) ?: nes.ppu.ptTile!![pattern])

    // What the cartridge answers when the PPU fetches the background cell at [column],
    // [row]. The screen is taken to be unscrolled, so the cell is also the [column]th
    // tile from the left edge.

    /** The tile the cartridge supplies, or null where it leaves the PPU to its own. */
    fun suppliedTile(column: Int, row: Int, pattern: Int = 0): Tile? = mapper.backgroundTile(column, column, row, pattern)

    /** The palette the cartridge supplies, times four, or -1 where the attribute table decides. */
    fun suppliedPalette(column: Int, row: Int): Int = mapper.backgroundAttribute(column, column, row)

    /** The page the cartridge supplies a tile from, or null where it leaves the PPU to its own. */
    fun suppliedPage(fetch: Int, column: Int = fetch, row: Int = 0): Int? =
        mapper.backgroundTile(fetch, column, row, 0)?.let { pageOfTile.getValue(it) }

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

    /** Writes a byte of PPU memory the way a game does, through `$2006` and `$2007`. */
    fun poke(address: Int, value: Int) {
        point(address)
        write(0x2007, value)
        point(0)
    }

    /** Reads a byte of PPU memory back through `$2007`. */
    fun peek(address: Int): Int {
        point(address)
        read(0x2007) // nametable reads come back one read late
        val value = read(0x2007)
        point(0)
        return value
    }

    /** The VRAM address doubles as the scroll position, so every access puts it back. */
    private fun point(address: Int) {
        write(0x2006, address shr 8)
        write(0x2006, address and 0xFF)
    }

    /** A backdrop of `$0F`, and colours `$p1` to `$p3` in background palette p. */
    fun palettes() {
        poke(0x3F00, 0x0F)
        for (palette in 0..3) {
            for (colour in 1..3) poke(0x3F00 + palette * 4 + colour, palette * 0x10 + colour)
        }
    }

    /** Runs the PPU for whole frames, and the few dots after the last in which it is handed over. */
    fun runFrames(count: Int) {
        nes.ppu.setCycles(count * 262 * 341 + 16)
        nes.ppu.emulateCycles()
    }

    fun runScanlines(count: Int) {
        nes.ppu.setCycles(count * 341)
        nes.ppu.emulateCycles()
    }

    /** The colour in the middle of the background cell at [column], [row] of the last frame. */
    fun cell(column: Int, row: Int): Int = console.pixel(column * 8 + 3, row * 8 + 3)

    fun colour(index: Int): Int = console.colour(index)
}

/** Makes one tile of CHR-ROM a solid block of [colour], 1 to 3. [bank] counts in 4 KB. */
private fun TestCartridge.solidTile(bank: Int, tile: Int, colour: Int) {
    val start = bank * 0x1000 + tile * 16
    for (line in 0..7) {
        chr[start + line] = (if (colour and 1 != 0) 0xFF else 0x00).toByte()
        chr[start + 8 + line] = (if (colour and 2 != 0) 0xFF else 0x00).toByte()
    }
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

        test("going to 8x8 sprites makes the MMC5 forget which set was written last") {
            // As measured on a cartridge: back in 8x16, $2007 stays with the sprites'
            // set until the background's is written again
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            bench.write(0x2000, 0x20)
            for (i in 0..7) bench.write(0x5120 + i, i)
            for (i in 0..3) bench.write(0x5128 + i, 20 + i)
            bench.dataPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)

            bench.write(0x2000, 0x00)
            bench.dataPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)

            bench.write(0x2000, 0x20)
            bench.dataPages() shouldBe listOf(0, 1, 2, 3, 4, 5, 6, 7)

            bench.write(0x512B, 23)
            bench.dataPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)
        }

        test("a write to the background's set while sprites are 8x8 does not count as the last") {
            val bench = Mmc5Bench()
            bench.write(0x5101, 3)
            bench.write(0x2000, 0x00)
            for (i in 0..7) bench.write(0x5120 + i, i)
            for (i in 0..3) bench.write(0x5128 + i, 20 + i)

            bench.write(0x2000, 0x20)

            // The registers took their values all the same
            bench.write(0x2001, 0x18)
            bench.backgroundPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)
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
            bench.suppliedTile(0, 0) shouldBe null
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

    context("nametables") {
        // $5105 has two bits for each of $2000, $2400, $2800 and $2C00, lowest first:
        // 0 and 1 are the console's two tables, 2 the extended RAM, 3 the fill pattern.

        test("each slot shows the table its two bits name") {
            val bench = Mmc5Bench()
            bench.write(0x5105, 0b01_00_01_00) // the two tables side by side

            bench.poke(0x2000, 0x11)
            bench.poke(0x2400, 0x22)

            bench.peek(0x2800) shouldBe 0x11
            bench.peek(0x2C00) shouldBe 0x22
        }

        test("the same two tables can be stacked instead") {
            val bench = Mmc5Bench()
            bench.write(0x5105, 0b01_01_00_00)

            bench.poke(0x2000, 0x11)
            bench.poke(0x2800, 0x22)

            bench.peek(0x2400) shouldBe 0x11
            bench.peek(0x2C00) shouldBe 0x22
        }

        test("a table keeps its contents while no slot shows it") {
            val bench = Mmc5Bench()
            bench.write(0x5105, 0b01_01_01_01)
            bench.poke(0x2005, 0x33)

            bench.write(0x5105, 0b00_00_00_00)
            bench.peek(0x2005) shouldBe 0x00

            bench.write(0x5105, 0b00_00_00_01)
            bench.peek(0x2005) shouldBe 0x33
        }

        test("the extended RAM can be a third table, written through the PPU") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 0)
            bench.write(0x5105, 0b10_01_00_00)

            bench.poke(0x2C05, 0x5A)

            bench.peek(0x2C05) shouldBe 0x5A
            bench.write(0x5104, 2) // as plain RAM, the CPU can read it back
            bench.read(0x5C05) shouldBe 0x5A
        }

        test("what the CPU writes to the extended RAM shows in the table") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 0)
            bench.write(0x5105, 0b10_10_10_10)
            bench.scanlines(0..0) // such a write only takes while the PPU is drawing

            bench.write(0x5C05, 0x5A)
            bench.write(0x5FC0, 0b11_10_01_00)

            bench.peek(0x2005) shouldBe 0x5A
            // The last 64 bytes are the table's attributes: palette 2 for the lower
            // left quarter of the first 32x32 pixels.
            bench.nes.ppu.nameTable[2]!!.getAttrib(0, 2).toInt() shouldBe 2 * 4
        }

        test("the extended RAM in use as plain RAM reads as a blank table, and is out of the PPU's reach") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 2)
            bench.write(0x5C05, 0x5A)
            bench.write(0x5105, 0b10_10_10_10)

            bench.peek(0x2005) shouldBe 0x00

            bench.poke(0x2005, 0x77)

            bench.peek(0x2005) shouldBe 0x00
            bench.read(0x5C05) shouldBe 0x5A
        }

        test("the table shows what the RAM holds as soon as it is a nametable again") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 2)
            bench.write(0x5C05, 0x5A)
            bench.write(0x5105, 0b10_10_10_10)

            bench.write(0x5104, 1)

            bench.peek(0x2005) shouldBe 0x5A
        }

        test("fill mode shows one tile in every cell") {
            val bench = Mmc5Bench()
            bench.write(0x5105, 0b11_11_11_11)

            bench.write(0x5106, 0x42)

            bench.peek(0x2000) shouldBe 0x42
            bench.peek(0x23BF) shouldBe 0x42
            bench.peek(0x2C00 + 517) shouldBe 0x42
        }

        test("fill mode gives every cell the same palette") {
            val bench = Mmc5Bench()
            bench.write(0x5105, 0b11_11_11_11)

            bench.write(0x5107, 0x02)

            // An attribute byte holds four palette numbers, one for each quarter.
            bench.peek(0x23C0) shouldBe 0b10_10_10_10
            bench.peek(0x23FF) shouldBe 0b10_10_10_10
            bench.nes.ppu.nameTable[3]!!.getAttrib(17, 9).toInt() shouldBe 2 * 4
        }

        test("the fill pattern cannot be written through the PPU") {
            val bench = Mmc5Bench()
            bench.write(0x5105, 0b11_11_11_11)
            bench.write(0x5106, 0x42)

            bench.poke(0x2000, 0x99)

            bench.peek(0x2000) shouldBe 0x42
        }

        test("fill mode can take one slot and leave the others as they were") {
            val bench = Mmc5Bench()
            bench.write(0x5105, 0b11_01_00_00)
            bench.write(0x5106, 0x42)

            bench.poke(0x2800, 0x11)

            bench.peek(0x2800) shouldBe 0x11
            bench.peek(0x2C00) shouldBe 0x42
        }

        test("the PPU draws the fill tile across the whole screen, in the fill colour's palette") {
            val bench = Mmc5Bench { solidTile(bank = 0, tile = 0x42, colour = 1) }
            bench.palettes()
            bench.write(0x5105, 0b11_11_11_11)
            bench.write(0x5106, 0x42)
            bench.write(0x5107, 0x03)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            // Corner to corner, short of the column the emulator blanks at either edge.
            bench.cell(1, 0) shouldBe bench.colour(0x31)
            bench.cell(17, 13) shouldBe bench.colour(0x31)
            bench.cell(30, 29) shouldBe bench.colour(0x31)
        }

        test("the PPU draws from the extended RAM when it is the table on screen") {
            val bench = Mmc5Bench { solidTile(bank = 0, tile = 0x42, colour = 2) }
            bench.palettes()
            bench.write(0x5104, 0)
            bench.write(0x5105, 0b10_10_10_10)
            bench.poke(0x2000 + 6 * 32 + 5, 0x42)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(5, 6) shouldBe bench.colour(0x02)
            bench.cell(6, 6) shouldBe bench.colour(0x0F)
        }
    }

    context("extended RAM") {
        // 1 KB at $5C00-$5FFF, and $5104 says what it is for: 0 a nametable, 1 extended
        // attributes, 2 plain RAM, 3 plain RAM that cannot be written.

        test("powers on read-only") {
            val bench = Mmc5Bench()

            bench.write(0x5C00, 0x12)

            bench.read(0x5C00) shouldBe 0x00
        }

        test("mode 2 makes it plain RAM") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 2)

            bench.write(0x5C00, 0x12)
            bench.write(0x5FFF, 0x34)

            bench.read(0x5C00) shouldBe 0x12
            bench.read(0x5FFF) shouldBe 0x34
        }

        test("mode 3 keeps what it holds and refuses writes") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 2)
            bench.write(0x5C00, 0x12)

            bench.write(0x5104, 3)
            bench.write(0x5C00, 0x99)

            bench.read(0x5C00) shouldBe 0x12
        }

        test("cannot be read back in modes 0 and 1") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 2)
            bench.write(0x5D00, 0x12)

            bench.write(0x5104, 0)
            bench.read(0x5D00) shouldBe 0x5D // open bus
            bench.write(0x5104, 1)
            bench.read(0x5D00) shouldBe 0x5D

            bench.write(0x5104, 2)
            bench.read(0x5D00) shouldBe 0x12
        }

        test("in modes 0 and 1 it takes a write while the PPU is drawing") {
            for (mode in 0..1) {
                val bench = Mmc5Bench()
                bench.write(0x5104, mode)
                bench.scanlines(0..0)

                bench.write(0x5C00, 0x12)

                bench.write(0x5104, 2)
                bench.read(0x5C00) shouldBe 0x12
            }
        }

        test("in modes 0 and 1 a write outside the picture leaves a zero") {
            for (mode in 0..1) {
                val bench = Mmc5Bench()
                bench.write(0x5104, 2)
                bench.write(0x5C00, 0x12)

                bench.write(0x5104, mode)
                bench.write(0x5C00, 0x34)

                bench.write(0x5104, 2)
                bench.read(0x5C00) shouldBe 0x00
            }
        }

        test("a reset makes it read-only again without clearing it") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 2)
            bench.write(0x5C00, 0x12)

            bench.mapper.reset()
            bench.write(0x5C00, 0x99)

            bench.read(0x5C00) shouldBe 0x12
        }

        test("can be found in CPU memory by tools that read it directly") {
            val bench = Mmc5Bench()
            bench.write(0x5104, 2)

            bench.write(0x5C05, 0x5A)

            bench.nes.cpuMemory.load(0x5C05).toInt() shouldBe 0x5A
        }
    }

    context("extended attributes") {
        // Extended RAM mode 1. The byte for a cell is AACCCCCC: a palette and a 4 KB
        // bank for that cell alone, in place of the attribute table's palette for a
        // 16x16 block and the bank registers. The RAM is filled in mode 2 here, where
        // it takes writes at any time.
        fun Mmc5Bench.extendedAttribute(column: Int, row: Int, value: Int) {
            write(0x5104, 2)
            write(0x5C00 + row * 32 + column, value)
            write(0x5104, 1)
        }

        test("give each cell a 4 KB bank of its own") {
            val bench = Mmc5Bench()
            bench.write(0x2001, 0x08)
            bench.extendedAttribute(column = 5, row = 6, value = 3)
            bench.extendedAttribute(column = 6, row = 6, value = 7)

            // 4 KB bank 3 is pages 12 to 15, and the tile number picks one of the four.
            bench.backgroundPageAt(5, 6, pattern = 0x00) shouldBe 12
            bench.backgroundPageAt(5, 6, pattern = 0x40) shouldBe 13
            bench.backgroundPageAt(5, 6, pattern = 0xFF) shouldBe 15
            bench.backgroundPageAt(6, 6, pattern = 0x00) shouldBe 28
            bench.backgroundPageAt(7, 6, pattern = 0x00) shouldBe 0
        }

        test("ignore the bank registers, the CHR mode and the PPU's choice of pattern table") {
            val bench = Mmc5Bench()
            bench.write(0x2001, 0x08)
            bench.write(0x5101, 3)
            for (i in 0..11) bench.write(0x5120 + i, 20 + i)
            bench.extendedAttribute(column = 5, row = 6, value = 3)

            bench.backgroundPageAt(5, 6, pattern = 0x100 + 0x40) shouldBe 13
        }

        test("give each cell a palette of its own") {
            val bench = Mmc5Bench()
            bench.write(0x2001, 0x08)
            bench.extendedAttribute(column = 5, row = 6, value = 0b10_000000)
            bench.extendedAttribute(column = 6, row = 6, value = 0b11_000000)

            // The PPU keeps a palette number as an offset into its colours: times four.
            bench.suppliedPalette(5, 6) shouldBe 2 * 4
            bench.suppliedPalette(6, 6) shouldBe 3 * 4
            bench.suppliedPalette(7, 6) shouldBe 0
        }

        test("take the top two bits of the bank from \$5130 as it stands when the tile is drawn") {
            val bench = Mmc5Bench(chrBanks = 128) // 1 MB: 256 banks of 4 KB
            bench.write(0x2001, 0x08)
            bench.extendedAttribute(column = 5, row = 6, value = 3)

            bench.write(0x5130, 1)
            bench.backgroundPageAt(5, 6, pattern = 0) shouldBe (64 + 3) * 4

            bench.write(0x5130, 3)
            bench.backgroundPageAt(5, 6, pattern = 0) shouldBe (192 + 3) * 4
        }

        test("wrap a bank number past the end of the ROM") {
            val bench = Mmc5Bench() // 32 KB: eight banks of 4 KB
            bench.write(0x2001, 0x08)
            bench.extendedAttribute(column = 5, row = 6, value = 9)

            bench.backgroundPageAt(5, 6, pattern = 0) shouldBe 1 * 4
        }

        test("apply in mode 1 only") {
            val bench = Mmc5Bench()
            bench.write(0x2001, 0x08)
            bench.extendedAttribute(column = 5, row = 6, value = 0b10_000011)

            bench.write(0x5104, 0)

            bench.suppliedTile(5, 6) shouldBe null
            bench.suppliedPalette(5, 6) shouldBe -1
        }

        test("stop while the MMC5 believes rendering is off") {
            val bench = Mmc5Bench()
            bench.extendedAttribute(column = 5, row = 6, value = 0b10_000011)

            // $2001 has not been written yet
            bench.suppliedTile(5, 6) shouldBe null
            bench.suppliedPalette(5, 6) shouldBe -1

            bench.write(0x2001, 0x08)
            bench.backgroundPageAt(5, 6, pattern = 0) shouldBe 12
            bench.suppliedPalette(5, 6) shouldBe 2 * 4

            bench.write(0x2001, 0x00)
            bench.suppliedTile(5, 6) shouldBe null
            bench.suppliedPalette(5, 6) shouldBe -1
        }

        // Tile $24 is a different solid colour in each of three banks.
        fun paintedBench() = Mmc5Bench {
            solidTile(bank = 0, tile = 0x24, colour = 1)
            solidTile(bank = 5, tile = 0x24, colour = 2)
            solidTile(bank = 6, tile = 0x24, colour = 3)
        }.apply { palettes() }

        test("are what the PPU draws: one bank and one palette a cell") {
            val bench = paintedBench()
            for (column in listOf(5, 7, 9)) bench.poke(0x2000 + 6 * 32 + column, 0x24)
            bench.extendedAttribute(column = 5, row = 6, value = 0b10_000101) // palette 2, bank 5
            bench.extendedAttribute(column = 7, row = 6, value = 0b01_000110) // palette 1, bank 6
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(5, 6) shouldBe bench.colour(0x22)
            bench.cell(7, 6) shouldBe bench.colour(0x13)
            bench.cell(9, 6) shouldBe bench.colour(0x01) // its byte is zero: bank 0, palette 0
            bench.cell(11, 6) shouldBe bench.colour(0x0F) // an empty cell
        }

        test("are not drawn by a PPU switched on behind the MMC5's back") {
            // A mirror of $2001 reaches the PPU and not the MMC5, which goes on
            // believing that nothing is being drawn.
            val bench = paintedBench()
            bench.poke(0x2000 + 6 * 32 + 5, 0x24)
            bench.extendedAttribute(column = 5, row = 6, value = 0b10_000101)
            bench.write(0x2009, 0x0A)

            bench.runFrames(2)

            bench.cell(5, 6) shouldBe bench.colour(0x01)
        }

        test("take the place of the fill colour, though not of the fill tile") {
            val bench = paintedBench()
            bench.write(0x5105, 0b11_11_11_11)
            bench.write(0x5106, 0x24)
            bench.write(0x5107, 0x03)
            bench.extendedAttribute(column = 5, row = 6, value = 0b10_000101)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(5, 6) shouldBe bench.colour(0x22)
            bench.cell(6, 6) shouldBe bench.colour(0x01) // palette 0 from its zero byte, not palette 3
        }

        test("can be rewritten while the picture is being drawn") {
            val bench = paintedBench()
            bench.write(0x5105, 0b11_11_11_11) // tile $24 in every cell
            bench.write(0x5106, 0x24)
            bench.write(0x5104, 1)
            bench.write(0x2001, 0x0A)
            bench.runFrames(1)

            // Scanline 100: row 6 is on screen already, row 20 is still to come.
            bench.runScanlines(21 + 100)
            bench.write(0x5C00 + 6 * 32 + 5, 0b10_000101)
            bench.write(0x5C00 + 20 * 32 + 5, 0b10_000101)

            bench.runFrames(1)
            bench.cell(5, 6) shouldBe bench.colour(0x01)
            bench.cell(5, 20) shouldBe bench.colour(0x22)

            bench.runFrames(1)
            bench.cell(5, 6) shouldBe bench.colour(0x22)
        }
    }

    context("vertical split") {
        // $5200 is ESxWWWWW: on or off, which side, and how many tiles from the left
        // edge of the screen the boundary is. Inside the region the picture comes from
        // the extended RAM laid out as a nametable, with a CHR bank of its own ($5202),
        // and it stays where it is whatever the PPU is scrolled to.

        /** Fills the extended RAM as the split region's nametable, cell by cell. */
        fun Mmc5Bench.splitTable(name: (column: Int, row: Int) -> Int) {
            write(0x5104, 2) // as plain RAM it takes writes at any time
            for (row in 0..29) {
                for (column in 0..31) write(0x5C00 + row * 32 + column, name(column, row))
            }
            write(0x5104, 0)
        }

        // Tiles $00, $40, $80 and $C0 are in the four pages of a 4 KB bank, so a page
        // number says which was drawn. With bank 3 selected those are pages 12 to 15.
        fun splitBench(name: (column: Int, row: Int) -> Int) = Mmc5Bench().apply {
            splitTable(name)
            write(0x5202, 3)
            write(0x2001, 0x08)
        }

        test("on the left, takes the tiles before the boundary") {
            val bench = splitBench { _, _ -> 0x40 }

            bench.write(0x5200, 0x80 or 8)

            for (fetch in 0..7) bench.suppliedPage(fetch) shouldBe 13
            for (fetch in 8..31) bench.suppliedPage(fetch) shouldBe null
        }

        test("on the right, takes the tiles from the boundary on") {
            val bench = splitBench { _, _ -> 0x40 }

            bench.write(0x5200, 0xC0 or 24)

            for (fetch in 0..23) bench.suppliedPage(fetch) shouldBe null
            for (fetch in 24..31) bench.suppliedPage(fetch) shouldBe 13
        }

        test("is read by place on the screen, not by the cell the PPU is fetching") {
            val bench = splitBench { column, _ -> (column % 4) * 0x40 }
            bench.write(0x5200, 0x80 or 8)

            // The PPU is scrolled somewhere else entirely; the third tile across is still column 2.
            bench.suppliedPage(fetch = 2, column = 17, row = 9) shouldBe 14
            bench.suppliedPage(fetch = 3, column = 18, row = 9) shouldBe 15
        }

        test("has a vertical scroll of its own, counted in scanlines from the top of the screen") {
            val bench = splitBench { _, row -> (row % 4) * 0x40 }
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5201, 16) // two rows down

            bench.scanlines(0..0)
            bench.suppliedPage(fetch = 0) shouldBe 14

            bench.scanlines(1..7)
            bench.suppliedPage(fetch = 0) shouldBe 14

            bench.scanlines(8..8)
            bench.suppliedPage(fetch = 0) shouldBe 15
        }

        test("wraps from the last row of its nametable to the first") {
            val bench = splitBench { _, row -> (row % 4) * 0x40 }
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5201, 232) // row 29

            bench.scanlines(0..7)
            bench.suppliedPage(fetch = 0) shouldBe 13

            bench.scanlines(8..8)
            bench.suppliedPage(fetch = 0) shouldBe 12
        }

        test("scrolled past the last row, shows the attribute bytes as tiles before it wraps") {
            val bench = splitBench { _, _ -> 0x00 }
            bench.write(0x5104, 2)
            bench.write(0x5C00 + 31 * 32, 0x80) // where a nametable keeps attributes
            bench.write(0x5104, 0)
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5201, 248)

            bench.scanlines(0..7)
            bench.suppliedPage(fetch = 0) shouldBe 14

            bench.scanlines(8..8)
            bench.suppliedPage(fetch = 0) shouldBe 12
        }

        test("draws from the bank in \$5202, whatever the bank registers say") {
            val bench = splitBench { _, _ -> 0x40 }
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5101, 3)
            for (i in 0..11) bench.write(0x5120 + i, 20 + i)

            bench.write(0x5202, 5)

            bench.suppliedPage(fetch = 0) shouldBe 5 * 4 + 1
        }

        test("takes its palettes from the attribute bytes of the extended RAM") {
            val bench = splitBench { _, _ -> 0x00 }
            bench.write(0x5104, 2)
            bench.write(0x5FC0, 0b11_10_01_00) // the first 32x32 pixels of the region
            bench.write(0x5104, 0)
            bench.write(0x5200, 0x80 or 8)

            // The byte is the region's own, and so is the choice of quarter: both go by
            // where the tile is in the region. The PPU is fetching some other cell.
            bench.mapper.backgroundAttribute(0, 17, 9) shouldBe 0 * 4
            bench.mapper.backgroundAttribute(2, 19, 9) shouldBe 1 * 4

            bench.write(0x5201, 16) // two rows down the region's nametable
            bench.mapper.backgroundAttribute(0, 17, 9) shouldBe 2 * 4
            bench.mapper.backgroundAttribute(2, 19, 9) shouldBe 3 * 4

            bench.mapper.backgroundAttribute(8, 25, 9) shouldBe -1 // outside the region
        }

        test("takes each block of 4x4 tiles from its own attribute byte") {
            val bench = splitBench { _, _ -> 0x00 }
            bench.write(0x5104, 2)
            bench.write(0x5FC0 + 8 + 1, 0b00_00_00_11) // rows 4-7, columns 4-7
            bench.write(0x5104, 0)
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5201, 32) // four rows down

            bench.mapper.backgroundAttribute(4, 0, 0) shouldBe 3 * 4
            bench.mapper.backgroundAttribute(6, 0, 0) shouldBe 0 * 4
            bench.mapper.backgroundAttribute(3, 0, 0) shouldBe 0 * 4
        }

        test("is off unless bit 7 of \$5200 is set") {
            val bench = splitBench { _, _ -> 0x40 }

            bench.write(0x5200, 0x00 or 8)

            bench.suppliedPage(fetch = 0) shouldBe null
        }

        test("is off while the extended RAM is plain RAM") {
            val bench = splitBench { _, _ -> 0x40 }
            bench.write(0x5200, 0x80 or 8)
            bench.suppliedPage(fetch = 0) shouldBe 13

            bench.write(0x5104, 2)
            bench.suppliedPage(fetch = 0) shouldBe null

            bench.write(0x5104, 3)
            bench.suppliedPage(fetch = 0) shouldBe null
        }

        test("is off while the MMC5 believes rendering is off") {
            val bench = splitBench { _, _ -> 0x40 }
            bench.write(0x5200, 0x80 or 8)

            bench.write(0x2001, 0x00)

            bench.suppliedPage(fetch = 0) shouldBe null
            bench.mapper.backgroundAttribute(0, 0, 0) shouldBe -1
        }

        test("leaves extended attributes to the rest of the screen") {
            val bench = splitBench { _, _ -> 0x40 }
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5104, 2)
            bench.write(0x5C00 + 20, 0b10_000111) // palette 2, bank 7 for column 20 of the top row
            bench.write(0x5104, 1)

            // Inside the region the same RAM is a nametable and nothing else
            bench.suppliedPage(fetch = 0) shouldBe 13
            // Outside it, each cell has its own bank and palette as usual
            bench.suppliedPage(fetch = 20) shouldBe 7 * 4
            bench.suppliedPalette(20, 0) shouldBe 2 * 4
        }

        test("is switched off by a reset") {
            val bench = splitBench { _, _ -> 0x40 }
            bench.write(0x5200, 0x80 or 8)

            bench.mapper.reset()
            bench.write(0x5104, 0) // the reset also made the extended RAM read-only

            bench.suppliedPage(fetch = 0) shouldBe null
        }

        // What the PPU makes of it. The main picture is tile $24 everywhere, through
        // fill mode: colour 1 in palette 0. The split region's nametable alternates
        // rows of tile $30 and tile $31, which in its bank are colours 2 and 3, and its
        // attribute bytes ask for palette 2 everywhere.
        fun paintedBench() = Mmc5Bench {
            solidTile(bank = 0, tile = 0x24, colour = 1)
            solidTile(bank = 5, tile = 0x30, colour = 2)
            solidTile(bank = 5, tile = 0x31, colour = 3)
        }.apply {
            palettes()
            write(0x5105, 0b11_11_11_11)
            write(0x5106, 0x24)
            splitTable { _, row -> 0x30 + row % 2 }
            write(0x5104, 2)
            for (i in 0x3C0..0x3FF) write(0x5C00 + i, 0b10_10_10_10)
            write(0x5104, 0)
            write(0x5202, 5)
        }

        test("the PPU draws the region from the extended RAM and the rest as before") {
            val bench = paintedBench()
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(1, 6) shouldBe bench.colour(0x22)
            bench.cell(7, 6) shouldBe bench.colour(0x22)
            bench.cell(7, 7) shouldBe bench.colour(0x23)
            bench.cell(8, 6) shouldBe bench.colour(0x01)
            bench.cell(30, 7) shouldBe bench.colour(0x01)
        }

        test("the PPU draws a region on the right the same way") {
            val bench = paintedBench()
            bench.write(0x5200, 0xC0 or 24)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(23, 6) shouldBe bench.colour(0x01)
            bench.cell(24, 6) shouldBe bench.colour(0x22)
            bench.cell(30, 7) shouldBe bench.colour(0x23)
        }

        test("the region stays put when the rest of the picture is scrolled sideways") {
            val bench = paintedBench()
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x2005, 5 * 8) // five tiles across
            bench.write(0x2005, 0)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(1, 6) shouldBe bench.colour(0x22)
            bench.cell(7, 7) shouldBe bench.colour(0x23)
            bench.cell(8, 6) shouldBe bench.colour(0x01)
        }

        test("the region's palettes stay put as well") {
            // Each quarter of an attribute byte asks for a different palette. Two tiles
            // of sideways scroll would swap the quarters over if the PPU's cell chose.
            val bench = paintedBench()
            bench.write(0x5104, 2)
            for (i in 0x3C0..0x3FF) bench.write(0x5C00 + i, 0b11_10_01_00)
            bench.write(0x5104, 0)
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x2005, 2 * 8)
            bench.write(0x2005, 0)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(1, 4) shouldBe bench.colour(0x02) // top left of a block
            bench.cell(2, 4) shouldBe bench.colour(0x12) // top right
            bench.cell(1, 6) shouldBe bench.colour(0x22) // bottom left
            bench.cell(2, 6) shouldBe bench.colour(0x32) // bottom right
            bench.cell(8, 6) shouldBe bench.colour(0x01)
        }

        test("the region scrolls on its own: a whole row here, and its rows change places") {
            val bench = paintedBench()
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5201, 8)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.cell(7, 6) shouldBe bench.colour(0x23)
            bench.cell(7, 7) shouldBe bench.colour(0x22)
            bench.cell(8, 6) shouldBe bench.colour(0x01)
        }

        test("the region can scroll by a part of a row, changing tiles in the middle of the PPU's") {
            // Boards are wired so that the PPU still chooses which line of a tile is
            // drawn; only the choice of tile follows the region's scroll. Out of step
            // by four lines, a row of the region starts half way down a row of the PPU's.
            val bench = paintedBench()
            bench.write(0x5200, 0x80 or 8)
            bench.write(0x5201, 4)
            bench.write(0x2001, 0x0A)

            bench.runFrames(2)

            bench.console.pixel(7 * 8 + 3, 6 * 8 + 2) shouldBe bench.colour(0x22) // region line 54: row 6
            bench.console.pixel(7 * 8 + 3, 6 * 8 + 5) shouldBe bench.colour(0x23) // region line 57: row 7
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

    context("savestates") {
        // The mapper's own part of a savestate, carried from one console to another
        // that has the same cartridge in it and nothing else in common.
        fun Mmc5Bench.restoredElsewhere(): Mmc5Bench {
            val state = ByteBuffer(1024, ByteBuffer.BO_LITTLE_ENDIAN)
            mapper.stateSave(state)
            state.goTo(0)
            return Mmc5Bench().also { it.mapper.stateLoad(state) }
        }

        test("carry the PRG mode and banks") {
            val saved = Mmc5Bench()
            saved.write(0x5100, 2)
            saved.write(0x5115, 0x85)
            saved.write(0x5116, 0x87)
            saved.write(0x5117, 0x89)

            val restored = saved.restoredElsewhere()

            restored.read(0x8000) shouldBe 4
            restored.read(0xA000) shouldBe 5
            restored.read(0xC000) shouldBe 7
            restored.read(0xE000) shouldBe 9
            // The registers came across, not only what they showed:
            restored.write(0x5100, 3)
            restored.read(0xA000) shouldBe 5
            restored.read(0xC000) shouldBe 7
        }

        test("carry PRG-RAM, the banks out of view included, and whether it is unlocked") {
            val saved = Mmc5Bench()
            saved.unlockRam()
            saved.write(0x5113, 3)
            saved.write(0x6000, 0x33)
            saved.write(0x5113, 0)
            saved.write(0x6000, 0x11)

            val restored = saved.restoredElsewhere()

            restored.read(0x6000) shouldBe 0x11
            restored.write(0x5113, 3)
            restored.read(0x6000) shouldBe 0x33
            restored.write(0x6000, 0x44) // still unlocked
            restored.read(0x6000) shouldBe 0x44
        }

        test("carry the CHR mode, both sets of banks and what was overheard from the PPU") {
            val saved = Mmc5Bench()
            saved.write(0x2000, 0x20) // 8x16 sprites
            saved.write(0x2001, 0x18)
            saved.write(0x5101, 3)
            for (i in 0..7) saved.write(0x5120 + i, 8 + i)
            for (i in 0..3) saved.write(0x5128 + i, 20 + i)

            val restored = saved.restoredElsewhere()

            restored.spritePages() shouldBe listOf(8, 9, 10, 11, 12, 13, 14, 15)
            restored.backgroundPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)
            restored.dataPages() shouldBe listOf(20, 21, 22, 23, 20, 21, 22, 23)
            // The ten-bit registers came across: a bigger bank size picks other bits of them
            restored.write(0x5101, 1)
            restored.spritePages() shouldBe saved.also { it.write(0x5101, 1) }.spritePages()
        }

        test("carry the extended RAM and what it is used for") {
            val saved = Mmc5Bench()
            saved.write(0x2001, 0x08)
            saved.write(0x5104, 2)
            saved.write(0x5C00 + 6 * 32 + 5, 0b10_000011)
            saved.write(0x5104, 1)

            val restored = saved.restoredElsewhere()

            restored.backgroundPageAt(5, 6, pattern = 0) shouldBe 12
            restored.suppliedPalette(5, 6) shouldBe 2 * 4
            restored.nes.cpuMemory.load(0x5C00 + 6 * 32 + 5).toInt() shouldBe 0b10_000011
            restored.write(0x5104, 2)
            restored.read(0x5C00 + 6 * 32 + 5) shouldBe 0b10_000011
        }

        test("carry the nametable layout, the extended RAM as a table and the fill pattern") {
            val saved = Mmc5Bench()
            saved.write(0x5104, 0)
            saved.write(0x5105, 0b11_10_01_00)
            saved.write(0x5106, 0x42)
            saved.write(0x5107, 0x02)
            saved.poke(0x2805, 0x5A) // into the extended RAM

            val restored = saved.restoredElsewhere()

            restored.poke(0x2405, 0x77)
            restored.peek(0x2005) shouldBe 0x00 // a different table from $2400
            restored.peek(0x2805) shouldBe 0x5A
            restored.peek(0x2C05) shouldBe 0x42
            restored.peek(0x2FC0) shouldBe 0b10_10_10_10
        }

        test("carry the scanline counter, a pending IRQ and the line to the CPU") {
            val saved = Mmc5Bench()
            saved.write(0x5203, 5)
            saved.write(0x5204, 0x80)
            saved.scanlines(0..5)

            val restored = saved.restoredElsewhere()

            restored.irq shouldBe true
            restored.read(0x5204) shouldBe 0xC0
            restored.irq shouldBe false
            // The count goes on from where it was: with the target moved to 8, three more lines
            restored.write(0x5203, 8)
            restored.scanlines(6..7)
            restored.irq shouldBe false
            restored.scanlines(8..8)
            restored.irq shouldBe true
        }

        test("carry the vertical split") {
            val saved = Mmc5Bench()
            saved.write(0x2001, 0x08)
            saved.write(0x5104, 2)
            for (row in 0..29) saved.write(0x5C00 + row * 32 + 24, (row % 4) * 0x40)
            saved.write(0x5104, 0)
            saved.write(0x5200, 0xC0 or 24) // the right-hand quarter of the screen
            saved.write(0x5201, 16)
            saved.write(0x5202, 3)

            val restored = saved.restoredElsewhere()

            restored.suppliedPage(fetch = 23) shouldBe null
            restored.suppliedPage(fetch = 24) shouldBe 14 // bank 3, and two rows down its table
        }

        test("carry the multiplier's operands") {
            val saved = Mmc5Bench()
            saved.write(0x5205, 12)
            saved.write(0x5206, 34)

            val restored = saved.restoredElsewhere()

            restored.read(0x5205) shouldBe 0x98
            restored.read(0x5206) shouldBe 0x01
        }

        test("leave the mapper alone when the state is in a format it does not know") {
            val state = ByteBuffer(1024, ByteBuffer.BO_LITTLE_ENDIAN)
            MapperDefault(TestConsole().nes).stateSave(state) // what every mapper's state starts with
            state.putInt(99)
            repeat(64) { state.putInt(2) }
            state.goTo(0)
            val bench = Mmc5Bench()
            bench.write(0x5114, 0x83)

            bench.mapper.stateLoad(state)

            bench.read(0x8000) shouldBe 3
            bench.read(0xE000) shouldBe 15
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
