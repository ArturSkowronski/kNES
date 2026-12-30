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

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import knes.controllers.ControllerPorts
import knes.controllers.MovieFormatException
import knes.controllers.ace.Ace
import knes.controllers.ace.AceControls
import knes.controllers.ace.AceControls.Stage
import knes.controllers.ace.FileAce
import kotlinx.coroutines.delay
import java.awt.Toolkit
import java.io.File
import java.io.IOException

private val GREEN = Color(0xFF1B7F3B)
private val AMBER = Color(0xFFB26A00)

private val WIDTH = 320.dp
private val HEIGHT = 700.dp

/** Right of [main], or as far right as the screen goes. */
internal fun beside(main: WindowState): WindowPosition {
    val at = main.position as? WindowPosition.Absolute ?: return WindowPosition.PlatformDefault
    val screen = Toolkit.getDefaultToolkit().screenSize.width.dp
    return WindowPosition.Absolute(minOf(at.x + main.size.width, screen - WIDTH).coerceAtLeast(0.dp), at.y)
}

/**
 * The menu of programs, in a window of its own so that the game stays in sight. The keys
 * pressed here go to the game too: the last click before playing is in this window.
 */
@Composable
fun AceWindow(
    runner: AceControls,
    ports: ControllerPorts,
    position: WindowPosition,
    onKeyEvent: (KeyEvent) -> Boolean,
    powerOn: () -> Unit,
    chooseTape: () -> File?,
    onClose: () -> Unit
) {
    val focus = remember { FocusRequester() }
    Window(
        onCloseRequest = onClose,
        title = "Mario ACE",
        state = rememberWindowState(position = position, width = WIDTH, height = HEIGHT),
        onKeyEvent = onKeyEvent
    ) {
        ReleaseKeysWithoutFocus(ports)
        LaunchedEffect(Unit) { focus.requestFocus() }
        MaterialTheme {
            Surface(Modifier.fillMaxSize().focusRequester(focus).focusable()) {
                // A button that kept the focus would take Enter and Space, which are Start and Select.
                AcePanel(runner, powerOn, chooseTape, focus::requestFocus, Modifier.fillMaxSize().padding(16.dp))
            }
        }
    }
}

/**
 * The choice of programs to type into Super Mario Bros., and the button that does it.
 * The button is green when pressing it will work, and only then can it be pressed.
 */
@Composable
fun AcePanel(
    runner: AceControls,
    powerOn: () -> Unit,
    chooseTape: () -> File? = { null },
    afterClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Null is the player's own tape, which is [tape] once there is one.
    var chosen by remember { mutableStateOf<Ace?>(Ace.ALL.first()) }
    var tape by remember { mutableStateOf<FileAce?>(null) }
    var tapeError by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf(Ace.DEFAULT_TEXT) }
    var stage by remember { mutableStateOf(runner.stage) }
    var progress by remember { mutableStateOf(0f) }
    var fastForward by remember { mutableStateOf(runner.fastForward) }

    // The game does not say when it reaches its title screen, so the panel looks.
    LaunchedEffect(runner) {
        while (true) {
            stage = runner.stage
            progress = runner.progress
            delay(50)
        }
    }

    val busy = stage in listOf(Stage.ARMED, Stage.PLAYING, Stage.TYPING)
    val toRun = chosen ?: tape
    val green = stage == Stage.READY && toRun != null

    Column(modifier) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            (Ace.ALL + null).forEach { ace ->
                val selected = ace === chosen
                Text(
                    ace?.title ?: "From a file",
                    style = MaterialTheme.typography.body2,
                    color = MaterialTheme.colors.onSurface.copy(alpha = if (busy && !selected) ContentAlpha.disabled else ContentAlpha.high),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (selected) MaterialTheme.colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                        .selectable(selected, enabled = !busy, role = Role.RadioButton) { chosen = ace; afterClick() }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        val now = chosen
        if (now == null) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp).height(60.dp)) {
                OutlinedButton(
                    onClick = {
                        chooseTape()?.let { file ->
                            try {
                                tape = FileAce.read(file)
                                tapeError = null
                            } catch (e: IOException) {
                                tapeError = (e as? MovieFormatException)?.message ?: "${file.name} could not be read"
                            }
                        }
                        afterClick()
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Choose an .r08 tape")
                }
                Text(
                    tapeError ?: tape?.title ?: "NICE PIPES, a rickroll, smb_player",
                    style = MaterialTheme.typography.caption,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp).testTag("aceTape")
                )
            }
        } else if (now.takesText) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = Ace.clean(it) },
                enabled = !busy,
                singleLine = true,
                label = { Text(now.summary) },
                // What is typed here is not for the game as well.
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(60.dp).onKeyEvent { true }.testTag("aceText")
            )
        } else {
            Text(
                now.summary,
                style = MaterialTheme.typography.caption,
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).height(56.dp)
            )
        }

        Button(
            onClick = {
                when {
                    busy -> runner.reset()
                    stage == Stage.READY -> toRun?.let { runner.run(it, text) }
                    else -> powerOn()
                }
                stage = runner.stage
                afterClick()
            },
            enabled = green || stage !in listOf(Stage.WAIT, Stage.NO_GAME, Stage.READY),
            colors = if (green) {
                ButtonDefaults.buttonColors(backgroundColor = GREEN, contentColor = Color.White)
            } else {
                ButtonDefaults.buttonColors()
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp).testTag("aceButton")
        ) {
            Text(
                when {
                    busy -> "Stop"
                    stage == Stage.DONE || stage == Stage.FAILED -> "Power on again"
                    else -> "Run it"
                }
            )
        }

        Row(Modifier.padding(top = 8.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(12.dp).background(
                    when {
                        green || stage == Stage.DONE -> GREEN
                        busy -> AMBER
                        else -> MaterialTheme.colors.onSurface.copy(alpha = 0.2f)
                    },
                    CircleShape
                )
            )
            Text(if (stage == Stage.READY && !green) "Choose a tape first" else says(stage), style = MaterialTheme.typography.caption, modifier = Modifier.weight(1f).padding(start = 8.dp).testTag("aceStage"))
            // In the middle of a game the title screen may never come by itself.
            if (stage == Stage.WAIT) {
                TextButton(onClick = { powerOn(); stage = runner.stage; afterClick() }) { Text("Restart") }
            }
        }
        if (stage == Stage.PLAYING) {
            LinearProgressIndicator(progress, Modifier.fillMaxWidth())
        } else {
            Spacer(Modifier.height(ProgressIndicatorDefaults.StrokeWidth))
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).toggleable(fastForward, role = Role.Checkbox) {
                fastForward = it
                runner.fastForward = it
                afterClick()
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(fastForward, onCheckedChange = null, modifier = Modifier.padding(8.dp))
            Text(if (toRun?.takesHours == true) "Fast forward, also after the glitch" else "Fast forward to the glitch", style = MaterialTheme.typography.caption)
        }
    }
}

private fun says(stage: Stage): String = when (stage) {
    Stage.NO_GAME -> "Load Super Mario Bros. and start it"
    Stage.WAIT -> "Wait for the title screen, 1 player"
    Stage.READY -> "Now!"
    Stage.ARMED -> "Waiting for the right frame"
    Stage.PLAYING -> "Mario is on his way to the glitch"
    Stage.TYPING -> "The pads are typing the program in"
    Stage.DONE -> "It is running, and the pads are yours"
    Stage.FAILED -> "The glitch did not happen this time"
}
