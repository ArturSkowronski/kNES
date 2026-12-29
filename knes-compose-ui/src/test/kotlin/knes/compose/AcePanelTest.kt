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

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import knes.controllers.ace.Ace
import knes.controllers.ace.AceControls
import knes.controllers.ace.AceControls.Stage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

class AcePanelTest {

    @get:Rule
    val rule = createComposeRule()

    private val runner = object : AceControls {
        override var stage = Stage.NO_GAME
        override var progress = 0f
        override var fastForward = false
        val ran = mutableListOf<Pair<String, String>>()
        var resets = 0
        override fun run(ace: Ace, text: String): Boolean {
            ran += ace.title to text
            stage = Stage.ARMED
            return true
        }
        override fun reset() {
            resets++
            stage = Stage.WAIT
        }
    }
    private var powered = 0
    private var file: File? = null

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                Surface(Modifier.size(288.dp, 640.dp).testTag("panel")) {
                    AcePanel(runner, powerOn = { powered++; runner.stage = Stage.WAIT }, chooseTape = { file }, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }

    private fun at(stage: Stage, progress: Float = 0f) {
        runner.stage = stage
        runner.progress = progress
        rule.mainClock.advanceTimeBy(300)
    }

    private fun shot(name: String) {
        val dir = System.getProperty("knes.screenshots") ?: return
        ImageIO.write(rule.onNodeWithTag("panel").captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    @Test
    fun `the button can only be pressed when it is green`() {
        show()
        for (stage in listOf(Stage.NO_GAME, Stage.WAIT)) {
            at(stage)
            rule.onNodeWithTag("aceButton").assertIsNotEnabled()
        }
        shot("wait")
        at(Stage.READY)
        shot("ready")
        rule.onNodeWithTag("aceStage").assertTextEquals("Now!")
        rule.onNodeWithTag("aceButton").assertIsEnabled().performClick()
        rule.mainClock.advanceTimeBy(300)
        assertEquals(listOf(Ace.ALL.first().title to Ace.DEFAULT_TEXT), runner.ran)
    }

    @Test
    fun `another program is chosen by clicking it, but not while one is on its way`() {
        show()
        at(Stage.READY)
        rule.onNodeWithText("Mario Snake").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("aceButton").performClick()
        at(Stage.PLAYING, 0.4f)
        shot("playing")
        rule.onNodeWithText("Moon Mario").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Mario Snake").assertIsSelected()
        rule.onNodeWithTag("aceButton").assertTextEquals("Stop").performClick()
        rule.mainClock.advanceTimeBy(300)
        assertEquals(1, runner.resets)
        assertEquals("Mario Snake", runner.ran.single().first)
    }

    @Test
    fun `the player's own words go in as the game can write them`() {
        show()
        at(Stage.READY)
        rule.onNodeWithTag("aceText").assertDoesNotExist()
        rule.onNodeWithText("Your words").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("aceText").performTextReplacement("hej, Mario #1")
        rule.mainClock.advanceTimeBy(300)
        shot("words")
        rule.onNodeWithTag("aceButton").performClick()
        assertEquals("Your words" to "HEJ MARIO 1", runner.ran.single())
    }

    @Test
    fun `a tape from a file runs like the others, once there is one`() {
        fun tape(bytes: ByteArray) = Files.createTempFile("tape", ".r08").toFile().apply { deleteOnExit(); writeBytes(bytes) }
        fun choose(chosen: File?) {
            file = chosen
            rule.onNodeWithText("Choose an .r08 tape").performClick()
            rule.mainClock.advanceTimeBy(300)
        }
        show()
        at(Stage.READY)
        rule.onNodeWithText("From a file").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithTag("aceButton").assertIsNotEnabled()
        rule.onNodeWithTag("aceStage").assertTextEquals("Choose a tape first")
        choose(null)
        rule.onNodeWithTag("aceButton").assertIsNotEnabled()
        choose(tape(ByteArray(10)))
        rule.onNodeWithTag("aceTape").assertTextContains("is not a tape", substring = true)
        shot("file-refused")
        rule.onNodeWithTag("aceButton").assertIsNotEnabled()
        // Something typed into each of the receiver's 13 cells, the jump to it, and a word for it.
        val typed = ByteArray(26) { (if (it % 2 == 0) 0x8D else 0x81 + it / 2).toByte() }
        val good = tape(typed + byteArrayOf(0x4C, 0x81.toByte(), 0x60, 0x0E))
        choose(good)
        rule.onNodeWithTag("aceTape").assertTextEquals(good.name)
        shot("file")
        rule.onNodeWithTag("aceButton").assertIsEnabled().performClick()
        assertEquals(good.name, runner.ran.single().first)
    }

    @Test
    fun `after a run the console has to be powered on again`() {
        show()
        for (stage in listOf(Stage.DONE, Stage.FAILED)) {
            at(stage)
            rule.onNodeWithTag("aceButton").assertTextEquals("Power on again").performClick()
        }
        assertEquals(2, powered)
        assertEquals(emptyList<Any>(), runner.ran)
    }

    @Test
    fun `a game in progress can be left for the title screen`() {
        show()
        at(Stage.WAIT)
        shot("restart")
        rule.onNodeWithText("Restart").performClick()
        assertEquals(1, powered)
        at(Stage.READY)
        rule.onNodeWithText("Restart").assertDoesNotExist()
    }

    @Test
    fun `fast forward can be switched on the way`() {
        show()
        at(Stage.PLAYING)
        rule.onNodeWithText("Fast forward to the glitch").performClick()
        rule.mainClock.advanceTimeBy(300)
        assertEquals(true, runner.fastForward)
    }
}
