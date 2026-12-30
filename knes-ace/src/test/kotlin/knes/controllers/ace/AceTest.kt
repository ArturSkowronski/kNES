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
package knes.controllers.ace

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import knes.controllers.MoviePlayer
import knes.controllers.ace.AceControls.Stage
import knes.emulator.NES
import knes.emulator.NesConfig
import knes.emulator.NesHost
import knes.emulator.input.InputHandler
import knes.emulator.utils.HiResTimer
import knes.controllers.MovieFormatException
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private val SMB = File("../roms/smb.nes")

/** A console with nobody at the pads but [held], and at the second one [heldToo]. */
private class Bench(rom: File) {
    @Volatile var held = emptySet<Int>()
    @Volatile var heldToo = emptySet<Int>()

    private val one = object : InputHandler {
        override fun getKeyState(padKey: Int): Short = if (padKey in held) 0x41 else 0x40
    }
    private val two = object : InputHandler {
        override fun getKeyState(padKey: Int): Short = if (padKey in heldToo) 0x41 else 0x40
        override val isConnected get() = heldToo.isNotEmpty()
    }
    val player = MoviePlayer(one, two)
    val nes = NES(object : NesHost {
        override fun sendErrorMsg(message: String) {}
        override fun sendDebugMessage(message: String) {}
        override fun destroy() {}
        override fun getJoy1() = player.one
        override fun getJoy2() = player.two
        override fun getTimer() = HiResTimer()
        override fun imageReady(skipFrame: Boolean, buffer: IntArray) {}
    }, NesConfig.HEADLESS).also { check(it.loadRom(rom.path)) }
    val runner = AceRunner(nes, player, isRunning = { true })

    fun frames(n: Int) = repeat(n) { nes.stepFrame() }

    fun until(what: Stage, limit: Int) {
        var left = limit
        while (runner.stage != what && left-- > 0) nes.stepFrame()
        withClue("after $limit frames") { runner.stage shouldBe what }
    }

    fun launch(ace: Ace, text: String = "") {
        until(Stage.READY, 100)
        runner.run(ace, text) shouldBe true
        until(Stage.DONE, 3_700)
    }

    fun ram(address: Int) = nes.readByte(address)
}

class AceTest : FunSpec({

    fun ace(title: String) = Ace.ALL.first { it.title == title }

    test("every program assembles, starts where the loader jumps and fits") {
        for (ace in Ace.ALL.filterIsInstance<ProgramAce>()) withClue(ace.title) {
            val program = ace.program("HI")
            program.size shouldBe 0x600
            program[1] shouldBe 0x4C.toByte()
        }
        Ace.LOST_WORLDS.forEach { world -> (ace("Lost worlds") as ProgramAce).program { world } }
    }

    test("the tape is the route, the receiver, the loader and the program") {
        val program = ByteArray(0x600) { it.toByte() }
        val movie = AceTape.of(program)
        movie.first(0) shouldBe 0x10 // Start
        movie.first(AceTape.ours.readyAt) shouldBe 0x4C
        movie.second(AceTape.ours.readyAt) shouldBe 0x81
        val from = movie.length - program.size / 2
        List(0x300) { listOf(movie.first(from + it), movie.second(from + it)) }.flatten() shouldBe program.map { it.toInt() and 0xFF }
    }

    test("Start and Select are never typed twice in a row, because the game drops the second") {
        val movie = AceTape.of(ByteArray(0x600))
        val typed = AceTape.glitchAt until movie.length - 0x300
        typed.drop(1).filter {
            (movie.first(it) and movie.first(it - 1) and 0x30) != 0 || (movie.second(it) and movie.second(it - 1) and 0x30) != 0
        } shouldBe emptyList()
    }

    test("a text keeps what the game has letters for") {
        Ace.clean("zażółć! 12?") shouldBe "ZA! 12"
        Ace.clean("x".repeat(99)).length shouldBe Ace.LONGEST_TEXT
    }

    fun file(bytes: ByteArray) = Files.createTempFile("tape", ".r08").toFile().apply { deleteOnExit(); writeBytes(bytes) }

    /** A tape that gets to the glitch in another way, types [receiver] in and tells it [said]. */
    fun tapeOf(receiver: AceTape.Receiver, said: ByteArray) = file(
        ByteArray(100) { 1 } + receiver.typed.flatMap { (one, two) -> listOf(one.toByte(), two.toByte()) } + said
    )

    test("what is typed for a receiver leaves its code in the zero page") {
        for (receiver in AceTape.receivers) withClue("the one at ${receiver.at}") {
            val ram = IntArray(0x100)
            receiver.typed.dropLast(1).forEach { (opcode, cell) ->
                when (opcode) {
                    0x8D -> ram[cell] = 0x06
                    0x8E -> ram[cell] = 0xFF
                    0x8C -> ram[cell] = 0x0E
                    0x0E -> ram[cell] = ram[cell] shl 1 and 0xFF
                    0x4E -> ram[cell] = ram[cell] shr 1
                    0xCE -> ram[cell] = ram[cell] - 1 and 0xFF
                    0xEE -> ram[cell] = ram[cell] + 1 and 0xFF
                    else -> opcode shouldBe 0xCD
                }
            }
            receiver.code.indices.map { ram[receiver.at + it] } shouldBe receiver.code
            receiver.typed.last() shouldBe (0x4C to receiver.at)
            receiver.typed.zipWithNext().filter { (a, b) ->
                (a.first and b.first and 0x30) != 0 || (a.second and b.second and 0x30) != 0
            } shouldBe emptyList()
        }
    }

    test("somebody else's tape is cut where its receiver starts to listen, and put after our route") {
        val said = ByteArray(600) { (it * 7).toByte() }
        for (receiver in AceTape.receivers) withClue("the one at ${receiver.at}") {
            val ace = FileAce.read(tapeOf(receiver, said))
            ace.receiver.at shouldBe receiver.at
            val movie = ace.movie("") { 0 }
            movie.length shouldBe receiver.readyAt + 1 + 300
            List(300) { listOf(movie.first(receiver.readyAt + 1 + it), movie.second(receiver.readyAt + 1 + it)) }
                .flatten() shouldBe said.map { it.toInt() and 0xFF }
        }
    }

    test("a tape with nothing for the receiver is refused") {
        for (bytes in listOf(ByteArray(100), byteArrayOf(0x4C, 0x81.toByte()))) {
            shouldThrow<MovieFormatException> { FileAce.read(file(bytes)) }
        }
    }

    test("the listing of a program assembles into the same program") {
        for (ace in Ace.ALL.filterIsInstance<ProgramAce>().filter { it.title != "Lost worlds" }) withClue(ace.title) {
            val tape = ace.preview("HI!")
            val again = CodeAce.of(ace.listing("hi!")).preview("")
            List(tape.length) { tape.first(it) to tape.second(it) } shouldBe List(again.length) { again.first(it) to again.second(it) }
        }
    }

    test("a program with a mistake says where it is") {
        fun wrong(source: String) = shouldThrow<AssemblyException> { CodeAce.of(source) }.message!!
        wrong(".org \$0201\n lda #1\n jump x") shouldContain "source:3: no such instruction"
        wrong(".include \"route.r08\"") shouldContain "no route.r08"
        wrong(".org \$0201\n lda #1 +") shouldContain "source:2"
        wrong(".org \$0201\n lda #\$zz") shouldContain "source:2: not a number"
        wrong(".org \$0201\n .byte") shouldContain "source:2"
        wrong(".org \$0201\n lda 1 2") shouldContain "source:2: not a number"
        wrong("") shouldContain "\$0201"
    }

    test("another game never gets a green light") {
        val bench = Bench(File("../knes-emulator/src/test/resources/nestest.nes"))
        bench.frames(60)
        bench.runner.stage shouldBe Stage.NO_GAME
        bench.runner.run(Ace.ALL.first()) shouldBe false
    }

    context("in Super Mario Bros.").config(enabled = SMB.exists()) {

        test("every program gets in and does what it says") {
            val checks: Map<String, (Bench) -> Unit> = mapOf(
                "The 57-second ending" to { b ->
                    b.frames(1_500)
                    listOf(b.ram(0x075F), b.ram(0x0770)) shouldBe listOf(7, 2)
                    b.screen().has("YOUR QUEST IS OVER") shouldBe true
                },
                "Mario-GPT" to { b ->
                    fun tap(key: Int) = b.tap(key)
                    b.frames(30)
                    // PEACH on its keyboard: ABCDEFGHIJ over KLMNOPQRST, from A.
                    val right = InputHandler.KEY_RIGHT
                    val left = InputHandler.KEY_LEFT
                    tap(InputHandler.KEY_DOWN); repeat(5) { tap(right) }; tap(InputHandler.KEY_A)
                    tap(InputHandler.KEY_UP); tap(left); tap(InputHandler.KEY_A)
                    repeat(4) { tap(left) }; tap(InputHandler.KEY_A)
                    repeat(2) { tap(right) }; tap(InputHandler.KEY_A)
                    repeat(5) { tap(right) }; tap(InputHandler.KEY_A)
                    tap(InputHandler.KEY_START)
                    b.frames(600)
                    b.screen().has("ANOTHER CASTLE!") shouldBe true
                },
                "Mario learns" to { b ->
                    b.frames(600)
                    b.ram(0x07F4) shouldBe 1
                    // Nobody holds a pad, and still he is well on his way.
                    (b.ram(0x6D) * 256 + b.ram(0x86) > 700) shouldBe true
                    b.frames(1_000)
                    // He died, took a note of it and started again.
                    b.ram(0x07F4) shouldBe 2
                    (0x0140..0x017F).any { b.ram(it) != 0x80 } shouldBe true
                },
                "World -1" to { b ->
                    b.frames(250)
                    listOf(b.ram(0x075F), b.ram(0x0770), b.ram(0x0772)) shouldBe listOf(35, 1, 3)
                    b.ram(0x0704) shouldBe 1 // it is a water level
                },
                "Lost worlds" to { b ->
                    b.frames(250)
                    Ace.LOST_WORLDS.contains(b.ram(0x075F)) shouldBe true
                    b.ram(0x0772) shouldBe 3
                },
                "Swim in the sky" to { b ->
                    b.frames(250)
                    listOf(b.ram(0x075F), b.ram(0x0772), b.ram(0x0704)) shouldBe listOf(0, 3, 1)
                },
                "Moon Mario" to { b ->
                    b.frames(250)
                    val ground = b.ram(0xCE)
                    b.held = setOf(InputHandler.KEY_A)
                    b.frames(50)
                    (ground - b.ram(0xCE) > 100) shouldBe true // a jump is 65 or so
                },
                "Bowser Street" to { b -> b.meets(0x2D) },
                "Hammer time" to { b -> b.meets(0x05) },
                "Straight to the Princess" to { b ->
                    b.frames(900)
                    listOf(b.ram(0x075F), b.ram(0x0770)) shouldBe listOf(7, 2)
                    (b.ram(0x0772) >= 3) shouldBe true // the thanks
                },
                "Your words" to { b ->
                    b.frames(60)
                    // Row 13, in the middle.
                    val at = 0x21A0 + (32 - 9) / 2
                    List(9) { b.nes.ppuMemory.load(at + it).toInt() } shouldBe Tiles.of("KOTLIN 6!").map { it.toInt() }
                },
                "Mario Snake" to { b ->
                    // The first mushroom is straight ahead; the wall comes after it.
                    b.frames(130)
                    b.ram(0x1B) shouldBe 1
                    b.frames(200)
                    b.ram(0x19) shouldBe 1
                    b.held = setOf(InputHandler.KEY_START)
                    b.frames(20)
                    b.held = emptySet()
                    listOf(b.ram(0x19), b.ram(0x1B)) shouldBe listOf(0, 0)
                },
                "Mario Pong" to { b -> b.playsPong() },
                "Mario Minesweeper" to { b -> b.sweepsMines() }
            )
            checks.keys shouldBe Ace.ALL.map { it.title }.toSet()
            val pool = Executors.newFixedThreadPool(4)
            try {
                pool.invokeAll(Ace.ALL.map { ace ->
                    Callable {
                        withClue(ace.title) {
                            val bench = Bench(SMB)
                            bench.launch(ace, "Kotlin 6!")
                            checks.getValue(ace.title)(bench)
                            bench.nes.cpu.crash shouldBe false
                        }
                    }
                }).forEach { it.get(2, TimeUnit.MINUTES) }
            } finally {
                pool.shutdownNow()
            }
        }

        test("tapes for the other receivers get in as well") {
            // LDA #$5A, STA $10, and stay there.
            val program = byteArrayOf(0xA9.toByte(), 0x5A, 0x85.toByte(), 0x10, 0x4C, 0x04, 0x02).copyOf(0x100)
            val pads = mapOf(0x40 to 1, 0x80 to 0) // which pad each of them listens to
            for ((at, pad) in pads) withClue("the one at $at") {
                val said = ByteArray(0x200) { if (it % 2 == pad) program[it / 2] else 0 }
                val bench = Bench(SMB)
                bench.launch(FileAce.read(tapeOf(AceTape.receivers.first { it.at == at }, said)))
                bench.frames(2)
                bench.ram(0x10) shouldBe 0x5A
                bench.nes.programCounter shouldBe 0x0204
            }
        }

        test("the light follows the title screen, and a finished game does not spoil it") {
            val bench = Bench(SMB)
            bench.runner.stage shouldNotBe Stage.READY
            bench.until(Stage.READY, 100)
            bench.until(Stage.WAIT, 700) // the demo
            bench.runner.run(ace("World -1")) shouldBe false
            bench.until(Stage.READY, 2_000)

            // Two players is not where the route starts.
            // Tapped, not held: the game looks at Select once in 17 frames and forgets a held one.
            fun select() {
                val before = bench.ram(0x077A)
                var taps = 0
                while (bench.ram(0x077A) == before && taps++ < 40) {
                    bench.held = setOf(InputHandler.KEY_SELECT)
                    bench.frames(1)
                    bench.held = emptySet()
                    bench.frames(1)
                }
                bench.ram(0x077A) shouldNotBe before
            }
            select()
            bench.runner.stage shouldBe Stage.WAIT
            select()
            bench.until(Stage.READY, 30)

            bench.launch(ace("Swim in the sky"))
            bench.frames(200)
            bench.ram(0x0704) shouldBe 1
        }

        test("a movie that is playing keeps the pads") {
            val bench = Bench(SMB)
            bench.until(Stage.READY, 100)
            bench.player.playWhen(AceTape.of(ByteArray(0x600)), startWhen = { false })
            bench.runner.stage shouldBe Stage.WAIT
            bench.runner.run(ace("World -1")) shouldBe false
            bench.player.stop()
            bench.runner.stage shouldBe Stage.READY
        }

        test("the frame is found wherever in the 21 the button is pressed") {
            val pool = Executors.newFixedThreadPool(4)
            try {
                pool.invokeAll(listOf(0, 1, 7, 8, 9, 13, 20).map { wait ->
                    Callable { Bench(SMB).apply { until(Stage.READY, 100); frames(wait) }.launch(ace("Mario Snake")) }
                }).forEach { it.get(2, TimeUnit.MINUTES) }
            } finally {
                pool.shutdownNow()
            }
        }

        test("a glitch that does not happen is noticed, and the pads come back") {
            val bench = Bench(SMB)
            bench.until(Stage.READY, 100)
            bench.runner.run(ace("World -1")) shouldBe true
            bench.until(Stage.PLAYING, 30)
            bench.frames(1_000)
            bench.nes.cpuMemory.write(0x000E, 0x0B) // Mario dies on the way
            bench.until(Stage.FAILED, 4_000)
            bench.runner.reset()
            listOf(Stage.FAILED, Stage.NO_GAME) shouldNotContain bench.runner.stage
        }
    }
})

/** Walks right until somebody turns up in the first slot. */
private fun Bench.meets(who: Int) {
    frames(200)
    held = setOf(InputHandler.KEY_RIGHT)
    var left = 200
    while (ram(0x0F) == 0 && left-- > 0) frames(1)
    frames(2)
    ram(0x16) shouldBe who
}

private fun Bench.tap(key: Int) {
    held = setOf(key)
    frames(2)
    held = emptySet()
    frames(4)
}

private fun Bench.playsPong() {
    val mario = 0x11
    val luigi = 0x12
    val score = 0x13
    val shell = 0x1B
    val winner = 0x23

    // A Mario who follows the shell loses no point, and it gets faster.
    val pace = ram(0x21)
    repeat(900) {
        val way = ram(shell) - 8 - ram(mario)
        held = if (way > 2) setOf(InputHandler.KEY_DOWN) else if (way < -2) setOf(InputHandler.KEY_UP) else emptySet()
        frames(1)
    }
    held = emptySet()
    ram(score + 1) shouldBe 0
    (ram(0x21) > pace) shouldBe true

    // The second pad takes Luigi over, and then he stays where he is put.
    heldToo = setOf(InputHandler.KEY_DOWN)
    frames(60)
    heldToo = emptySet()
    frames(100)
    ram(luigi) shouldBe 176

    // Somebody misses in the end, and somebody has to win.
    var left = 6_000
    while (ram(winner) == 0 && left-- > 0) frames(1)
    frames(2)
    val marioWon = ram(score) == 7
    ram(if (marioWon) score else score + 1) shouldBe 7
    screen().has(if (marioWon) "MARIO WINS!" else "LUIGI WINS!") shouldBe true
    tap(InputHandler.KEY_START)
    listOf(ram(winner), ram(score), ram(score + 1)) shouldBe listOf(0, 0, 0)
}

private fun Bench.sweepsMines() {
    val board = 0x30
    val inside = (0 until 192).filter { it / 16 in 1..10 && it % 16 in 1..14 }
    fun isMine(square: Int) = ram(board + square) and 0x90 == 0x10
    fun go(to: Int) {
        var left = 30
        while (ram(0x13) != to && left-- > 0) {
            val at = ram(0x13)
            tap(
                when {
                    at / 16 < to / 16 -> InputHandler.KEY_DOWN
                    at / 16 > to / 16 -> InputHandler.KEY_UP
                    at % 16 < to % 16 -> InputHandler.KEY_RIGHT
                    else -> InputHandler.KEY_LEFT
                }
            )
        }
        ram(0x13) shouldBe to
    }
    fun open(square: Int) {
        go(square)
        tap(InputHandler.KEY_A)
        frames(40)
    }

    open(0x57)
    // No mine there or next to it, twenty elsewhere, and every square knows how many it touches.
    ram(board + 0x57) shouldBe 0x20
    inside.count(::isMine) shouldBe 20
    for (square in inside) withClue("square $square") {
        ram(board + square) and 0x0F shouldBe listOf(-17, -16, -15, -1, 1, 15, 16, 17).count { isMine(square + it) }
    }

    // A marked one does not go off.
    val (first, second) = inside.filter(::isMine)
    go(first)
    tap(InputHandler.KEY_B)
    ram(0x19) shouldBe 19
    tap(InputHandler.KEY_A)
    ram(0x1E) shouldBe 0
    open(second)
    screen().has("BOOM!") shouldBe true

    tap(InputHandler.KEY_START)
    frames(10)
    open(0x57)
    while (true) open(inside.firstOrNull { ram(board + it) and 0xF0 == 0 } ?: break)
    screen().has("CLEAR!") shouldBe true
    inside.filter(::isMine).all { ram(board + it) and 0x40 != 0 } shouldBe true
}

/** Both of the console's screens, as tiles. */
private fun Bench.screen() = List(0x800) { nes.ppuMemory.load(0x2000 + it).toInt() }

private fun List<Int>.has(text: String) = Collections.indexOfSubList(this, Tiles.of(text).map { it.toInt() }) >= 0
