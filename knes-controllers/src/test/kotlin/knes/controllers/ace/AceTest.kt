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

/** A console with nobody at the first pad but [held], and no second pad. */
private class Bench(rom: File) {
    @Volatile var held = emptySet<Int>()

    private val one = object : InputHandler {
        override fun getKeyState(padKey: Int): Short = if (padKey in held) 0x41 else 0x40
    }
    private val none = object : InputHandler {
        override fun getKeyState(padKey: Int): Short = 0x40
        override val isConnected get() = false
    }
    val player = MoviePlayer(one, none)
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
        movie.first(AceTape.receiverReadyAt) shouldBe 0x4C
        movie.second(AceTape.receiverReadyAt) shouldBe 0x81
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

    test("somebody else's tape is cut where the receiver starts to listen, and put after our route") {
        val ours = AceTape.of((ace("Mario Snake") as ProgramAce).program())
        val from = AceTape.receiverReadyAt
        // Another way to the glitch: 50 entries of something else.
        val other = ByteArray(100) { 1 } + ByteArray(2 * (ours.length - from)) {
            (if (it % 2 == 0) ours.first(from + it / 2) else ours.second(from + it / 2)).toByte()
        }
        val movie = FileAce.read(file(other)).movie("")
        movie.length shouldBe ours.length
        (0 until movie.length).all { movie.first(it) == ours.first(it) && movie.second(it) == ours.second(it) } shouldBe true
    }

    test("a tape with nothing for the receiver is refused") {
        for (bytes in listOf(ByteArray(100), byteArrayOf(0x4C, 0x81.toByte()))) {
            shouldThrow<MovieFormatException> { FileAce.read(file(bytes)) }
        }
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
                    fun tap(key: Int) {
                        b.held = setOf(key)
                        b.frames(2)
                        b.held = emptySet()
                        b.frames(4)
                    }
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
                }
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

/** Both of the console's screens, as tiles. */
private fun Bench.screen() = List(0x800) { nes.ppuMemory.load(0x2000 + it).toInt() }

private fun List<Int>.has(text: String) = Collections.indexOfSubList(this, Tiles.of(text).map { it.toInt() }) >= 0
