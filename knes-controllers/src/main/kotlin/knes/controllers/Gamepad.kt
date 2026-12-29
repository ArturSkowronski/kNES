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

/**
 * One gamepad a player can hold.
 *
 * @property id the name shown to the user and written to the settings file. The library
 *   gives a pad a new random id on every start, so its name is all there is to go by.
 * @property parts the physical devices behind it. A pair of Joy-Cons has two, and shares
 *   them with each half listed on its own.
 */
class Gamepad(
    val id: String,
    val parts: Set<String> = setOf(id),
    private val button: (Int) -> Boolean
) {
    fun isPressed(padKey: Int): Boolean = button(padKey)

    fun sharesHardwareWith(other: Gamepad): Boolean = parts.any { it in other.parts }
}

fun interface GamepadSource {
    /** The gamepads attached right now. Cheap enough to call on every read of a button. */
    fun devices(): List<Gamepad>
}

/** Tells pads of the same model apart: the second "Xbox Controller" becomes "Xbox Controller #2". */
internal fun uniqueNames(names: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return names.map { name ->
        val count = seen.merge(name, 1, Int::plus)!!
        if (count == 1) name else "$name #$count"
    }
}
