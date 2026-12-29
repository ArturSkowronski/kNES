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
package knes.controllers

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import knes.emulator.input.InputHandler
import java.io.File
import java.security.MessageDigest
import java.util.Base64

private val ORDER = listOf(
    InputHandler.KEY_A, InputHandler.KEY_B, InputHandler.KEY_SELECT, InputHandler.KEY_START,
    InputHandler.KEY_UP, InputHandler.KEY_DOWN, InputHandler.KEY_LEFT, InputHandler.KEY_RIGHT
)

/** The byte a game puts together from eight reads. */
private fun InputHandler.byte(): Int = ORDER.fold(0) { byte, key -> byte * 2 + (getKeyState(key).toInt() and 1) }

private class Own(private val key: Int, override val isConnected: Boolean) : InputHandler {
    override fun getKeyState(padKey: Int): Short = if (padKey == key) 0x41 else 0x40
}

private fun fm2(vararg frames: String, header: String = "version 3\nport0 1\nport1 1\nport2 0"): InputMovie =
    InputMovie.fm2(header.lines() + frames)

private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

class InputMovieTest : FunSpec({

    fun player(secondPluggedIn: Boolean = false) =
        MoviePlayer(Own(InputHandler.KEY_A, true), Own(InputHandler.KEY_B, secondPluggedIn))

    test("an fm2 line holds both pads, Right first and A last") {
        val movie = fm2("|1|........|........||", "|0|R......A|.L.U.S..||", "|0|RLDUTSBA|        ||")
        movie.length shouldBe 3
        List(3) { movie.first(it) to movie.second(it) } shouldBe listOf(0 to 0, 0x81 to 0x2A, 0xFF to 0)
        movie.clock shouldBe InputMovie.Clock.FRAME
    }

    test("a movie kNES cannot replay is refused, and the reason is given") {
        val ok = "version 3\nport0 1\nport1 1"
        val frame = "|0|........|........||"
        fun reason(header: String, vararg frames: String) =
            shouldThrow<MovieFormatException> { fm2(*frames, header = header) }.message!!
        reason("version 2", frame) shouldContain "version 3"
        reason("$ok\nbinary 1", frame) shouldContain "Binary"
        reason("$ok\nsavestate base64:AA", frame) shouldContain "savestate"
        reason("$ok\npalFlag 1", frame) shouldContain "PAL"
        reason("$ok\nfourscore 1", frame) shouldContain "four"
        reason("version 3\nport0 1\nport1 2", frame) shouldContain "gamepads"
        reason(ok) shouldContain "no frames"
        reason(ok, frame, "|1|........|........||") shouldContain "Reset at frame 1"
        reason(ok, "|0|...|........||") shouldContain "damaged"
        shouldThrow<MovieFormatException> { InputMovie.r08(bytes(1, 2, 3)) }.message!! shouldContain "3 bytes"
        shouldThrow<MovieFormatException> { InputMovie.r08(bytes()) }
        shouldThrow<MovieFormatException> { InputMovie.read(File("movie.txt")) }
    }

    test("an r08 movie moves on at every strobe, whichever port is read") {
        val player = player()
        player.play(InputMovie.r08(bytes(0x81, 0x01, 0x42, 0x02, 0x24, 0x03))) { 0 }
        player.one.byte() shouldBe 0 // the game has not strobed yet
        player.one.strobed(); player.two.strobed()
        player.one.byte() shouldBe 0x81
        player.two.byte() shouldBe 0x01
        player.one.strobed(); player.two.strobed()
        player.one.byte() shouldBe 0x42 // port two is not read this time
        player.one.strobed(); player.two.strobed()
        player.two.byte() shouldBe 0x03
        player.position shouldBe 3
    }

    test("an fm2 movie follows the frames, and one without a read is lost") {
        val player = player()
        var frame = 500L // the counter does not start again with the console
        player.play(fm2("|0|........|||", "|0|.......A|||", "|0|......B.|||", "|0|.....S..|||")) { frame }
        player.one.strobed()
        player.one.byte() shouldBe 0x80
        player.one.strobed()
        player.one.byte() shouldBe 0x80
        frame += 2
        player.one.strobed()
        player.one.byte() shouldBe 0x20
    }

    test("the movie decides whether the second pad is there, and only while it plays") {
        val player = player(secondPluggedIn = false)
        player.two.isConnected shouldBe false
        player.play(InputMovie.r08(bytes(0, 0))) { 0 }
        player.two.isConnected shouldBe true
        player.stop()
        player.two.isConnected shouldBe false

        val plugged = player(secondPluggedIn = true)
        plugged.play(fm2("|0|........|||", header = "version 3\nport0 1\nport1 0")) { 0 }
        plugged.two.isConnected shouldBe false
    }

    test("the players' pads do nothing during a movie and come back at its end") {
        val player = player(secondPluggedIn = true)
        player.one.byte() shouldBe 0x80
        player.play(InputMovie.r08(bytes(0x01, 0x02))) { 0 }
        player.one.strobed()
        player.one.byte() shouldBe 0x01
        player.two.byte() shouldBe 0x02
        player.isPlaying shouldBe true
        player.one.strobed()
        player.isPlaying shouldBe false
        player.position shouldBe null
        player.one.byte() shouldBe 0x80
        player.two.byte() shouldBe 0x40
    }

    test("the checksum covers program and character data only") {
        fun rom(flags: Int, trainer: Int, fill: Byte): ByteArray {
            val header = bytes('N'.code, 'E'.code, 'S'.code, 0x1A, 1, 1, flags) + ByteArray(9) { fill }
            return header + ByteArray(trainer) { fill } + ByteArray(0x6000) { (it % 251).toByte() } + ByteArray(7) { fill }
        }
        val expected = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("MD5").digest(ByteArray(0x6000) { (it % 251).toByte() })
        )
        InputMovie.checksumOf(rom(flags = 0, trainer = 0, fill = 1)) shouldBe expected
        InputMovie.checksumOf(rom(flags = 4, trainer = 512, fill = 2)) shouldBe expected
        InputMovie.checksumOf(ByteArray(100)) shouldBe null
        fm2("|0|........|||", header = "version 3\nport0 1\nromChecksum base64:$expected").romChecksum shouldBe expected
    }
})
