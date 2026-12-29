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
package knes.compose

import androidx.compose.foundation.layout.size
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import knes.controllers.ControllerPorts
import knes.controllers.ControllerSettings
import knes.controllers.Gamepad
import knes.controllers.GamepadChoice
import knes.controllers.PadButton
import knes.controllers.Player
import knes.emulator.NES
import knes.emulator.input.InputHandler
import knes.emulator.ui.GUIAdapter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.awt.event.KeyEvent
import java.io.File
import javax.imageio.ImageIO

@OptIn(ExperimentalTestApi::class)
class ControllersPanelTest {

    @get:Rule
    val rule = createComposeRule()

    private val saved = mutableListOf<ControllerSettings>()
    private var heldOnPad = emptySet<Int>()
    private val ports = ControllerPorts(
        { listOf(Gamepad("Xbox Wireless Controller") { it in heldOnPad }) },
        onChange = { saved += it }
    )

    private fun show() {
        rule.setContent {
            MaterialTheme {
                Surface(Modifier.size(720.dp, 640.dp).testTag("panel")) { ControllersPanel(ports) }
            }
        }
        rule.waitForIdle()
    }

    private fun tick() = rule.mainClock.advanceTimeBy(100)

    private fun shot(name: String) {
        val dir = System.getProperty("knes.screenshots") ?: return
        ImageIO.write(rule.onNodeWithTag("panel").captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    @Test
    fun `the second pad is plugged in with the switch and only then can be set up`() {
        show()
        rule.onNodeWithTag("plug2").assertIsOff()
        rule.onNodeWithTag("key2-A").assertIsNotEnabled()
        rule.onNodeWithTag("gamepad2").assertIsNotEnabled()
        rule.onNodeWithTag("key1-A").assertIsEnabled()
        shot("unplugged")

        rule.onNodeWithTag("plug2").performClick()
        rule.onNodeWithTag("plug2").assertIsOn()
        rule.onNodeWithTag("key2-A").assertIsEnabled()
        assertEquals(true, ports.two.isConnected)
        assertEquals(listOf(true), saved.map { it.secondPadConnected })

        rule.onNodeWithTag("plug2").performClick()
        assertEquals(false, ports.two.isConnected)
    }

    @Test
    fun `a key typed in the panel reaches the second port of the console`() {
        val nes = NES(GUIAdapter(ComposeInputHandler(ports), ComposeScreenView(1), ports.two))
        nes.loadRom(File("../knes-emulator/src/test/resources/nestest.nes").absolutePath)
        fun read(port: Int): List<Int> {
            nes.memoryMapper!!.write(0x4016, 1)
            nes.memoryMapper!!.write(0x4016, 0)
            return List(8) { nes.memoryMapper!!.load(port).toInt() and 1 }
        }
        show()
        rule.onNodeWithTag("plug2").performClick()
        rule.onNodeWithTag("panel").onChildren().onFirst().performKeyInput { keyDown(Key.G); keyDown(Key.DirectionUp) }
        tick()
        rule.onNodeWithTag("lamp2-A-on").assertExists()
        rule.onNodeWithTag("lamp1-UP-on").assertExists()
        assertEquals(listOf(1, 0, 0, 0, 0, 0, 0, 0), read(0x4017))
        assertEquals(listOf(0, 0, 0, 0, 1, 0, 0, 0), read(0x4016))
        shot("pressed")

        rule.onNodeWithTag("panel").onChildren().onFirst().performKeyInput { keyUp(Key.G); keyUp(Key.DirectionUp) }
        tick()
        rule.onNodeWithTag("lamp2-A").assertExists()
        assertEquals(List(8) { 0 }, read(0x4017))
    }

    @Test
    fun `clicking a key and pressing another one changes it, Space and Enter included`() {
        show()
        rule.onNodeWithTag("plug2").performClick()
        for ((key, code, name) in listOf(
            Triple(Key.Q, KeyEvent.VK_Q, "Q"),
            Triple(Key.Spacebar, KeyEvent.VK_SPACE, "Space"),
            Triple(Key.Enter, KeyEvent.VK_ENTER, "Enter"),
        )) {
            rule.onNodeWithTag("key2-B").performClick()
            rule.onNodeWithTag("key2-B").assertTextEquals("Press a key…")
            rule.onNodeWithTag("hint").assertTextContains("Esc", substring = true)
            shot("binding")
            rule.onNodeWithTag("panel").onChildren().onFirst().performKeyInput { pressKey(key) }
            rule.onNodeWithTag("key2-B").assertTextEquals(name)
            assertEquals(code, ports.settings.two.keys[PadButton.B])
        }
        // Space and Enter were player one's Select and Start.
        rule.onNodeWithTag("key1-START").assertTextEquals("Not set")
        assertEquals(null, ports.settings.one.keys[PadButton.START])

        rule.onNodeWithTag("defaults").performClick()
        rule.onNodeWithTag("key1-START").assertTextEquals("Enter")
        assertEquals(ControllerSettings(secondPadConnected = true), ports.settings)
    }

    @Test
    fun `a key just chosen lights its button`() {
        show()
        rule.onNodeWithTag("plug2").performClick()
        rule.onNodeWithTag("key2-A").performClick()
        rule.onNodeWithTag("panel").onChildren().onFirst().performKeyInput { pressKey(Key.Q); keyDown(Key.Q) }
        tick()
        rule.onNodeWithTag("lamp2-A-on").assertExists()
    }

    @Test
    fun `Escape leaves the key as it was`() {
        show()
        rule.onNodeWithTag("key1-A").performClick()
        rule.onNodeWithTag("panel").onChildren().onFirst().performKeyInput { pressKey(Key.Escape) }
        rule.onNodeWithTag("key1-A").assertTextEquals("Z")
        assertEquals(emptyList<ControllerSettings>(), saved)
    }

    @Test
    fun `the only gamepad can be given to player two, and its buttons light up`() {
        show()
        rule.onNodeWithTag("plug2").performClick()
        rule.onNodeWithTag("gamepad1").assertTextEquals("Automatic (Xbox Wireless Controller)")
        rule.onNodeWithTag("gamepad2").assertTextEquals("Automatic (none free)")

        rule.onNodeWithTag("gamepad2").performClick()
        rule.onNodeWithTag("choice2-Xbox Wireless Controller").performClick()
        rule.onNodeWithTag("gamepad2").assertTextEquals("Xbox Wireless Controller")
        rule.onNodeWithTag("gamepad1").assertTextEquals("Automatic (none free)")
        assertEquals(GamepadChoice.Device("Xbox Wireless Controller"), ports.settings.two.gamepad)
        assertEquals("Xbox Wireless Controller", ports.gamepadOf(Player.TWO)?.id)

        heldOnPad = setOf(InputHandler.KEY_START)
        tick()
        rule.onNodeWithTag("lamp2-START-on").assertExists()
        rule.onNodeWithTag("lamp1-START").assertExists()
        shot("gamepad")
    }
}
