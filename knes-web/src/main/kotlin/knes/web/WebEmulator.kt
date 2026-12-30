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
package knes.web

import knes.controllers.InputMovie
import knes.controllers.MovieFormatException
import knes.controllers.MoviePlayer
import knes.controllers.ace.Ace
import knes.controllers.ace.AceControls.Stage
import knes.controllers.ace.AceRunner
import knes.controllers.ace.AceTape
import knes.controllers.ace.AssemblyException
import knes.controllers.ace.CodeAce
import knes.controllers.ace.FileAce
import knes.controllers.ace.ProgramAce
import knes.controllers.ace.Tiles
import knes.emulator.NES
import knes.emulator.NesConfig
import knes.emulator.NesHost
import knes.emulator.input.InputHandler
import knes.emulator.utils.HiResTimer
import org.teavm.jso.JSExport

/*
 * The emulator as a JavaScript module. Everything exported here is called by player.js,
 * which owns what the browser owns: the clock, the canvas, the audio device and the keys.
 */

private const val PRESSED: Short = 0x41
private const val RELEASED: Short = 0x40

/** No instruction takes less than two cycles, so no frame has more instructions than this. */
private const val MAX_STEPS_PER_FRAME = NES.MAX_CYCLES_PER_FRAME / 2

/** One of the two ports. The page sets [buttons], a bit per `InputHandler.KEY_*`. */
private class Pad(override var isConnected: Boolean) : InputHandler {
    var buttons = 0

    override fun getKeyState(padKey: Int): Short = if (buttons shr padKey and 1 != 0) PRESSED else RELEASED
}

private val pads = arrayOf(Pad(isConnected = true), Pad(isConnected = false))

/** Takes the pads over while a program is typed in, and is not in the way otherwise. */
private val player = MoviePlayer(pads[0], pads[1])

/** The picture as canvas `ImageData` wants it: red, green, blue, alpha in memory order. */
private val pixels = IntArray(256 * 240)

private object Browser : NesHost {
    override fun sendErrorMsg(message: String) = println(message)
    override fun sendDebugMessage(message: String) {}
    override fun destroy() {}
    override fun getJoy1(): InputHandler = player.one
    override fun getJoy2(): InputHandler = player.two
    override fun getTimer(): HiResTimer = HiResTimer()

    override fun imageReady(skipFrame: Boolean, buffer: IntArray) {
        for (i in pixels.indices) {
            val rgb = buffer[i]
            pixels[i] = (0xFF shl 24) or (rgb and 0xFF shl 16) or (rgb and 0xFF00) or (rgb shr 16 and 0xFF)
        }
    }
}

private var nes: NES? = null

private fun console(): NES = checkNotNull(nes) { "no cartridge loaded" }

/** The module needs an entry point; the page calls the exports instead. */
fun main() {}

/** Powers a new console on with this cartridge in it. False if the bytes are not an iNES image. */
@JSExport
fun loadRom(image: ByteArray): Boolean {
    // Sound on makes the core clock its APU. Time emulation off keeps it from opening an
    // audio device and sleeping between frames: here the page does the pacing.
    val console = NES(Browser, NesConfig(enableSound = true, timeEmulation = false))
    nes = if (console.loadRom(image)) console else null
    player.stop()
    runner = nes?.let { AceRunner(it, player, isRunning = { true }) }
    runner?.fastForward = fastForward
    return nes != null
}

@JSExport
fun mapper(): Int = console().romIdentity!!.mapperId

/** False means the game runs on a stand-in for its board, and will not work properly. */
@JSExport
fun isMapperSupported(): Boolean = console().isMapperSupported

/**
 * Runs the console up to its next frame. False if the game has crashed.
 *
 * Not `NES.stepFrame`: a crashed CPU takes no cycles, so that never returns, and here it
 * would take the browser tab with it.
 */
@JSExport
fun runFrame(): Boolean {
    val console = console()
    val target = console.frameCount + 1
    var steps = 0
    while (console.frameCount < target) {
        if (console.cpu.crash || steps++ > MAX_STEPS_PER_FRAME) return false
        console.stepInstruction()
    }
    return true
}

/** The last frame, 256 by 240. JavaScript gets a copy, so the page has to ask for every one. */
@JSExport
fun framePixels(): IntArray = pixels

/** The sound made since the last call, as interleaved left and right samples. */
@JSExport
fun takeAudio(): FloatArray {
    val papu = console().papu
    val bytes = papu.sampleBuffer
    val samples = FloatArray(papu.bufferPos / 2) { i ->
        ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)) / 32768f
    }
    papu.bufferPos = 0
    return samples
}

@JSExport
fun audioSampleRate(): Int = console().papu.sampleRate

/** What [port] 0 or 1 holds down now, a bit per `InputHandler.KEY_*`. */
@JSExport
fun setButtons(port: Int, buttons: Int) {
    pads[port].buttons = buttons
}

@JSExport
fun setSecondPadConnected(connected: Boolean) {
    pads[1].isConnected = connected
}

/*
 * The programs to type into Super Mario Bros. The page draws the menu; what is in it, when
 * it can be done and how is the same as in the desktop interface.
 */

private var runner: AceRunner? = null
private var code: CodeAce? = null
private var tape: FileAce? = null
private var fastForward = false

/** The menu, and after it what the visitor brings: a program they wrote, and a tape. */
private fun ace(index: Int): Ace? = when (index) {
    Ace.ALL.size -> code
    Ace.ALL.size + 1 -> tape
    else -> Ace.ALL[index]
}

@JSExport
fun aceCount(): Int = Ace.ALL.size

@JSExport
fun aceTitle(index: Int): String = Ace.ALL[index].title

@JSExport
fun aceSummary(index: Int): String = Ace.ALL[index].summary

/** Whether it shows a text of the player's. */
@JSExport
fun aceTakesText(index: Int): Boolean = Ace.ALL[index].takesText

/** Whether fast forward goes on after the glitch. */
@JSExport
fun aceTakesHours(index: Int): Boolean = Ace.ALL[index].takesHours

@JSExport
fun aceDefaultText(): String = Ace.DEFAULT_TEXT

/** [text] in what the game has letters for, and no longer than it can show. */
@JSExport
fun aceCleanText(text: String): String = Ace.clean(text)

/** The name of an `AceControls.Stage`. */
@JSExport
fun aceStage(): String = (runner?.stage ?: Stage.NO_GAME).name

/** How far Mario is on his way to the glitch, from 0 to 1. */
@JSExport
fun aceProgress(): Float = runner?.progress ?: 0f

/**
 * Starts one of the menu, or after them [setCode]'s or [loadTape]'s. False unless the stage
 * is READY, and then nothing happens.
 */
@JSExport
fun runAce(index: Int, text: String): Boolean = ace(index)?.let { runner?.run(it, text) } ?: false

/** Everything that will be pressed for it, a byte for each pad in turn. Empty if there is nothing yet. */
@JSExport
fun aceTape(index: Int, text: String): ByteArray {
    val game = nes?.takeIf { runner?.stage != Stage.NO_GAME }
    val movie = ace(index)?.preview(text) { game?.readByte(it) ?: 0 } ?: return ByteArray(0)
    return ByteArray(2 * movie.length) { (if (it % 2 == 0) movie.first(it / 2) else movie.second(it / 2)).toByte() }
}

/** How many entries of every tape are Mario playing. */
@JSExport
fun aceGlitchAt(): Int = AceTape.glitchAt

/** How many entries were played, or -1 when no tape is. */
@JSExport
fun acePosition(): Int = player.position ?: -1

/** The source of one of the menu, or "" for those that are not a program of ours. */
@JSExport
fun aceSource(index: Int, text: String): String = (ace(index) as? ProgramAce)?.listing(text) ?: ""

@JSExport
fun aceIncludes(): Array<String> = CodeAce.INCLUDES.toTypedArray()

@JSExport
fun aceInclude(name: String): String = CodeAce.include(name)

/** Assembles a program the visitor wrote. Returns what is wrong with it, or "". */
@JSExport
fun setCode(source: String): String = try {
    code = null
    code = CodeAce.of(source)
    ""
} catch (e: AssemblyException) {
    e.message!!
}

/** For every byte of $0200-$07FF whether [setCode]'s program puts something there, 1 or 0. Empty without one. */
@JSExport
fun codeMap(): ByteArray = code?.used?.let { used -> ByteArray(used.size) { if (used[it]) 1 else 0 } } ?: ByteArray(0)

/** The names in [setCode]'s program, each with what it stands for: `name=address`. */
@JSExport
fun codeNames(): Array<String> = code?.names?.map { (name, value) -> "$name=$value" }?.toTypedArray() ?: emptyArray()

/** A game to start one's own from. */
@JSExport
fun starter(): String = CodeAce.STARTER

/** Takes somebody else's `.r08` tape. Returns what is wrong with it, or "". */
@JSExport
fun loadTape(name: String, bytes: ByteArray): String = try {
    tape = null
    tape = FileAce.of(name, InputMovie.r08(bytes))
    ""
} catch (e: MovieFormatException) {
    e.message!!
}

/** Gives the pads back and forgets the attempt. */
@JSExport
fun stopAce() {
    runner?.reset()
}

@JSExport
fun setFastForward(on: Boolean) {
    fastForward = on
    runner?.fastForward = on
}

/** Whether the page should run frames as fast as it can now. They make no sound. */
@JSExport
fun isHurrying(): Boolean = nes?.fastForward ?: false

/*
 * What agent.js lets an AI see of the console besides the picture.
 */

/** The console's own memory, $0000-$07FF, and nothing of the cartridge's. */
@JSExport
fun consoleRam(): ByteArray = ByteArray(0x800) { console().cpuMemory.load(it).toByte() }

/** The game's tiles as the console has them, 16 bytes each: 256 for sprites, then 256 for the background. */
@JSExport
fun tiles(): ByteArray = ByteArray(0x2000) { console().ppuMemory.load(it).toByte() }

/** The 32 colours that are set, as red, green and blue. The first 16 are the background's. */
@JSExport
fun colours(): IntArray = IntArray(32) { console().palTable.getEntry(console().ppuMemory.load(0x3F00 + it).toInt() and 0x3F) }

/** Where the processor is. */
@JSExport
fun programCounter(): Int = console().programCounter

/** The four bytes of each of the 64 sprites: line above it, tile, attributes, column. */
@JSExport
fun sprites(): ByteArray = ByteArray(0x100) { console().sprMemory.load(it).toByte() }

/** The 30 lines of the first background, with a space for whatever is not one of the game's letters. */
@JSExport
fun screenText(): Array<String> = Array(30) { line ->
    String(CharArray(32) { Tiles.letter(console().ppuMemory.load(0x2000 + 32 * line + it).toInt() and 0xFF) ?: ' ' })
}
