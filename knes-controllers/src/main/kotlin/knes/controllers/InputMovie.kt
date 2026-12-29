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

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

/** A file that is not a movie, or one that asks for something kNES cannot replay. The message is for the user. */
class MovieFormatException(message: String) : IOException(message)

/**
 * Recorded input for both controllers, to be played from power-on.
 *
 * Each entry is two bytes, controller 1 and controller 2, with A in the top bit and Right
 * in the lowest: the order in which a pad shifts its buttons out.
 *
 * @property romChecksum the Base64 MD5 of the program and character data the movie was
 *   made on, when the file says so. Compare it with [checksumOf].
 */
class InputMovie private constructor(
    private val entries: ByteArray,
    val clock: Clock,
    val hasSecondPad: Boolean,
    val romChecksum: String?
) {
    /** What moves a movie on to its next entry. */
    enum class Clock {
        /** A new entry every frame, read or not. FCEUX records this way. */
        FRAME,

        /** A new entry every time the game strobes the pads, which it may do many times in a frame. */
        STROBE
    }

    val length: Int get() = entries.size / 2

    fun first(at: Int): Int = entries[2 * at].toInt() and 0xFF
    fun second(at: Int): Int = entries[2 * at + 1].toInt() and 0xFF

    companion object {
        val EXTENSIONS = listOf("fm2", "r08")

        private const val GAMEPAD = "1"
        private const val HEADER = 16
        private const val TRAINER = 512

        /** Reads an FCEUX text movie (`.fm2`) or a raw console-replay dump (`.r08`). */
        fun read(file: File): InputMovie = when (file.extension.lowercase()) {
            "fm2" -> fm2(file.readLines(Charsets.ISO_8859_1))
            "r08" -> r08(file.readBytes())
            else -> throw MovieFormatException("${file.name} is neither an .fm2 nor an .r08 movie")
        }

        internal fun r08(bytes: ByteArray): InputMovie {
            if (bytes.isEmpty() || bytes.size % 2 != 0) {
                throw MovieFormatException("An .r08 movie is pairs of bytes, and this one is ${bytes.size} bytes long")
            }
            return InputMovie(bytes, Clock.STROBE, hasSecondPad = true, romChecksum = null)
        }

        internal fun fm2(lines: List<String>): InputMovie {
            val header = lines.filter { !it.startsWith("|") && ' ' in it }
                .associate { it.substringBefore(' ') to it.substringAfter(' ').trim() }
            fun on(key: String) = (header[key] ?: "0") != "0"
            when {
                header["version"] != "3" -> throw MovieFormatException("Not an FCEUX movie of version 3")
                on("binary") -> throw MovieFormatException("Binary .fm2 movies are not supported, save it as text")
                "savestate" in header -> throw MovieFormatException("The movie starts from an FCEUX savestate, not from power-on")
                on("palFlag") -> throw MovieFormatException("The movie is for a PAL console")
                on("FDS") -> throw MovieFormatException("The movie is for the Famicom Disk System")
                on("fourscore") -> throw MovieFormatException("The movie needs four controllers")
                header["port0"] != GAMEPAD || header["port1"] !in listOf(null, "0", GAMEPAD) ->
                    throw MovieFormatException("The movie uses something other than gamepads")
            }

            val frames = lines.filter { it.startsWith("|") }
            if (frames.isEmpty()) throw MovieFormatException("The movie has no frames")
            val entries = ByteArray(2 * frames.size)
            frames.forEachIndexed { frame, line ->
                val fields = line.split('|')
                val command = fields[1].trim().ifEmpty { "0" }
                // Frame 0 often presses Reset, which changes nothing: playing starts from power-on.
                if (command != "0" && frame > 0) throw MovieFormatException("The movie presses Reset at frame $frame")
                entries[2 * frame] = pad(fields.getOrNull(2), frame)
                entries[2 * frame + 1] = pad(fields.getOrNull(3), frame)
            }
            val checksum = header["romChecksum"]?.removePrefix("base64:")
            return InputMovie(entries, Clock.FRAME, header["port1"] == GAMEPAD, checksum)
        }

        /** `RLDUTSBA`, with a dot or a space for a button that is up. */
        private fun pad(field: String?, frame: Int): Byte {
            if (field.isNullOrEmpty()) return 0
            if (field.length != 8) throw MovieFormatException("Frame $frame of the movie is damaged")
            return field.foldIndexed(0) { bit, pressed, c -> if (c == '.' || c == ' ') pressed else pressed or (1 shl bit) }.toByte()
        }

        /** The checksum FCEUX would put in a movie made on this iNES file, or null if it is not one. */
        fun checksumOf(rom: ByteArray): String? {
            if (rom.size < HEADER || String(rom, 0, 4, Charsets.ISO_8859_1) != "NES\u001A") return null
            val start = HEADER + if (rom[6].toInt() and 4 != 0) TRAINER else 0
            val size = (rom[4].toInt() and 0xFF) * 0x4000 + (rom[5].toInt() and 0xFF) * 0x2000
            if (start + size > rom.size) return null
            val md5 = MessageDigest.getInstance("MD5").apply { update(rom, start, size) }
            return Base64.getEncoder().encodeToString(md5.digest())
        }
    }
}
