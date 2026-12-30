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
package knes.controllers.ace

import knes.controllers.MoviePlayer
import knes.controllers.ace.AceControls.Stage
import knes.emulator.NES

/** What the interface needs from whoever runs the programs. */
interface AceControls {
    enum class Stage {
        /** Not running, or not a Super Mario Bros. whose insides are where we expect them. */
        NO_GAME,

        /** The game is busy with something else than its title screen. */
        WAIT,

        /** Now. */
        READY,

        /** Waiting for the frame. */
        ARMED,

        /** The route is being played. */
        PLAYING,

        /** The game is running what the pads say. */
        TYPING,

        /** The program has started. The game has to be powered on again for another. */
        DONE,

        /** The glitch did not happen. */
        FAILED
    }

    val stage: Stage

    /** How much of the route is behind us, from 0 to 1. */
    val progress: Float

    /** Whether to hurry through the part that Mario plays, and through what [Ace.takesHours]. */
    var fastForward: Boolean

    /** @return false when this is not the moment, and then nothing happens. */
    fun run(ace: Ace, text: String = ""): Boolean

    /** Gives the pads back and forgets the attempt. Call it whenever the console is powered on. */
    fun reset()
}

/**
 * Runs an [Ace] on a console that has Super Mario Bros. in it.
 *
 * The moment matters. The game sorts its events into periods of 21 frames, and the route
 * only leads to the glitch when Start is pressed on one frame of the 21, on a title screen
 * that nothing has been done to. The player is asked for the right screen, which is
 * [AceControls.Stage.READY]; the frame is found here.
 */
class AceRunner(
    private val nes: NES,
    private val player: MoviePlayer,
    private val isRunning: () -> Boolean = { nes.isRunning }
) : AceControls {

    private class Attempt(val length: Int, val takesHours: Boolean) {
        @Volatile var at = -1
        @Volatile var failed = false
    }

    @Volatile
    private var attempt: Attempt? = null

    @Volatile
    override var fastForward: Boolean = false
        set(value) {
            field = value
            attempt?.let { nes.fastForward = hurries(it) }
        }

    override val stage: Stage
        get() {
            if (!isRunning() || !isKnownGame()) return Stage.NO_GAME
            // A movie that is playing keeps the pads.
            val now = attempt ?: return if (isTitleScreen() && !player.isPlaying) Stage.READY else Stage.WAIT
            return when {
                now.failed -> Stage.FAILED
                now.at < 0 -> Stage.ARMED
                now.at < AceTape.glitchAt -> Stage.PLAYING
                now.at < now.length - 1 -> Stage.TYPING
                else -> Stage.DONE
            }
        }

    override val progress: Float
        get() = ((attempt?.at ?: 0).coerceAtLeast(0).toFloat() / AceTape.glitchAt).coerceAtMost(1f)

    override fun run(ace: Ace, text: String): Boolean {
        if (stage != Stage.READY) return false
        val tape = ace.tape(text, nes::readByte)
        val now = Attempt(tape.movie.length, ace.takesHours)
        attempt = now
        player.playWhen(tape.movie, startWhen = { isTitleScreen() && nes.readByte(PERIOD) == RIGHT_FRAME }) { at ->
            if (attempt === now) {
                now.at = at
                nes.fastForward = hurries(now)
                if (at == tape.checkAt && !tape.happened(nes::readByte)) {
                    now.failed = true
                    player.stop()
                }
            }
        }
        return true
    }

    override fun reset() {
        if (attempt != null) player.stop()
        attempt = null
        nes.fastForward = false
    }

    private fun hurries(now: Attempt) =
        fastForward && (now.at in 0 until AceTape.glitchAt || now.takesHours && now.at >= now.length - 1)

    private fun isTitleScreen() = nes.readByte(MODE) == 0 && nes.readByte(MODE_TASK) == MENU &&
        nes.readByte(DEMO_TIMER) > 1 && nes.readByte(PLAYERS) == 0 && nes.readByte(SECOND_QUEST) == 0

    /** The routines the programs call, looked up rather than trusting the name or the hash of a dump. */
    private fun isKnownGame() = nes.isRomLoaded && LANDMARKS.all { (address, bytes) ->
        bytes.withIndex().all { (i, byte) -> nes.readByte(address + i) == byte }
    }

    private companion object {
        const val MODE = 0x0770
        const val MODE_TASK = 0x0772
        const val MENU = 3
        const val DEMO_TIMER = 0x07A2
        const val PLAYERS = 0x077A
        const val SECOND_QUEST = 0x07FC

        /** Counts the 21 frames down. */
        const val PERIOD = 0x077F
        const val RIGHT_FRAME = 8

        val LANDMARKS = listOf(
            0x8057 to listOf(0x4C, 0x57, 0x80), // the endless loop
            0x8082 to listOf(0xAD, 0x78, 0x07), // the NMI
            0x8220 to listOf(0xA0, 0x00), // sprites off the screen
            0x8E19 to listOf(0xAD, 0x02, 0x20), // clear the screens
            0x8E5C to listOf(0xA9, 0x01, 0x8D, 0x16, 0x40), // read the pads
            0x8EED to listOf(0x8D, 0x00, 0x20), // write PPUCTRL
            0x9C03 to listOf(0x20, 0x13, 0x9C), // find the level
            0xF2D0 to listOf(0xAD, 0x70, 0x07) // sound
        )
    }
}
