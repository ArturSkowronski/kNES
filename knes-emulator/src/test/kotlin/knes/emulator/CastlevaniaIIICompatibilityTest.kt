package knes.emulator

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import knes.emulator.input.InputHandler
import knes.emulator.producers.MapperProducer
import java.io.File
import java.security.MessageDigest

/**
 * Castlevania III: Dracula's Curse (US), from power-on into its first stage, on the MMC5.
 *
 * This is the game the mapper is checked against, and it leans on the MMC5 everywhere:
 * 16 KB program banks switched a dozen times a frame, 1 KB character banks with one set
 * for its 8x16 sprites and another for the background, a nametable layout rewritten in
 * mid-frame, and a scanline IRQ that the opening film chains up to three times a frame
 * and every stage needs to hold its status bar still.
 *
 * The ROM cannot be redistributed and is not in the repository. It is read from where
 * `CV3_ROM` points, or else from where the owner keeps it, and the suite **skips itself**
 * when nothing is there — or when what is there is some other game.
 *
 * What is pinned is the shape of a picture and not its colours: [shape] replaces every
 * colour by the order in which it first appears, so a different palette table gives the
 * same answer. Each region is plain background that the game leaves alone for a second
 * or more, well inside the picture, so neither a frame of drift in the timing nor a
 * change to how the PPU treats the edges of the screen moves the result.
 */
private val CV3_ROM = File(
    System.getenv("CV3_ROM") ?: "/Users/askowronski/Priv/archive/rom/Castlevania 3 - Dracula-s Curse -U- -o1-.nes"
)

/** SHA-1 of the 256 KB of program ROM. A dump with more or less CHR around it is the same game. */
private const val CV3_PRG_SHA1 = "91a93f59a92955af2448a2f519ee254ce49c679d"

/** The program ROM's SHA-1 if [file] is an iNES file, otherwise null. */
private fun prgSha1(file: File): String? {
    if (!file.isFile) return null
    val bytes = file.readBytes()
    if (bytes.size < 16 || bytes[0] != 'N'.code.toByte() || bytes[1] != 'E'.code.toByte() || bytes[2] != 'S'.code.toByte()) return null
    val start = 16 + if ((bytes[6].toInt() and 4) != 0) 512 else 0 // a trainer comes before the program
    val end = start + (bytes[4].toInt() and 0xFF) * 0x4000
    if (end > bytes.size) return null
    return MessageDigest.getInstance("SHA-1").digest(bytes.copyOfRange(start, end)).joinToString("") { "%02x".format(it) }
}

private class Region(val columns: IntRange, val lines: IntRange)

/** Inside the frame of the film strip, clear of the sprocket holes, which are sprites and jitter. */
private val FILM_FRAME = Region(32..223, 16..231)

/** SCORE and the two health bars: the part of the status bar that only changes when something is hit. */
private val STATUS_BAR = Region(8..135, 16..39)

/** The last line above the playfield. The game leaves it empty, so anything on it has leaked across the split. */
private const val LAST_STATUS_LINE = 47

private val PLAYFIELD = Region(8..247, 48..223)

/** Its first two rows of tiles: ruins against the sky at the start of stage 1, with nothing moving in them. */
private val TOP_OF_PLAYFIELD = Region(8..247, 48..63)

/** The picture in [region] with its colours abstracted away: the same drawing gives the same string. */
private fun TestConsole.shape(region: Region): String {
    val seen = HashMap<Int, Int>()
    val digest = MessageDigest.getInstance("SHA-1")
    for (y in region.lines) for (x in region.columns) {
        digest.update(seen.getOrPut(pixel(x, y) and 0xFFFFFF) { seen.size }.toByte())
    }
    return digest.digest().joinToString("") { "%02x".format(it) }.take(16)
}

/**
 * [count] frames, a step at a time. A CPU that has run into an opcode that is not one
 * never ends its frame, and [NES.stepFrame] would wait for it for ever — so a mapper
 * broken badly enough to crash the game has to fail here, not hang the build.
 */
private fun TestConsole.frames(count: Int) = repeat(count) {
    val frame = nes.frameCount
    var steps = 0
    while (nes.frameCount == frame) {
        nes.stepInstruction()
        check(!nes.cpu.crash && ++steps < 100_000) {
            "the game stopped in frame ${frame + 1}, at $%04X".format(nes.programCounter)
        }
    }
}

private fun TestConsole.press(key: Int) {
    held += key
    frames(4)
    held.clear()
    frames(8)
}

private fun castlevania(): TestConsole {
    val console = TestConsole()
    check(console.nes.loadRom(CV3_ROM.absolutePath)) { "could not load $CV3_ROM: ${console.errors}" }
    return console
}

class CastlevaniaIIICompatibilityTest : FunSpec({

    val found = prgSha1(CV3_ROM)
    val available = found == CV3_PRG_SHA1

    test("the cartridge is read as a mapper 5 with all sixteen of its program banks").config(enabled = available) {
        val console = TestConsole()

        console.nes.loadRom(CV3_ROM.absolutePath) shouldBe true
        console.nes.isMapperSupported shouldBe true

        val identity = console.nes.romIdentity!!
        identity.mapperId shouldBe MapperProducer.MMC5
        identity.prgBanks shouldBe 16
        console.errors.shouldBeEmpty()
    }

    test("the opening film stops on the picture of Dracula's castle").config(enabled = available) {
        val console = castlevania()

        // The film has rolled to a stop and the picture stands from frame 521 to 665
        console.frames(590)

        // The frame this pins was compared with a screenshot of the US game taken in
        // another emulator, and agreed to the pixel once the two palettes were matched
        // up. Two things in it look like faults and are not. The bank of cloud has a
        // ragged right edge and no frame around it, because the Japanese game slides it
        // away to the left, a row at a time; and it does not move, because the US game
        // switches that effect off — it still counts the rows along, but tells its own
        // IRQ handler to stop before the one that would scroll them.
        console.shape(FILM_FRAME) shouldBe "2039b063879fb7a6"
        console.nes.cpu.crash shouldBe false
    }

    test("the title screen follows the film").config(enabled = available) {
        val console = castlevania()

        // The logo is up and still from frame 1097 until the film starts to roll again at 1165
        console.frames(1130)

        console.shape(FILM_FRAME) shouldBe "b3eeefd7650f7732"
        console.nes.cpu.crash shouldBe false
    }

    test("stage 1 scrolls under a status bar that the scanline IRQ holds still").config(enabled = available) {
        val console = castlevania()

        console.frames(1150)
        console.press(InputHandler.KEY_START) // the title screen
        console.frames(120)
        console.press(InputHandler.KEY_START) // OPENING, not PASSWORD
        console.frames(240)
        console.press(InputHandler.KEY_START) // the name as it stands
        console.frames(800)                   // the prologue, then the stage fades in

        // The bar is the top of one nametable, drawn with one set of background banks
        // and no scroll. At line 46 the MMC5 interrupts; the handler scrolls the rest of
        // the screen, puts the nametables side by side and brings in the stage's banks.
        // With the IRQ a line out, or the banks wrong, this is not the lettering it is.
        val bar = console.shape(STATUS_BAR)
        bar shouldBe "9a3d94ff4fbcc74c"

        // The stage starts on the very next line after the bar's last. An IRQ that came a
        // line late would leave that line to the bar's banks and scroll.
        console.shape(TOP_OF_PLAYFIELD) shouldBe "c7f23b1818b033b2"

        val playfields = HashSet<String>()
        console.held += InputHandler.KEY_RIGHT
        repeat(120) {
            console.frames(1)

            console.shape(STATUS_BAR) shouldBe bar
            (8..247).map { console.pixel(it, LAST_STATUS_LINE) }.toSet().size shouldBe 1
            playfields += console.shape(PLAYFIELD)
        }

        // Trevor walks, so the stage goes by: a new picture nearly every frame
        playfields.size shouldBeGreaterThan 100
        console.nes.cpu.crash shouldBe false
        console.errors.shouldBeEmpty()
    }

    test("a state saved during the film plays on the same in another machine").config(enabled = available) {
        val original = castlevania()
        original.frames(600)
        val saved = ByteBuffer(1 shl 20, ByteBuffer.BO_LITTLE_ENDIAN)
        original.nes.stateSave(saved)
        saved.resizeToCurrentPos()

        // The other machine is forty frames from power-on. It has to have run: a state
        // carries neither the APU nor the interrupt the CPU is about to take, so a
        // machine that had not started would go on to its power-on reset regardless.
        val other = castlevania()
        other.frames(40)

        // Its MMC5 is then left the way some other game might have had it. These are the
        // registers this game writes once at reset, or never, so it will not put right
        // anything the state fails to carry. The character banks, the nametable layout
        // and the IRQ it sets up afresh every frame, and a state that lost those would
        // go unnoticed here: the mapper's own tests are what holds them.
        val mmc5 = other.nes.memoryMapper!!
        for ((register, value) in listOf(
            0x5100 to 0x00, // one 32 KB program bank
            0x5117 to 0x80, // and not the last, which is where the vectors are
            0x5101 to 0x00, // 8 KB character pages
            0x5104 to 0x01, // a bank and a palette for every tile, out of ExRAM
            0x5200 to 0xC8, // the right of the screen split off
        )) mmc5.write(register, value.toShort())

        other.nes.stateLoad(ByteBuffer(saved.getBytes(), ByteBuffer.BO_LITTLE_ENDIAN)) shouldBe true

        // The film rolls on, the title screen comes up and the attract film starts. There
        // is no sampled sound in this stretch, and there must not be: a sample that is
        // playing steals CPU cycles, and the machine that loaded the state is not playing it.
        repeat(560) {
            original.frames(1)
            other.frames(1)

            withClue("frame ${original.nes.frameCount}") {
                other.frame.contentEquals(original.frame) shouldBe true
                other.nes.cpuMemory.mem.copyOf(0x800).contentEquals(original.nes.cpuMemory.mem.copyOf(0x800)) shouldBe true
            }
        }
        other.nes.cpu.crash shouldBe false
        other.errors.shouldBeEmpty()
    }

    test("the suite reports whether it ran against the real game") {
        // Not an assertion about the emulator — a note in the output, so that a green
        // run cannot be mistaken for coverage that did not happen.
        println(
            "Castlevania III compatibility: " + when {
                available -> "ran against $CV3_ROM"
                found == null -> "skipped, no ROM at $CV3_ROM (set CV3_ROM to point at one)"
                else -> "skipped, $CV3_ROM is not Castlevania III (US): its program ROM hashes to $found"
            }
        )
        true shouldBe true
    }
})
