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
package knes.web

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import knes.emulator.input.InputHandler
import java.io.File
import java.security.MessageDigest

/**
 * The exports, run on the JVM. `src/test/js/knes.test.mjs` runs the compiled JavaScript
 * against the same expectations, [FINGERPRINT] included, so the two cannot drift apart.
 */
class WebEmulatorTest : FunSpec({

    val demo = File("src/main/webapp/roms/demo.nes").readBytes()

    fun run(frames: Int): FloatArray {
        val sound = ArrayList<Float>()
        repeat(frames) {
            runFrame() shouldBe true
            sound += takeAudio().toList()
        }
        return sound.toFloatArray()
    }

    afterEach { setButtons(0, 0) }

    test("the demo plays the same picture and sound as in JavaScript") {
        loadRom(demo) shouldBe true
        mapper() shouldBe 0
        isMapperSupported() shouldBe true

        val digest = MessageDigest.getInstance("SHA-256")
        fun play(frames: Int, buttons: Int) {
            setButtons(0, buttons)
            repeat(frames) {
                runFrame() shouldBe true
                framePixels().forEach { p -> repeat(4) { digest.update((p shr 8 * it).toByte()) } }
                takeAudio().forEach { s -> (s * 32768).toInt().let { digest.update(it.toByte()); digest.update((it shr 8).toByte()) } }
            }
        }
        play(30, 0)
        play(28, (1 shl InputHandler.KEY_RIGHT) or (1 shl InputHandler.KEY_UP))
        play(30, 1 shl InputHandler.KEY_A)
        digest.digest().joinToString("") { "%02x".format(it) } shouldBe FINGERPRINT
    }

    test("the pad moves the player") {
        loadRom(demo) shouldBe true
        run(30)
        val still = framePixels().copyOf()
        setButtons(0, 1 shl InputHandler.KEY_LEFT)
        run(10)
        framePixels().contentEquals(still) shouldNotBe true
    }

    test("a frame makes a sixtieth of a second of sound, and catching the coin is heard") {
        loadRom(demo) shouldBe true
        run(30)
        (run(60).size / 2 / 60) shouldBe 733 // 44100 Hz at the console's 60.0988 frames a second
        setButtons(0, (1 shl InputHandler.KEY_RIGHT) or (1 shl InputHandler.KEY_UP))
        run(40).max() shouldBeGreaterThan 0.02f
    }

    test("something that is not a cartridge is refused") {
        loadRom(ByteArray(0)) shouldBe false
        loadRom("<html>Not found</html>".toByteArray()) shouldBe false
    }

    test("a crashed game ends the frame instead of hanging the page") {
        val broken = demo.copyOf()
        broken[16] = 0x02 // the first instruction becomes one that halts a 6502
        loadRom(broken) shouldBe true
        var frames = 0
        while (frames < 10 && runFrame()) frames++
        frames shouldNotBe 10
    }
}) {
    companion object {
        /** SHA-256 of what the first test sees and hears. */
        const val FINGERPRINT = "59519a20b137803336db07b79a07f3ab67d0b0b3e89ccd5ab69f015d6f40da62"
    }
}
