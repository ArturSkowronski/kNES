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
import java.util.concurrent.ConcurrentHashMap

/**
 * The console's two controller ports, fed by the keyboard and the gamepads as
 * [ControllerSettings] says.
 *
 * A change of settings takes effect on the next read of a button, so it needs neither a
 * reset nor a reload. The interface changes them on its own thread while the emulation
 * thread reads them.
 */
class ControllerPorts(
    private val gamepads: GamepadSource = GamepadSource { emptyList() },
    initial: ControllerSettings = ControllerSettings(),
    private val onChange: (ControllerSettings) -> Unit = {}
) {
    @Volatile
    var settings: ControllerSettings = initial
        private set

    // Keys, not buttons: a button rebound while its key is down cannot stay pressed.
    private val heldKeys: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    val one: InputHandler = Port(Player.ONE)
    val two: InputHandler = Port(Player.TWO)

    fun update(new: ControllerSettings) {
        if (new == settings) return
        settings = new
        onChange(new)
    }

    /**
     * Hands a gamepad to [player]. If the other player had picked the same hardware, they
     * go back to [GamepadChoice.Automatic].
     */
    fun chooseGamepad(player: Player, choice: GamepadChoice) {
        var new = settings.withGamepad(player, choice)
        val other = if (player == Player.ONE) Player.TWO else Player.ONE
        val devices = gamepads.devices()
        val picked = find(devices, choice)
        val theirs = find(devices, new[other].gamepad)
        if (choice is GamepadChoice.Device && new[other].gamepad == choice ||
            picked != null && theirs != null && picked.sharesHardwareWith(theirs)
        ) {
            new = new.withGamepad(other, GamepadChoice.Automatic)
        }
        update(new)
    }

    fun devices(): List<Gamepad> = gamepads.devices()

    /** The gamepad [player] is holding now, after [GamepadChoice.Automatic] is worked out. */
    fun gamepadOf(player: Player): Gamepad? {
        val now = settings
        val choice = now[player].gamepad
        if (choice != GamepadChoice.Automatic) return find(gamepads.devices(), choice)

        val devices = gamepads.devices()
        val taken = when (player) {
            // Player one only gives way to a pad player two asked for by name.
            Player.ONE -> if (now.secondPadConnected) find(devices, now.two.gamepad) else null
            Player.TWO -> gamepadOf(Player.ONE)
        }
        return devices.firstOrNull { taken == null || !it.sharesHardwareWith(taken) }
    }

    private fun find(devices: List<Gamepad>, choice: GamepadChoice): Gamepad? =
        (choice as? GamepadChoice.Device)?.let { wanted -> devices.firstOrNull { it.id == wanted.id } }

    /** Takes a key event. True when some button of a plugged-in pad is on that key. */
    fun key(keyCode: Int, isPressed: Boolean): Boolean {
        // A release always counts: the key may have lost its button while it was down.
        if (!isPressed) heldKeys.remove(keyCode)
        val now = settings
        val used = keyCode in now.one.keys.values || now.secondPadConnected && keyCode in now.two.keys.values
        if (used && isPressed) heldKeys.add(keyCode)
        return used
    }

    /** For when the window loses focus: the key-up events are about to go somewhere else. */
    fun releaseKeys() = heldKeys.clear()

    fun isPressed(player: Player, button: PadButton): Boolean {
        val now = settings
        if (player == Player.TWO && !now.secondPadConnected) return false
        if (now[player].keys[button]?.let { it in heldKeys } == true) return true
        return try {
            gamepadOf(player)?.isPressed(button.padKey) == true
        } catch (_: RuntimeException) {
            false // the pad went away between finding it and reading it
        }
    }

    private inner class Port(private val player: Player) : InputHandler {
        override fun getKeyState(padKey: Int): Short =
            if (isPressed(player, BUTTONS[padKey])) 0x41 else 0x40

        override val isConnected: Boolean
            get() = player == Player.ONE || settings.secondPadConnected
    }

    private companion object {
        val BUTTONS = Array(InputHandler.NUM_KEYS) { padKey -> PadButton.entries.first { it.padKey == padKey } }
    }
}
