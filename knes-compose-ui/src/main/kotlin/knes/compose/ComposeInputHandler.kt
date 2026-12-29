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

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.type
import knes.controllers.ControllerPorts
import knes.controllers.ControllerProvider
import knes.emulator.input.InputHandler

/**
 * The first controller port of the Compose UI: keyboard and gamepad from [ports], and
 * whatever the API presses.
 */
class ComposeInputHandler(val ports: ControllerPorts) : InputHandler {

    /** Additional input source (e.g. API controller) merged into getKeyState */
    @Volatile
    var additionalInput: ControllerProvider? = null

    fun keyEventHandler(event: KeyEvent): Boolean = when (event.type) {
        KeyEventType.KeyDown -> ports.key(event.key.nativeKeyCode, true)
        KeyEventType.KeyUp -> ports.key(event.key.nativeKeyCode, false)
        else -> false
    }

    override fun getKeyState(padKey: Int): Short {
        // Any one pressed = pressed
        val local = ports.one.getKeyState(padKey)
        val api = additionalInput?.getKeyState(padKey) ?: 0x40
        return if (local == 0x41.toShort() || api == 0x41.toShort()) 0x41 else 0x40
    }
}
