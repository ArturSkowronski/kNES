package knes.emulator.mappers

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import knes.emulator.ByteBuffer
import knes.emulator.TestCartridge
import knes.emulator.TestConsole

/** Just enough of a 6502 assembler to write a test program without counting bytes. */
private class Program(private val origin: Int) {
    private val code = mutableListOf<Int>()

    /** The address of the next instruction. */
    val here: Int get() = origin + code.size

    fun lda(value: Int) = emit(0xA9, value)
    fun ldx(value: Int) = emit(0xA2, value)
    fun ldy(value: Int) = emit(0xA0, value)
    fun dex() = emit(0xCA)
    fun dey() = emit(0x88)
    fun ldaFrom(address: Int) = emit(0xAD, address and 0xFF, address shr 8)
    fun sta(address: Int) = emit(0x8D, address and 0xFF, address shr 8)
    fun inc(address: Int) = emit(0xEE, address and 0xFF, address shr 8)
    fun bit(address: Int) = emit(0x2C, address and 0xFF, address shr 8)
    fun jmp(address: Int) = emit(0x4C, address and 0xFF, address shr 8)
    fun jmpThrough(address: Int) = emit(0x6C, address and 0xFF, address shr 8)
    fun beq(target: Int) = emit(0xF0, (target - (here + 2)) and 0xFF)
    fun bne(target: Int) = emit(0xD0, (target - (here + 2)) and 0xFF)
    fun sei() = emit(0x78)
    fun cli() = emit(0x58)
    fun rti() = emit(0x40)

    /** Loads [value] and stores it at [address]: most of what a setup routine does. */
    fun poke(address: Int, value: Int) {
        lda(value)
        sta(address)
    }

    /** Nothing more to do — but interrupts still arrive. */
    fun spin() = jmp(here)

    /** Passes the time: a round is about 1,280 cycles, a little over eleven scanlines. */
    fun delay(rounds: Int) {
        ldy(rounds)
        ldx(0)
        val loop = here
        dex()
        bne(loop)
        dey()
        bne(loop)
    }

    fun bytes(): IntArray = code.toIntArray()

    private fun emit(vararg bytes: Int) {
        code += bytes.toList()
    }
}

/**
 * An MMC5 cartridge with a program on it, and the console to run it.
 *
 * Every 8 KB of PRG is filled with its own bank number and the program goes on top, in
 * the last bank — the one the MMC5 shows at `$E000` from power-on, whatever else is
 * switched. Both interrupts return at once unless the test gives them something to do.
 */
private class Mmc5Game(chrBanks: Int = 4) {
    val cartridge = TestCartridge(mapper = 5, prgBanks = 8, chrBanks).numberPrgBanks().numberChrPages()

    init {
        cartridge.vectors(nmi = NMI, reset = RESET, irq = IRQ)
        nmi { rti() }
        irq { rti() }
    }

    fun reset(body: Program.() -> Unit) = routine(RESET, body)

    fun nmi(body: Program.() -> Unit) = routine(NMI, body)

    fun irq(body: Program.() -> Unit) = routine(IRQ, body)

    fun routine(address: Int, body: Program.() -> Unit) {
        cartridge.program(address, *Program(address).apply(body).bytes())
    }

    /** Makes one tile of CHR-ROM a solid block of [colour], 1 to 3. [bank] counts in 4 KB. */
    fun solidTile(bank: Int, tile: Int, colour: Int) {
        val start = bank * 0x1000 + tile * 16
        for (line in 0..7) {
            cartridge.chr[start + line] = (if (colour and 1 != 0) 0xFF else 0x00).toByte()
            cartridge.chr[start + 8 + line] = (if (colour and 2 != 0) 0xFF else 0x00).toByte()
        }
    }

    /** A console with this cartridge in it, switched on. */
    fun boot(): TestConsole = TestConsole().also { console ->
        check(console.nes.loadRom(cartridge.file().absolutePath)) { "the test cartridge did not load" }
    }

    companion object {
        const val RESET = 0xE000
        const val NMI = 0xF000
        const val IRQ = 0xF800
    }
}

/** A backdrop of `$0F`, colours `$p1` to `$p3` in background palette p, and the scroll back at the top left. */
private fun Program.palettes() {
    poke(0x2006, 0x3F)
    poke(0x2006, 0x00)
    for (palette in 0..3) {
        poke(0x2007, 0x0F)
        for (colour in 1..3) poke(0x2007, palette * 0x10 + colour)
    }
    poke(0x2006, 0x00)
    poke(0x2006, 0x00)
}

private fun TestConsole.runFrames(count: Int) = repeat(count) { nes.stepFrame() }

private fun TestConsole.ram(address: Int): Int = nes.readByte(address)

/**
 * The MMC5 as a game meets it: 6502 code on a mapper 5 cartridge, loaded and run the way
 * any ROM is. [MapperMMC5Test] has the register-by-register detail; this is whether the
 * pieces add up to a cartridge a program can use.
 */
class MapperMMC5ProgramTest : FunSpec({

    test("a mapper 5 cartridge starts from the reset vector in its last bank") {
        val game = Mmc5Game()
        game.reset {
            poke(0x0000, 0x42)
            spin()
        }
        val console = game.boot()

        console.runFrames(1)

        console.ram(0x0000) shouldBe 0x42
        console.nes.isMapperSupported shouldBe true
        console.errors shouldBe emptyList()
    }

    test("a program switches PRG banks and finds them where it put them") {
        val game = Mmc5Game()
        game.reset {
            poke(0x5114, 0x83) // bank 3 at $8000
            ldaFrom(0x8000)
            sta(0x0000)
            poke(0x5100, 0x02) // 16 KB at $8000, 8 KB at $C000, 8 KB at $E000
            poke(0x5115, 0x85) // banks 4 and 5
            poke(0x5116, 0x86)
            ldaFrom(0x8000)
            sta(0x0001)
            ldaFrom(0xA000)
            sta(0x0002)
            ldaFrom(0xC000)
            sta(0x0003)
            spin()
        }
        val console = game.boot()

        console.runFrames(1)

        console.ram(0x0000) shouldBe 3
        console.ram(0x0001) shouldBe 4
        console.ram(0x0002) shouldBe 5
        console.ram(0x0003) shouldBe 6
    }

    test("an indirect jump reads its pointer from the bank that is switched in") {
        // This CPU fetches the pointer of JMP (addr) straight from its own memory
        // rather than through the mapper, so a bank has to really be there.
        val game = Mmc5Game()
        val landing = 0xE100
        game.cartridge.prg[3 * 0x2000] = (landing and 0xFF).toByte()
        game.cartridge.prg[3 * 0x2000 + 1] = (landing shr 8).toByte()
        game.reset {
            poke(0x5114, 0x83)
            jmpThrough(0x8000)
        }
        game.routine(landing) {
            poke(0x0000, 0x77)
            spin()
        }
        val console = game.boot()

        console.runFrames(1)

        console.ram(0x0000) shouldBe 0x77
    }

    test("a program keeps data in PRG-RAM across bank switches, and can map it where ROM was") {
        val game = Mmc5Game()
        game.reset {
            poke(0x6000, 0x99) // still locked: lost
            ldaFrom(0x6000)
            sta(0x0000)

            poke(0x5102, 0x02) // the two keys
            poke(0x5103, 0x01)
            poke(0x5113, 0x00)
            poke(0x6000, 0xAA)
            poke(0x5113, 0x01)
            poke(0x6000, 0xBB)

            poke(0x5113, 0x00)
            ldaFrom(0x6000)
            sta(0x0001)

            poke(0x5114, 0x01) // bit 7 clear: RAM bank 1 at $8000
            ldaFrom(0x8000)
            sta(0x0002)
            spin()
        }
        val console = game.boot()

        console.runFrames(1)

        console.ram(0x0000) shouldBe 0x00
        console.ram(0x0001) shouldBe 0xAA
        console.ram(0x0002) shouldBe 0xBB
    }

    test("a program multiplies with \$5205 and \$5206") {
        val game = Mmc5Game()
        game.reset {
            poke(0x5205, 200)
            poke(0x5206, 123)
            ldaFrom(0x5205)
            sta(0x0000)
            ldaFrom(0x5206)
            sta(0x0001)
            spin()
        }
        val console = game.boot()

        console.runFrames(1)

        // 200 x 123 = 24600 = $6018
        console.ram(0x0000) shouldBe 0x18
        console.ram(0x0001) shouldBe 0x60
    }

    // A screen of one tile through fill mode, in palette 1 from the top of every frame
    // and in palette 2 from scanline 100 down, where the MMC5's IRQ arrives. The two
    // handlers count how often they ran, at $10 and $11.
    fun splitScreenGame() = Mmc5Game().apply {
        solidTile(bank = 0, tile = 0x24, colour = 1)
        reset {
            sei()
            poke(0x4017, 0x40) // the APU's own IRQ off, as every game does
            palettes()
            poke(0x5105, 0xFF)
            poke(0x5106, 0x24)
            poke(0x5107, 0x01)
            poke(0x5203, 100)
            poke(0x5204, 0x80)
            poke(0x2000, 0x80) // NMI at vertical blank
            poke(0x2001, 0x0A) // background on
            cli()
            spin()
        }
        nmi {
            poke(0x5107, 0x01)
            inc(0x0010)
            rti()
        }
        irq {
            bit(0x5204) // acknowledge
            poke(0x5107, 0x02)
            inc(0x0011)
            rti()
        }
    }

    test("the scanline IRQ lets a program change the picture part of the way down") {
        val console = splitScreenGame().boot()

        console.runFrames(4)

        // From the second line: this PPU leaves the first one black under an opaque background.
        console.pixel(128, 1) shouldBe console.colour(0x11)
        console.pixel(128, 99) shouldBe console.colour(0x11)
        // The MMC5 raises the IRQ as scanline 100 starts. A scanline is drawn whole
        // here, so the handler's write shows from the next one; on the console it
        // would show part of the way along this one.
        console.pixel(128, 100) shouldBe console.colour(0x11)
        console.pixel(128, 101) shouldBe console.colour(0x21)
        console.pixel(128, 239) shouldBe console.colour(0x21)
    }

    test("the scanline IRQ arrives once a frame, and stops when rendering does") {
        val console = splitScreenGame().boot()
        console.runFrames(4)
        val nmis = console.ram(0x0010)
        val irqs = console.ram(0x0011)

        console.runFrames(3)

        console.ram(0x0010) shouldBe nmis + 3
        console.ram(0x0011) shouldBe irqs + 3

        // Rendering off: the PPU fetches nothing, so the MMC5 has nothing to count.
        console.nes.memoryMapper!!.write(0x2001, 0x00)
        console.runFrames(3)

        console.ram(0x0010) shouldBe nmis + 6
        console.ram(0x0011) shouldBe irqs + 3
    }

    test("an IRQ raised while interrupts are masked is still there when they are unmasked") {
        val game = Mmc5Game()
        game.reset {
            sei()
            poke(0x4017, 0x40)
            poke(0x5203, 10)
            poke(0x5204, 0x80)
            poke(0x2000, 0x80)
            poke(0x2001, 0x0A)
            // Wait for the top of a frame, then until that frame is well past scanline 10
            val wait = here
            ldaFrom(0x0010)
            beq(wait)
            delay(rounds = 5)
            ldaFrom(0x0011)
            sta(0x0012) // IRQs taken so far: none, they are masked
            cli()
            spin()
        }
        game.nmi {
            inc(0x0010)
            rti()
        }
        game.irq {
            bit(0x5204) // acknowledge
            inc(0x0011)
            rti()
        }
        val console = game.boot()

        console.runFrames(2)

        console.ram(0x0012) shouldBe 0
        console.ram(0x0011) shouldBe 1
    }

    test("extended attributes give a program a bank and a palette for every tile") {
        val game = Mmc5Game()
        game.solidTile(bank = 0, tile = 0x24, colour = 1)
        game.solidTile(bank = 5, tile = 0x24, colour = 2)
        game.solidTile(bank = 6, tile = 0x24, colour = 3)
        game.reset {
            palettes()
            poke(0x5105, 0xFF) // tile $24 in every cell
            poke(0x5106, 0x24)
            poke(0x5104, 0x02) // extended RAM as plain RAM, to fill it before the picture starts
            poke(0x5C00 + 6 * 32 + 5, 0b10_000101) // palette 2, bank 5
            poke(0x5C00 + 6 * 32 + 7, 0b01_000110) // palette 1, bank 6
            poke(0x5104, 0x01) // and now as extended attributes
            poke(0x2001, 0x0A)
            spin()
        }
        val console = game.boot()

        console.runFrames(3)

        fun cell(column: Int, row: Int) = console.pixel(column * 8 + 3, row * 8 + 3)
        cell(5, 6) shouldBe console.colour(0x22)
        cell(7, 6) shouldBe console.colour(0x13)
        cell(6, 6) shouldBe console.colour(0x01) // a zero byte: bank 0, palette 0
        cell(5, 7) shouldBe console.colour(0x01)
    }

    test("a savestate taken part of the way down a frame carries on exactly as the original does") {
        val game = splitScreenGame()
        val original = game.boot()
        original.runFrames(3)
        original.nes.stepCpuCycles(8_000) // about scanline 50: in the picture, the IRQ still to come
        val irqs = original.ram(0x0011)

        val state = ByteBuffer(64 * 1024, ByteBuffer.BO_LITTLE_ENDIAN)
        original.nes.stateSave(state)
        val copy = game.boot()
        copy.nes.stateLoad(ByteBuffer(state.getBytes(), ByteBuffer.BO_LITTLE_ENDIAN)) shouldBe true

        original.runFrames(3)
        copy.runFrames(3)

        copy.ram(0x0010) shouldBe original.ram(0x0010)
        copy.ram(0x0011) shouldBe original.ram(0x0011)
        copy.ram(0x0011) shouldBe irqs + 3 // the frame that was interrupted did not lose its IRQ
        copy.frame.contentEquals(original.frame) shouldBe true
        copy.pixel(128, 100) shouldBe copy.colour(0x11)
        copy.pixel(128, 101) shouldBe copy.colour(0x21)
    }
})
