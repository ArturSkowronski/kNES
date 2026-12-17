package knes.emulator.papu

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import knes.emulator.NES
import knes.emulator.NesConfig
import knes.emulator.NesHost
import knes.emulator.input.InputHandler
import knes.emulator.utils.HiResTimer
import java.io.File

private fun host() = object : NesHost {
    override fun sendErrorMsg(message: String) {}
    override fun sendDebugMessage(message: String) {}
    override fun destroy() {}
    override fun getJoy1(): InputHandler = object : InputHandler {
        override fun getKeyState(padKey: Int): Short = 0x40
    }
    override fun getJoy2(): InputHandler? = null
    override fun getTimer(): HiResTimer = HiResTimer()
    override fun imageReady(skipFrame: Boolean, buffer: IntArray) {}
}

/**
 * The delta modulation channel plays samples straight out of the cartridge, so it has
 * to read through whichever mapper the loaded ROM installed.
 */
class DmcSampleReadTest : FunSpec({
    val rom = File("src/test/resources/nestest.nes").absolutePath

    test("a sample byte comes from the cartridge that is loaded") {
        val nes = NES(host(), NesConfig.HEADLESS)
        nes.loadRom(rom) shouldBe true

        val fromCartridge = nes.memoryMapper!!.load(0xC000).toInt()

        nes.papu.loadSample(0xC000) shouldBe fromCartridge
    }

    test("a game can play a sample with sound switched on") {
        // Sound on, so the APU is clocked; no frame pacing, so no audio device is needed.
        val nes = NES(host(), NesConfig(enableSound = true, timeEmulation = false))
        nes.loadRom(rom) shouldBe true
        val mapper = nes.memoryMapper!!

        mapper.write(0x4010, 0x0F) // fastest rate, no loop, no IRQ
        mapper.write(0x4012, 0x00) // sample starts at $C000
        mapper.write(0x4013, 0x01) // and is 17 bytes long
        mapper.write(0x4015, 0x10) // play it
        repeat(2) { nes.stepFrame() }

        // The last byte the channel fetched is the last byte of the sample.
        nes.papu.currentAddress shouldBe 0xC010
    }
})
