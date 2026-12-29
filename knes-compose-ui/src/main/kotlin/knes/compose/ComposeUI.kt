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

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import knes.controllers.InputMovie
import knes.controllers.MovieFormatException
import knes.controllers.MoviePlayer
import knes.controllers.ace.AceRunner
import knes.emulator.NES
import java.io.File
import java.io.IOException

class ComposeUI(val nes: NES, val screenView: ComposeScreenView, private val movies: MoviePlayer? = null) {

    private var romPath: String? = null

    /** Types programs into Super Mario Bros. through the pads. Null when there is no movie player to do it with. */
    val aces: AceRunner? = movies?.let { AceRunner(nes, it) }

    fun startEmulator() {
        nes.startEmulation()
    }

    fun stopEmulator() {
        nes.stopEmulation()
    }

    fun loadRom(path: String): Boolean {
        movies?.stop()
        aces?.reset()
        return nes.loadRom(path).also { romPath = if (it) path else null }
    }

    /** Switches the console off and on, with the same ROM in it. */
    fun powerOn(): Boolean = (romPath?.let(::loadRom) == true).also { if (it) startEmulator() }

    /**
     * Powers the console on again with the loaded ROM and plays [file] on both pads.
     *
     * @return the movie, and whether it was made on the same dump of the game: true, false,
     *   or null when the file does not say.
     * @throws MovieFormatException if it cannot be played; the game is then left alone.
     */
    fun playMovie(file: File): Pair<InputMovie, Boolean?> {
        val player = checkNotNull(movies) { "this interface was built without a movie player" }
        val rom = romPath ?: throw MovieFormatException("Load a ROM first, then the movie")
        val movie = try {
            InputMovie.read(file)
        } catch (e: MovieFormatException) {
            throw e
        } catch (e: IOException) {
            throw MovieFormatException("${file.name} could not be read")
        }
        if (!loadRom(rom)) throw MovieFormatException("The ROM could not be loaded again")
        player.play(movie) { nes.frameCount }
        startEmulator()
        val sameRom = movie.romChecksum?.let { it == InputMovie.checksumOf(File(rom).readBytes()) }
        return movie to sameRom
    }

    @Composable
    fun nesScreenRenderer() {
        var frameCount by remember { mutableStateOf(0) }
        var currentBitmap by remember { mutableStateOf(screenView.getFrameBitmap()) }

        DisposableEffect(Unit) {
            screenView.onFrameReady = {
                currentBitmap = screenView.getFrameBitmap()
                frameCount++
            }

            onDispose {
                screenView.onFrameReady = null
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .aspectRatio(256f / 240f)
        ) {
            drawImage(
                image = currentBitmap,
                dstSize = IntSize(size.width.toInt(), size.height.toInt())
            )
        }
    }
}
