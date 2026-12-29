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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import knes.emulator.input.InputHandler
import java.awt.event.KeyEvent
import java.nio.file.Files

private const val DOWN: Short = 0x41
private const val UP: Short = 0x40

private fun pad(id: String, vararg held: Int, parts: Set<String> = setOf(id)) =
    Gamepad(id, parts) { it in held }

private fun plugged(one: GamepadChoice = GamepadChoice.Automatic, two: GamepadChoice = GamepadChoice.Automatic) =
    ControllerSettings(secondPadConnected = true)
        .withGamepad(Player.ONE, one).withGamepad(Player.TWO, two)

class ControllerPortsTest : FunSpec({

    test("out of the box there is one pad, on the keys it always had") {
        val ports = ControllerPorts()
        ports.one.isConnected shouldBe true
        ports.two.isConnected shouldBe false

        val keys = mapOf(
            KeyEvent.VK_Z to InputHandler.KEY_A, KeyEvent.VK_X to InputHandler.KEY_B,
            KeyEvent.VK_ENTER to InputHandler.KEY_START, KeyEvent.VK_SPACE to InputHandler.KEY_SELECT,
            KeyEvent.VK_UP to InputHandler.KEY_UP, KeyEvent.VK_DOWN to InputHandler.KEY_DOWN,
            KeyEvent.VK_LEFT to InputHandler.KEY_LEFT, KeyEvent.VK_RIGHT to InputHandler.KEY_RIGHT,
        )
        for ((key, button) in keys) {
            ports.key(key, true) shouldBe true
            (0 until InputHandler.NUM_KEYS).filter { ports.one.getKeyState(it) == DOWN } shouldContainExactly listOf(button)
            ports.key(key, false)
            ports.one.getKeyState(button) shouldBe UP
        }
    }

    test("the default keys of the two pads do not overlap") {
        val one = ControllerSettings.DEFAULT_KEYS_ONE.values
        val two = ControllerSettings.DEFAULT_KEYS_TWO.values
        (one intersect two.toSet()).shouldBeEmpty()
        (one + two).toSet().size shouldBe 16
    }

    test("the second pad's keys do nothing until it is plugged in, and each pad has its own") {
        val ports = ControllerPorts()
        ports.key(KeyEvent.VK_G, true) shouldBe false
        ports.two.getKeyState(InputHandler.KEY_A) shouldBe UP

        ports.update(plugged())
        ports.two.isConnected shouldBe true
        ports.key(KeyEvent.VK_G, true) shouldBe true
        ports.two.getKeyState(InputHandler.KEY_A) shouldBe DOWN
        ports.one.getKeyState(InputHandler.KEY_A) shouldBe UP

        ports.update(ControllerSettings())
        ports.two.getKeyState(InputHandler.KEY_A) shouldBe UP
    }

    test("a key given to one button is taken from the button that had it") {
        val settings = plugged().withKey(Player.TWO, PadButton.A, KeyEvent.VK_Z)
        settings.two.keys[PadButton.A] shouldBe KeyEvent.VK_Z
        settings.one.keys[PadButton.A] shouldBe null

        val same = plugged().withKey(Player.ONE, PadButton.B, KeyEvent.VK_Z)
        same.one.keys[PadButton.A] shouldBe null
        same.one.keys[PadButton.B] shouldBe KeyEvent.VK_Z
    }

    test("a button rebound while its key is down does not stay pressed") {
        val ports = ControllerPorts()
        ports.key(KeyEvent.VK_Z, true)
        ports.update(ports.settings.withKey(Player.ONE, PadButton.A, KeyEvent.VK_Q))
        ports.one.getKeyState(InputHandler.KEY_A) shouldBe UP

        // The release of a key that no longer has a button still counts.
        ports.key(KeyEvent.VK_Z, false)
        ports.update(ports.settings.withKey(Player.ONE, PadButton.A, KeyEvent.VK_Z))
        ports.one.getKeyState(InputHandler.KEY_A) shouldBe UP
    }

    test("losing focus lets go of every key") {
        val ports = ControllerPorts()
        ports.key(KeyEvent.VK_RIGHT, true)
        ports.releaseKeys()
        ports.one.getKeyState(InputHandler.KEY_RIGHT) shouldBe UP
    }

    test("automatic: the first gamepad is player one's, the next is player two's") {
        val a = pad("a", InputHandler.KEY_A)
        val b = pad("b", InputHandler.KEY_B)
        val ports = ControllerPorts({ listOf(a, b) }, plugged())
        ports.gamepadOf(Player.ONE) shouldBe a
        ports.gamepadOf(Player.TWO) shouldBe b
        ports.one.getKeyState(InputHandler.KEY_A) shouldBe DOWN
        ports.two.getKeyState(InputHandler.KEY_A) shouldBe UP
        ports.two.getKeyState(InputHandler.KEY_B) shouldBe DOWN

        ControllerPorts({ listOf(a) }, plugged()).gamepadOf(Player.TWO) shouldBe null
    }

    test("one gamepad and two people: player one takes the keyboard") {
        val a = pad("a")
        val ports = ControllerPorts({ listOf(a) }, plugged(one = GamepadChoice.None))
        ports.gamepadOf(Player.ONE) shouldBe null
        ports.gamepadOf(Player.TWO) shouldBe a
    }

    test("a gamepad player two picked is not player one's, unless player two is unplugged") {
        val a = pad("a")
        val b = pad("b")
        val ports = ControllerPorts({ listOf(a, b) }, plugged(two = GamepadChoice.Device("a")))
        ports.gamepadOf(Player.ONE) shouldBe b
        ports.gamepadOf(Player.TWO) shouldBe a

        ports.update(ports.settings.copy(secondPadConnected = false))
        ports.gamepadOf(Player.ONE) shouldBe a
    }

    test("a pair of Joy-Cons is one gamepad, or two when the players split it") {
        val left = pad("L")
        val right = pad("R")
        val pair = pad("L+R", parts = setOf("L", "R"))
        val ports = ControllerPorts({ listOf(pair, left, right) }, plugged())
        ports.gamepadOf(Player.ONE) shouldBe pair
        ports.gamepadOf(Player.TWO) shouldBe null

        ports.chooseGamepad(Player.ONE, GamepadChoice.Device("L"))
        ports.gamepadOf(Player.TWO) shouldBe right
    }

    test("a gamepad goes to whoever picked it last") {
        val pair = pad("L+R", parts = setOf("L", "R"))
        val ports = ControllerPorts({ listOf(pair, pad("L"), pad("R")) }, plugged(one = GamepadChoice.Device("L+R")))
        ports.chooseGamepad(Player.TWO, GamepadChoice.Device("L"))
        ports.settings.one.gamepad shouldBe GamepadChoice.Automatic
        ports.gamepadOf(Player.ONE)?.id shouldBe "R"
        ports.gamepadOf(Player.TWO)?.id shouldBe "L"
    }

    test("a chosen gamepad that is not attached is not replaced by another, and comes back") {
        var attached = listOf(pad("other"))
        val ports = ControllerPorts({ attached }, plugged(two = GamepadChoice.Device("mine")))
        ports.gamepadOf(Player.TWO) shouldBe null
        attached = attached + pad("mine")
        ports.gamepadOf(Player.TWO)?.id shouldBe "mine"
    }

    test("a gamepad that fails to answer reads as not pressed") {
        val broken = Gamepad("a") { throw IllegalStateException("gone") }
        ControllerPorts({ listOf(broken) }).one.getKeyState(InputHandler.KEY_A) shouldBe UP
    }

    test("two gamepads of one model get different names") {
        uniqueNames(listOf("Xbox", "Pro", "Xbox")) shouldContainExactly listOf("Xbox", "Pro", "Xbox #2")
    }

    test("settings survive the file, an unset key and an odd gamepad name included") {
        val dir = Files.createTempDirectory("knes-controllers")
        val file = ControllerSettingsFile(dir.resolve("new/controllers.properties"))
        file.load() shouldBe ControllerSettings()

        val settings = plugged(one = GamepadChoice.None, two = GamepadChoice.Device("Pad = \"ż\" #2"))
            .withKey(Player.TWO, PadButton.START, KeyEvent.VK_Z)
        settings.one.keys[PadButton.A] shouldBe null
        file.save(settings) shouldBe true
        file.load() shouldBe settings
        Files.list(file.path.parent).use { it.count() } shouldBe 1L
        dir.toFile().deleteRecursively()
    }

    test("a damaged file costs only what is damaged") {
        val dir = Files.createTempDirectory("knes-controllers")
        val path = dir.resolve("controllers.properties")
        Files.writeString(path, "player2.connected=true\nplayer1.a=banana\nplayer1.b=81\nplayer2.gamepad=what\n")
        ControllerSettingsFile(path).load() shouldBe
            ControllerSettings(secondPadConnected = true).withKey(Player.ONE, PadButton.B, KeyEvent.VK_Q)

        Files.writeString(path, "player1.a=\\uZZZZ")
        ControllerSettingsFile(path).load() shouldBe ControllerSettings()
        // The parent of this one is a file, so there is nowhere to write.
        ControllerSettingsFile(path.resolve("controllers.properties")).save(ControllerSettings()) shouldBe false
        dir.toFile().deleteRecursively()
    }
})
