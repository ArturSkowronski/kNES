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

import knes.emulator.input.InputHandler
import java.awt.event.KeyEvent
import java.util.Properties

/** The buttons of a NES pad, in the order a settings screen lists them. */
enum class PadButton(val padKey: Int, val label: String) {
    UP(InputHandler.KEY_UP, "Up"),
    DOWN(InputHandler.KEY_DOWN, "Down"),
    LEFT(InputHandler.KEY_LEFT, "Left"),
    RIGHT(InputHandler.KEY_RIGHT, "Right"),
    A(InputHandler.KEY_A, "A"),
    B(InputHandler.KEY_B, "B"),
    START(InputHandler.KEY_START, "Start"),
    SELECT(InputHandler.KEY_SELECT, "Select"),
}

enum class Player { ONE, TWO }

/** Which gamepad a player holds, next to the keyboard. */
sealed interface GamepadChoice {
    /** The first attached gamepad the other player does not have. */
    data object Automatic : GamepadChoice

    data object None : GamepadChoice

    /** One particular gamepad, by [Gamepad.id]. It may not be attached. */
    data class Device(val id: String) : GamepadChoice
}

/** @property keys AWT key codes. A button with no entry has no key. */
data class PadSettings(
    val keys: Map<PadButton, Int>,
    val gamepad: GamepadChoice = GamepadChoice.Automatic
)

data class ControllerSettings(
    val one: PadSettings = PadSettings(DEFAULT_KEYS_ONE),
    val two: PadSettings = PadSettings(DEFAULT_KEYS_TWO),
    val secondPadConnected: Boolean = false
) {
    operator fun get(player: Player): PadSettings = if (player == Player.ONE) one else two

    private fun with(player: Player, pad: PadSettings) =
        if (player == Player.ONE) copy(one = pad) else copy(two = pad)

    /**
     * Gives [keyCode] to one button. Whatever button had it before, on either pad, is left
     * without a key: one key pressing two buttons is never what a player meant.
     */
    fun withKey(player: Player, button: PadButton, keyCode: Int): ControllerSettings {
        val freed = copy(
            one = one.copy(keys = one.keys.filterValues { it != keyCode }),
            two = two.copy(keys = two.keys.filterValues { it != keyCode })
        )
        val pad = freed[player]
        return freed.with(player, pad.copy(keys = pad.keys + (button to keyCode)))
    }

    fun withGamepad(player: Player, choice: GamepadChoice): ControllerSettings =
        with(player, this[player].copy(gamepad = choice))

    fun toProperties(): Properties = Properties().apply {
        setProperty(SECOND_PAD, secondPadConnected.toString())
        for (player in Player.entries) {
            val pad = this@ControllerSettings[player]
            when (val choice = pad.gamepad) {
                GamepadChoice.Automatic -> setProperty(name(player, GAMEPAD), "auto")
                GamepadChoice.None -> setProperty(name(player, GAMEPAD), "none")
                is GamepadChoice.Device -> setProperty(name(player, GAMEPAD), DEVICE + choice.id)
            }
            for (button in PadButton.entries) {
                setProperty(name(player, button.name.lowercase()), pad.keys[button]?.toString() ?: "")
            }
        }
    }

    companion object {
        private const val SECOND_PAD = "player2.connected"
        private const val GAMEPAD = "gamepad"
        private const val DEVICE = "device:"

        val DEFAULT_KEYS_ONE = mapOf(
            PadButton.UP to KeyEvent.VK_UP,
            PadButton.DOWN to KeyEvent.VK_DOWN,
            PadButton.LEFT to KeyEvent.VK_LEFT,
            PadButton.RIGHT to KeyEvent.VK_RIGHT,
            PadButton.A to KeyEvent.VK_Z,
            PadButton.B to KeyEvent.VK_X,
            PadButton.START to KeyEvent.VK_ENTER,
            PadButton.SELECT to KeyEvent.VK_SPACE,
        )

        /** Every one of them is on a laptop keyboard, and none is a key of player one. */
        val DEFAULT_KEYS_TWO = mapOf(
            PadButton.UP to KeyEvent.VK_W,
            PadButton.DOWN to KeyEvent.VK_S,
            PadButton.LEFT to KeyEvent.VK_A,
            PadButton.RIGHT to KeyEvent.VK_D,
            PadButton.A to KeyEvent.VK_G,
            PadButton.B to KeyEvent.VK_F,
            PadButton.START to KeyEvent.VK_T,
            PadButton.SELECT to KeyEvent.VK_R,
        )

        private fun name(player: Player, what: String) = "player${player.ordinal + 1}.$what"

        /** Reads what it can. A missing or damaged entry keeps its default, and only that one. */
        fun fromProperties(properties: Properties): ControllerSettings {
            val defaults = ControllerSettings()
            fun pad(player: Player): PadSettings {
                val keys = LinkedHashMap<PadButton, Int>()
                for (button in PadButton.entries) {
                    val text = properties.getProperty(name(player, button.name.lowercase()))?.trim()
                    if (text == "") continue // unbound on purpose
                    (text?.toIntOrNull() ?: defaults[player].keys[button])?.let { keys[button] = it }
                }
                val gamepad = properties.getProperty(name(player, GAMEPAD))
                return PadSettings(
                    keys,
                    when {
                        gamepad == "none" -> GamepadChoice.None
                        gamepad != null && gamepad.startsWith(DEVICE) ->
                            GamepadChoice.Device(gamepad.removePrefix(DEVICE))
                        else -> GamepadChoice.Automatic
                    }
                )
            }
            return ControllerSettings(
                pad(Player.ONE),
                pad(Player.TWO),
                properties.getProperty(SECOND_PAD)?.trim() == "true"
            )
        }
    }
}

/** What to call a key on screen. */
fun keyName(keyCode: Int): String = when (keyCode) {
    KeyEvent.VK_UP -> "Arrow up"
    KeyEvent.VK_DOWN -> "Arrow down"
    KeyEvent.VK_LEFT -> "Arrow left"
    KeyEvent.VK_RIGHT -> "Arrow right"
    KeyEvent.VK_ENTER -> "Enter"
    KeyEvent.VK_SPACE -> "Space"
    KeyEvent.VK_TAB -> "Tab"
    KeyEvent.VK_BACK_SPACE -> "Backspace"
    KeyEvent.VK_SHIFT -> "Shift"
    KeyEvent.VK_CONTROL -> "Ctrl"
    KeyEvent.VK_ALT -> "Alt"
    else -> KeyEvent.getKeyText(keyCode)
}
