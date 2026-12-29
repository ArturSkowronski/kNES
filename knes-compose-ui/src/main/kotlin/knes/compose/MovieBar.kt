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

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import knes.controllers.InputMovie
import knes.controllers.MovieFormatException
import knes.controllers.MoviePlayer
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private class Playing(val name: String, val movie: InputMovie, val sameRom: Boolean?)

/** The Play Movie button and, next to it, how the movie is doing. */
@Composable
fun MovieBar(
    player: MoviePlayer,
    choose: () -> File?,
    play: (File) -> Pair<InputMovie, Boolean?>,
    afterClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var playing by remember { mutableStateOf<Playing?>(null) }
    var position by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("") }

    // The movie ends on the emulation thread, so the bar looks rather than being told.
    LaunchedEffect(playing) {
        val now = playing ?: return@LaunchedEffect
        while (true) {
            position = player.position ?: break
            delay(100)
        }
        if (message.isEmpty()) message = "${now.name} is over, the pads are yours again"
        playing = null
    }

    Row(modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = {
            if (playing != null) {
                message = "Stopped, the pads are yours again"
                player.stop()
                playing = null
            } else {
                choose()?.let { file ->
                    try {
                        val (movie, sameRom) = play(file)
                        message = ""
                        position = 0
                        playing = Playing(file.name, movie, sameRom)
                    } catch (e: MovieFormatException) {
                        message = e.message.orEmpty()
                    }
                }
            }
            afterClick()
        }) {
            Text(if (playing != null) "Stop Movie" else "Play Movie")
        }
        Text(
            text = playing?.let { status(it, position) } ?: message,
            style = MaterialTheme.typography.body2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp)
        )
    }
}

private fun status(playing: Playing, position: Int): String {
    val unit = if (playing.movie.clock == InputMovie.Clock.FRAME) "frame" else "read"
    val progress = String.format(Locale.ENGLISH, "%s: %s %,d of %,d", playing.name, unit, position, playing.movie.length)
    return if (playing.sameRom == false) "$progress\nMade on a different dump of this game, so it may go off course" else progress
}
