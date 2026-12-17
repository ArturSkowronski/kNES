package knes.emulator

import knes.emulator.input.InputHandler
import knes.emulator.utils.HiResTimer

/**
 * A console with no window and no sound that keeps the last frame it drew.
 *
 * The PPU clears its buffer for the next frame as soon as it has handed one over, so a
 * test that wants to look at pixels has to catch them on the way out, as a real host
 * does.
 */
class TestConsole(config: NesConfig = NesConfig.HEADLESS) {
    /** Everything the console reported through [NesHost.sendErrorMsg]. */
    val errors = mutableListOf<String>()

    /** The most recent complete frame, 256 pixels by 240 lines. */
    val frame = IntArray(256 * 240)

    /** The buttons held down on the first controller, by their [InputHandler] numbers. */
    val held = HashSet<Int>()

    val nes: NES = NES(
        object : NesHost {
            override fun sendErrorMsg(message: String) { errors += message }
            override fun sendDebugMessage(message: String) {}
            override fun destroy() {}
            override fun getJoy1(): InputHandler = object : InputHandler {
                override fun getKeyState(padKey: Int): Short = if (padKey in held) 0x41 else 0x40
            }
            override fun getJoy2(): InputHandler? = null
            override fun getTimer(): HiResTimer = HiResTimer()
            override fun imageReady(skipFrame: Boolean, buffer: IntArray) {
                System.arraycopy(buffer, 0, frame, 0, frame.size)
            }
        },
        config,
    )

    /** The colour on screen at [x], [y] in the last frame. */
    fun pixel(x: Int, y: Int): Int = frame[y * 256 + x]

    /** The colour the PPU draws for entry [index] of the system palette. */
    fun colour(index: Int): Int = nes.palTable.getEntry(index)
}
