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
import java.util.concurrent.atomic.AtomicReference

/**
 * Sits between the console's ports and the players' own pads. While a movie plays the
 * console sees only the movie; otherwise it sees [ownOne] and [ownTwo].
 *
 * The emulation thread drives it from [InputHandler.strobed]; the interface starts, stops
 * and watches it from its own.
 */
class MoviePlayer(private val ownOne: InputHandler, private val ownTwo: InputHandler) {

    private class Run(
        val movie: InputMovie,
        val frame: () -> Long,
        var startWhen: (() -> Boolean)?,
        val onEntry: (Int) -> Unit
    ) {
        val start = frame()

        // Entry -1 is the time before the first strobe: both pads are there and untouched.
        @Volatile var at = -1

        /** @return false when there is nothing left to play. */
        fun advance(): Boolean {
            val condition = startWhen
            if (condition != null) {
                if (!condition()) return true
                startWhen = null
            }
            at = when (movie.clock) {
                InputMovie.Clock.STROBE -> at + 1
                // The strobe comes in the vertical blank that ends a frame here and begins one in FCEUX.
                InputMovie.Clock.FRAME -> (frame() - start + 1).coerceAtMost(movie.length.toLong()).toInt()
            }
            return (at < movie.length).also { if (it) onEntry(at) }
        }

        fun pressed(first: Boolean, padKey: Int): Boolean {
            val now = at
            if (now < 0) return false
            return (if (first) movie.first(now) else movie.second(now)) and BITS[padKey] != 0
        }
    }

    private val run = AtomicReference<Run?>()

    val one: InputHandler = Port(first = true)
    val two: InputHandler = Port(first = false)

    val isPlaying: Boolean get() = run.get() != null

    /** Entries played so far, or null when no movie plays. */
    val position: Int? get() = run.get()?.let { it.at + 1 }

    /**
     * Starts [movie] on a console that has just been powered on and is not running yet.
     * [frame] is that console's frame counter.
     */
    fun play(movie: InputMovie, frame: () -> Long) {
        run.set(Run(movie, frame, startWhen = null, onEntry = {}))
    }

    /**
     * Starts [movie] on a console that is running already, on the first strobe at which
     * [startWhen] holds. Until then both pads are there and nobody touches them.
     *
     * Both functions are called on the emulation thread, [onEntry] with each entry as the
     * game is about to read it. Only for a movie that goes by strobes.
     */
    fun playWhen(movie: InputMovie, startWhen: () -> Boolean, onEntry: (Int) -> Unit = {}) {
        require(movie.clock == InputMovie.Clock.STROBE) { "a movie by frames has to start at power-on" }
        run.set(Run(movie, { 0 }, startWhen, onEntry))
    }

    fun stop() {
        run.set(null)
    }

    private inner class Port(private val first: Boolean) : InputHandler {
        private val own get() = if (first) ownOne else ownTwo

        override fun getKeyState(padKey: Int): Short {
            val now = run.get() ?: return own.getKeyState(padKey)
            return if (now.pressed(first, padKey)) 0x41 else 0x40
        }

        override val isConnected: Boolean
            get() = run.get()?.let { first || it.movie.hasSecondPad } ?: own.isConnected

        override fun strobed() {
            // One line strobes both ports, so one of them is enough to count by.
            // The interface may have started another movie meanwhile, and that one must not end.
            if (first) run.get()?.let { if (!it.advance()) run.compareAndSet(it, null) }
            own.strobed()
        }
    }

    private companion object {
        val BITS = IntArray(InputHandler.NUM_KEYS).also {
            it[InputHandler.KEY_A] = 0x80
            it[InputHandler.KEY_B] = 0x40
            it[InputHandler.KEY_SELECT] = 0x20
            it[InputHandler.KEY_START] = 0x10
            it[InputHandler.KEY_UP] = 0x08
            it[InputHandler.KEY_DOWN] = 0x04
            it[InputHandler.KEY_LEFT] = 0x02
            it[InputHandler.KEY_RIGHT] = 0x01
        }
    }
}
