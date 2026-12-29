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

import androidx.compose.material.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import knes.controllers.ControllerPorts
import knes.controllers.InputMovie
import knes.controllers.MovieFormatException
import knes.controllers.MoviePlayer
import knes.emulator.NES
import knes.emulator.ui.GUIAdapter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalTestApi::class)
class MovieBarTest {

    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val ports = ControllerPorts()
    private val player = MoviePlayer(ComposeInputHandler(ports), ports.two)
    private val screen = ComposeScreenView(1)
    private val ui = ComposeUI(NES(GUIAdapter(player.one, screen, player.two)), screen, player)
    private val nestest = File("../knes-emulator/src/test/resources/nestest.nes").absolutePath

    private fun movie(name: String, bytes: ByteArray) = folder.newFile(name).apply { writeBytes(bytes) }

    private fun show(file: File, play: (File) -> Pair<InputMovie, Boolean?>) {
        rule.setContent { MaterialTheme { MovieBar(player, choose = { file }, play = play) } }
    }

    @After
    fun stop() = ui.stopEmulator()

    @Test
    fun `the bar counts the movie and gives the pads back at its end`() {
        rule.mainClock.autoAdvance = false
        show(movie("two.r08", ByteArray(4))) { file -> InputMovie.read(file).also { m -> player.play(m) { 0 } } to null }
        rule.onNodeWithText("Play Movie").performClick()
        player.one.strobed()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Stop Movie").assertExists()
        rule.onNodeWithText("two.r08: read 1 of 2").assertExists()
        player.one.strobed()
        player.one.strobed()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Play Movie").assertExists()
        rule.onNodeWithText("two.r08 is over, the pads are yours again").assertExists()
    }

    @Test
    fun `a movie can be stopped, and one for another dump says so`() {
        rule.mainClock.autoAdvance = false
        show(movie("a.r08", ByteArray(4))) { file -> InputMovie.read(file).also { m -> player.play(m) { 0 } } to false }
        rule.onNodeWithText("Play Movie").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("different dump", substring = true).assertExists()
        rule.onNodeWithText("Stop Movie").performClick()
        rule.mainClock.advanceTimeBy(300)
        assertEquals(false, player.isPlaying)
        rule.onNodeWithText("Stopped, the pads are yours again").assertExists()
    }

    @Test
    fun `a movie that cannot be played shows why`() {
        show(movie("odd.r08", ByteArray(3)), ui::playMovie)
        rule.onNodeWithText("Play Movie").performClick()
        rule.onNodeWithText("Load a ROM first, then the movie").assertExists()
        ui.loadRom(nestest)
        rule.onNodeWithText("Play Movie").performClick()
        rule.onNodeWithText("3 bytes long", substring = true).assertExists()
        rule.onNodeWithText("Play Movie").assertExists()
    }

    @Test
    fun `playing starts the console, and loading a game ends the movie`() {
        ui.loadRom(nestest)
        ui.playMovie(movie("long.r08", ByteArray(1_000_000)))
        assertTrue(ui.nes.isRunning)
        assertTrue(player.isPlaying)
        ui.loadRom(nestest)
        assertEquals(false, player.isPlaying)
    }

    @Test
    fun `a refused movie leaves the running game alone`() {
        ui.loadRom(nestest)
        ui.startEmulator()
        assertThrows(MovieFormatException::class.java) { ui.playMovie(movie("bad.fm2", "version 2".toByteArray())) }
        assertTrue(ui.nes.isRunning)
    }
}
