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
package knes.emulator.papu

import javax.sound.sampled.SourceDataLine

/** Where the APU's sound goes: what the core needs of a `SourceDataLine`, without naming one. */
interface AudioLine {
    /** Size of the line's buffer, in bytes. */
    val bufferSize: Int
    val isPlaying: Boolean

    /** Bytes that can be written without blocking. */
    fun available(): Int
    fun write(samples: ByteArray, length: Int)

    /** Blocks the emulation while the device plays on. This is what holds the console to real time. */
    fun sleep(millis: Long)
    fun close()
}

/** The desktop's audio device. Only [PAPU.start] opens one, so other platforms never need `javax.sound`. */
internal class JavaSoundLine(private val line: SourceDataLine) : AudioLine {
    override val bufferSize: Int get() = line.bufferSize
    override val isPlaying: Boolean get() = line.isOpen && line.isActive
    override fun available(): Int = line.available()
    override fun write(samples: ByteArray, length: Int) {
        line.write(samples, 0, length)
    }
    override fun sleep(millis: Long) {
        try {
            Thread.sleep(millis)
        } catch (_: InterruptedException) {
            // Ignore
        }
    }
    override fun close() = line.close()
}
