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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import knes.controllers.ControllerPorts
import knes.controllers.ControllerSettings
import knes.controllers.Gamepad
import knes.controllers.GamepadChoice
import knes.controllers.PadButton
import knes.controllers.Player
import knes.controllers.keyName
import kotlinx.coroutines.delay
import java.awt.event.KeyEvent as AwtKeyEvent

/** Forgets held keys when its window loses focus, because their key-up will not arrive here. */
@Composable
fun ReleaseKeysWithoutFocus(ports: ControllerPorts) {
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (!focused) ports.releaseKeys() }
}

@Composable
fun ControllersWindow(ports: ControllerPorts, saveFailed: Boolean, onClose: () -> Unit) {
    Window(
        onCloseRequest = onClose,
        title = "Controllers",
        state = rememberWindowState(width = 720.dp, height = 640.dp)
    ) {
        ReleaseKeysWithoutFocus(ports)
        MaterialTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                ControllersPanel(ports, saveFailed)
            }
        }
    }
}

private data class Live(
    val settings: ControllerSettings,
    val devices: List<String>,
    val holding: Map<Player, String?>,
    val pressed: Set<Pair<Player, PadButton>>
)

private fun ControllerPorts.live() = Live(
    settings,
    devices().map(Gamepad::id),
    Player.entries.associateWith { gamepadOf(it)?.id },
    Player.entries.flatMap { player ->
        PadButton.entries.filter { isPressed(player, it) }.map { player to it }
    }.toSet()
)

/** Both ports side by side. A button lights up while it is pressed, so a pad can be tried without a game. */
@Composable
fun ControllersPanel(ports: ControllerPorts, saveFailed: Boolean = false) {
    var live by remember { mutableStateOf(ports.live()) }
    var binding by remember { mutableStateOf<Pair<Player, PadButton>?>(null) }
    val focus = remember { FocusRequester() }

    // Gamepads have no events here, they have to be asked.
    LaunchedEffect(ports) {
        while (true) {
            live = ports.live()
            delay(33)
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun change(action: () -> Unit) {
        binding = null
        action()
        live = ports.live()
        focus.requestFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val target = binding ?: return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    when (val code = event.key.nativeKeyCode) {
                        AwtKeyEvent.VK_ESCAPE -> change {}
                        // Cmd is on its way to being Cmd+Q or Cmd+W.
                        AwtKeyEvent.VK_UNDEFINED, AwtKeyEvent.VK_META -> {}
                        else -> change { ports.update(ports.settings.withKey(target.first, target.second, code)) }
                    }
                }
                true
            }
            .onKeyEvent { event ->
                when (event.type) {
                    KeyEventType.KeyDown -> ports.key(event.key.nativeKeyCode, true)
                    KeyEventType.KeyUp -> ports.key(event.key.nativeKeyCode, false)
                    else -> false
                }.also { live = ports.live() }
            }
            .focusRequester(focus)
            .focusable()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (player in Player.entries) {
                PlayerCard(
                    player = player,
                    live = live,
                    binding = binding?.takeIf { it.first == player }?.second,
                    onPlug = { plugged ->
                        change { ports.update(ports.settings.copy(secondPadConnected = plugged)) }
                    },
                    onBind = { button ->
                        ports.releaseKeys()
                        binding = if (binding == player to button) null else player to button
                        focus.requestFocus()
                    },
                    onGamepad = { choice -> change { ports.chooseGamepad(player, choice) } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    binding != null -> "Press a key, or Esc to cancel."
                    saveFailed -> "Could not save the settings. They will last until kNES closes."
                    else -> "Click a key to change it. A dot turns green while its button is pressed."
                },
                style = MaterialTheme.typography.body2,
                color = if (saveFailed && binding == null) MaterialTheme.colors.error else MaterialTheme.colors.onSurface,
                modifier = Modifier.weight(1f).testTag("hint")
            )
            TextButton(
                onClick = {
                    change {
                        ports.update(ControllerSettings(secondPadConnected = ports.settings.secondPadConnected))
                    }
                },
                modifier = Modifier.testTag("defaults")
            ) { Text("Restore defaults") }
        }
    }
}

@Composable
private fun PlayerCard(
    player: Player,
    live: Live,
    binding: PadButton?,
    onPlug: (Boolean) -> Unit,
    onBind: (PadButton) -> Unit,
    onGamepad: (GamepadChoice) -> Unit,
    modifier: Modifier = Modifier
) {
    val number = player.ordinal + 1
    val enabled = player == Player.ONE || live.settings.secondPadConnected
    val pad = live.settings[player]

    Card(modifier = modifier, elevation = 2.dp) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Player $number", style = MaterialTheme.typography.h6, modifier = Modifier.weight(1f))
                if (player == Player.TWO) {
                    Text(
                        if (enabled) "Plugged in" else "Unplugged",
                        style = MaterialTheme.typography.body2
                    )
                    Switch(checked = enabled, onCheckedChange = onPlug, modifier = Modifier.testTag("plug2"))
                }
            }
            GamepadPicker(number, enabled, pad.gamepad, live.devices, live.holding[player], onGamepad)
            Divider(modifier = Modifier.padding(vertical = 8.dp))
            for (button in PadButton.entries) {
                val pressed = player to button in live.pressed
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(12.dp).background(
                            if (pressed) MaterialTheme.colors.secondary
                            else MaterialTheme.colors.onSurface.copy(alpha = 0.12f),
                            CircleShape
                        ).testTag("lamp$number-${button.name}${if (pressed) "-on" else ""}")
                    )
                    Text(
                        button.label,
                        color = MaterialTheme.colors.onSurface.copy(
                            alpha = if (enabled) ContentAlpha.high else ContentAlpha.disabled
                        ),
                        modifier = Modifier.padding(start = 12.dp).weight(1f)
                    )
                    OutlinedButton(
                        onClick = { onBind(button) },
                        enabled = enabled,
                        modifier = Modifier.width(140.dp).testTag("key$number-${button.name}")
                    ) {
                        Text(
                            when {
                                binding == button -> "Press a key…"
                                else -> pad.keys[button]?.let(::keyName) ?: "Not set"
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GamepadPicker(
    number: Int,
    enabled: Boolean,
    choice: GamepadChoice,
    devices: List<String>,
    holding: String?,
    onChoose: (GamepadChoice) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val label = when (choice) {
        GamepadChoice.Automatic -> when {
            !enabled -> "Automatic"
            holding == null -> "Automatic (none free)"
            else -> "Automatic ($holding)"
        }
        GamepadChoice.None -> "Keyboard only"
        is GamepadChoice.Device -> if (choice.id in devices) choice.id else "${choice.id} (not connected)"
    }
    Text("Gamepad", style = MaterialTheme.typography.caption)
    Box {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("gamepad$number")
        ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun item(text: String, value: GamepadChoice) = DropdownMenuItem(
                onClick = { open = false; onChoose(value) },
                modifier = Modifier.testTag("choice$number-$text")
            ) { Text(text) }

            item("Automatic", GamepadChoice.Automatic)
            item("Keyboard only", GamepadChoice.None)
            devices.forEach { item(it, GamepadChoice.Device(it)) }
        }
    }
}
