package knes.emulator.ppu

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import knes.emulator.ByteBuffer
import knes.emulator.ROM
import knes.emulator.TestConsole
import knes.emulator.Tile
import knes.emulator.mappers.MemoryMapper
import knes.emulator.rom.ROMData

/** A cartridge that does nothing on the CPU side and records what the PPU asks it. */
private class RecordingCartridge : MemoryMapper, PpuBusExtension {
    val lines = mutableListOf<Int>()
    var stops = 0
    val nametableWrites = mutableListOf<Triple<Int, Int, Int>>()
    var acceptNametableWrites = true
    var acceptPatternWrites = true
    var tileAt: (column: Int, row: Int, pattern: Int) -> Tile? = { _, _, _ -> null }
    var attributeAt: (column: Int, row: Int) -> Int = { _, _ -> -1 }
    var onScanline: (line: Int) -> Unit = {}

    /** Where on the screen each nametable cell was last fetched for: cell to fetch number. */
    val fetches = mutableMapOf<Pair<Int, Int>, Int>()

    override fun scanlineStarted(line: Int) {
        lines += line
        onScanline(line)
    }
    override fun renderingStopped() { stops++ }
    override fun backgroundTile(fetch: Int, column: Int, row: Int, pattern: Int): Tile? {
        fetches[column to row] = fetch
        return tileAt(column, row, pattern)
    }
    override fun backgroundAttribute(fetch: Int, column: Int, row: Int): Int = attributeAt(column, row)
    override fun nametableWrite(table: Int, offset: Int, value: Int): Boolean {
        nametableWrites += Triple(table, offset, value)
        return acceptNametableWrites
    }
    override fun patternWrite(address: Int, value: Int): Boolean = acceptPatternWrites

    override fun loadROM(romData: ROMData?) {}
    override fun write(address: Int, value: Short) {}
    override fun load(address: Int): Short = 0
    override fun joy1Read(): Short = 0
    override fun joy2Read(): Short = 0
    override fun reset() {}
    override fun clockIrqCounter() {}
    override fun loadBatteryRam() {}
    override fun destroy() {}
    override fun stateLoad(buf: ByteBuffer?) {}
    override fun stateSave(buf: ByteBuffer?) {}
    override fun setMouseState(pressed: Boolean, x: Int, y: Int) {}
    override fun latchAccess(address: Int) {}
}

/** One PPU with a [RecordingCartridge] plugged in, driven the way the CPU drives it. */
private class Bench {
    val console = TestConsole()
    val ppu: PPU = console.nes.ppu
    val cartridge = RecordingCartridge().also { ppu.setMapper(it) }

    fun poke(address: Int, value: Int) {
        point(address)
        ppu.vramWrite(value.toShort())
        point(0)
    }

    fun peek(address: Int): Int {
        point(address)
        ppu.vramLoad() // nametable reads come back one read late
        val value = ppu.vramLoad().toInt() and 0xFF
        point(0)
        return value
    }

    /** The VRAM address doubles as the scroll position, so every access puts it back. */
    private fun point(address: Int) {
        ppu.writeVRAMAddress(address shr 8)
        ppu.writeVRAMAddress(address and 0xFF)
    }

    /** Runs whole frames, and the few dots after the last one in which it is handed over. */
    fun runFrames(count: Int) {
        ppu.setCycles(count * 262 * 341 + 16)
        ppu.emulateCycles()
    }
}

private fun solidTile(colour: Int) = Tile().apply {
    val low = if (colour and 1 != 0) 0xFF else 0
    val high = if (colour and 2 != 0) 0xFF else 0
    for (line in 0..7) setScanline(line, low.toShort(), high.toShort())
}

class PpuBusExtensionTest : FunSpec({

    context("a nametable layout chosen by the cartridge") {
        test("puts the chosen table in each slot") {
            val bench = Bench()
            bench.ppu.setNametableLayout(1, 0, 3, 2)

            bench.poke(0x2000, 0x11)
            bench.poke(0x2400, 0x22)
            bench.poke(0x2800, 0x33)
            bench.poke(0x2C00, 0x44)

            bench.ppu.nameTable[1]!!.getTileIndex(0, 0).toInt() shouldBe 0x11
            bench.ppu.nameTable[0]!!.getTileIndex(0, 0).toInt() shouldBe 0x22
            bench.ppu.nameTable[3]!!.getTileIndex(0, 0).toInt() shouldBe 0x33
            bench.ppu.nameTable[2]!!.getTileIndex(0, 0).toInt() shouldBe 0x44
        }

        test("shows one table through every slot it is mapped to") {
            val bench = Bench()
            bench.ppu.setNametableLayout(2, 2, 2, 2)

            bench.poke(0x2005, 0x5A)

            bench.peek(0x2405) shouldBe 0x5A
            bench.peek(0x2805) shouldBe 0x5A
            bench.peek(0x2C05) shouldBe 0x5A
        }

        test("carries over to the mirror of the nametables at \$3000") {
            val bench = Bench()
            bench.ppu.setNametableLayout(0, 0, 1, 1)

            bench.poke(0x3400, 0x66)

            bench.peek(0x2000) shouldBe 0x66
            bench.ppu.nameTable[0]!!.getTileIndex(0, 0).toInt() shouldBe 0x66
        }

        test("asks the cartridge about a write, naming the table and where in it") {
            val bench = Bench()
            bench.ppu.setNametableLayout(0, 1, 2, 3)

            bench.poke(0x2800 + 0x123, 0x77)
            bench.poke(0x2C00 + 0x3C1, 0x88)

            bench.cartridge.nametableWrites shouldContainExactly
                listOf(Triple(2, 0x123, 0x77), Triple(3, 0x3C1, 0x88))
        }

        test("drops a write the cartridge refuses") {
            val bench = Bench()
            bench.ppu.setNametableLayout(0, 1, 2, 3)
            bench.cartridge.acceptNametableWrites = false

            bench.poke(0x2C00, 0x99)

            bench.peek(0x2C00) shouldBe 0
            bench.ppu.nameTable[3]!!.getTileIndex(0, 0).toInt() shouldBe 0
        }

        test("decodes attribute bytes into the table they were written to") {
            val bench = Bench()
            bench.ppu.setNametableLayout(1, 1, 1, 1)

            bench.poke(0x23C0, 0b11_10_01_00)

            // One attribute byte covers a 4x4 block of tiles, a 2x2 quadrant per pair of bits.
            val table = bench.ppu.nameTable[1]!!
            table.getAttrib(0, 0).toInt() shouldBe 0
            table.getAttrib(2, 0).toInt() shouldBe 4
            table.getAttrib(0, 2).toInt() shouldBe 8
            table.getAttrib(2, 2).toInt() shouldBe 12
        }

        test("lets the cartridge fill a table of its own without being asked about it") {
            val bench = Bench()
            bench.ppu.setNametableLayout(0, 1, 2, 3)

            bench.ppu.pokeNametable(3, 0x040, 0xAB)
            bench.ppu.pokeNametable(3, 0x3C0, 0xFF)

            bench.cartridge.nametableWrites.shouldBeEmpty()
            bench.peek(0x2C40) shouldBe 0xAB
            bench.ppu.nameTable[3]!!.getTileIndex(0, 2).toInt() shouldBe 0xAB
            bench.ppu.nameTable[3]!!.getAttrib(0, 0).toInt() shouldBe 12
        }

        test("gives way to an ordinary mirroring when one is selected again") {
            val bench = Bench()
            bench.ppu.setNametableLayout(3, 3, 3, 3)
            bench.ppu.setMirroring(ROM.HORIZONTAL_MIRRORING)

            bench.poke(0x2800, 0x42)

            bench.cartridge.nametableWrites.shouldBeEmpty()
            bench.peek(0x2C00) shouldBe 0x42
        }
    }

    context("scanlines") {
        test("are announced one by one while rendering, then the end of the frame") {
            val bench = Bench()
            bench.ppu.updateControlReg2(0x08) // background on

            bench.runFrames(1)

            bench.cartridge.lines shouldContainExactly (0..239).toList()
            bench.cartridge.stops shouldBe 1
        }

        test("are announced with only sprites switched on") {
            val bench = Bench()
            bench.ppu.updateControlReg2(0x10)

            bench.runFrames(1)

            bench.cartridge.lines.size shouldBe 240
        }

        test("are not announced while rendering is off, but the frame still ends") {
            val bench = Bench()
            bench.ppu.updateControlReg2(0x00)

            bench.runFrames(1)

            bench.cartridge.lines.shouldBeEmpty()
            bench.cartridge.stops shouldBe 1
        }
    }

    context("background fetches") {
        // A backdrop, and three colours in each of two background palettes.
        fun Bench.palettes() {
            poke(0x3F00, 0x0F)
            poke(0x3F01, 0x01); poke(0x3F02, 0x02); poke(0x3F03, 0x03)
            poke(0x3F09, 0x11); poke(0x3F0A, 0x12); poke(0x3F0B, 0x13)
        }

        test("use the tile the cartridge supplies for a cell, and the PPU's own elsewhere") {
            val bench = Bench()
            bench.palettes()
            bench.cartridge.tileAt = { column, row, _ -> if (column == 5 && row == 6) solidTile(2) else null }
            bench.ppu.updateControlReg2(0x0A)

            bench.runFrames(2)

            bench.console.pixel(5 * 8 + 3, 6 * 8 + 3) shouldBe bench.console.colour(0x02)
            bench.console.pixel(6 * 8 + 3, 6 * 8 + 3) shouldBe bench.console.colour(0x0F)
        }

        test("tell the cartridge which pattern the PPU would have used") {
            val bench = Bench()
            val asked = mutableMapOf<Pair<Int, Int>, Int>()
            bench.cartridge.tileAt = { column, row, pattern -> asked[column to row] = pattern; null }
            bench.poke(0x2000 + 3 * 32 + 4, 0x7E)
            bench.ppu.updateControlReg1(0x10) // background from the second pattern table
            bench.ppu.updateControlReg2(0x0A)

            bench.runFrames(2)

            asked[4 to 3] shouldBe 0x17E
            asked[5 to 3] shouldBe 0x100
        }

        test("tell the cartridge where on the screen a tile is, as well as which cell it comes from") {
            val bench = Bench()
            bench.ppu.updateControlReg2(0x0A)
            // Scrolled three tiles to the right: the screen starts at column 3.
            bench.ppu.scrollWrite((3 * 8).toShort())
            bench.ppu.scrollWrite(0.toShort())

            bench.runFrames(2)

            bench.cartridge.fetches[3 to 0] shouldBe 0
            bench.cartridge.fetches[31 to 0] shouldBe 28
            bench.cartridge.fetches[0 to 0] shouldBe 29 // the next nametable along
            bench.cartridge.fetches[2 to 5] shouldBe 31
        }

        test("fetch a row of tiles once, unless the cartridge asks for it again") {
            val bench = Bench()
            bench.palettes()
            // A different tile on every scanline, for a cartridge that says so and one that does not.
            var line = 0
            bench.cartridge.tileAt = { _, _, _ -> solidTile(1 + line % 2) }
            bench.ppu.updateControlReg2(0x0A)

            bench.cartridge.onScanline = { line = it }
            bench.runFrames(2)
            bench.console.pixel(100, 82) shouldBe bench.console.pixel(100, 83)

            bench.cartridge.onScanline = { line = it; bench.ppu.refetchBackground() }
            bench.runFrames(2)
            bench.console.pixel(100, 82) shouldBe bench.console.colour(0x01)
            bench.console.pixel(100, 83) shouldBe bench.console.colour(0x02)
        }

        test("use the palette the cartridge supplies for a cell") {
            val bench = Bench()
            bench.palettes()
            bench.cartridge.tileAt = { _, _, _ -> solidTile(3) }
            bench.cartridge.attributeAt = { column, row -> if (column == 9 && row == 4) 8 else -1 }
            bench.ppu.updateControlReg2(0x0A)

            bench.runFrames(2)

            bench.console.pixel(9 * 8 + 3, 4 * 8 + 3) shouldBe bench.console.colour(0x13)
            bench.console.pixel(10 * 8 + 3, 4 * 8 + 3) shouldBe bench.console.colour(0x03)
        }
    }

    context("pattern table writes") {
        test("are stored when the cartridge has RAM there") {
            val bench = Bench()

            bench.poke(0x0010, 0xFF) // low bit plane of tile 1, top row

            bench.peek(0x0010) shouldBe 0xFF
            bench.ppu.ptTile!![1].pix[0] shouldBe 1
        }

        test("are dropped when the cartridge says its patterns are in ROM") {
            val bench = Bench()
            bench.cartridge.acceptPatternWrites = false

            bench.poke(0x0010, 0xFF)

            bench.peek(0x0010) shouldBe 0
            bench.ppu.ptTile!![1].pix[0] shouldBe 0
        }
    }

    test("a cartridge that has been replaced is no longer told anything") {
        val bench = Bench()
        // The replacement is a plain mapper: it takes no part in the PPU's fetches.
        bench.ppu.setMapper(object : MemoryMapper by RecordingCartridge() {})
        bench.ppu.updateControlReg2(0x0A)

        bench.runFrames(1)

        bench.cartridge.lines.shouldBeEmpty()
        bench.cartridge.stops shouldBe 0
    }
})
