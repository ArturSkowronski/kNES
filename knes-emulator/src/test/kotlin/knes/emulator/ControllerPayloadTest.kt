package knes.emulator

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import knes.emulator.input.InputHandler
import knes.emulator.utils.HiResTimer
import java.io.File

/**
 * What a program typed in through the controllers needs from the console: code running
 * from RAM, both controller ports, unofficial opcodes and zero-page pointers that wrap.
 */
private class Pad(private val pressed: Set<Int>) : InputHandler {
    override fun getKeyState(padKey: Int): Short = if (padKey in pressed) 0x41 else 0x40
}

private fun console(second: InputHandler? = null): NES {
    val host = object : NesHost {
        override fun sendErrorMsg(message: String) {}
        override fun sendDebugMessage(message: String) {}
        override fun destroy() {}
        override fun getJoy1(): InputHandler = Pad(setOf(InputHandler.KEY_A))
        override fun getJoy2(): InputHandler? = second
        override fun getTimer(): HiResTimer = HiResTimer()
        override fun imageReady(skipFrame: Boolean, buffer: IntArray) {}
    }
    return NES(host, NesConfig.HEADLESS).also { check(it.loadRom(File("src/test/resources/nestest.nes").absolutePath)) }
}

private fun NES.enter(origin: Int, vararg program: Int): NES {
    program.forEachIndexed { i, byte -> poke(origin + i, byte) }
    jumpTo(origin)
    return this
}

private fun NES.run(steps: Int, vararg program: Int): NES {
    enter(0x0300, *program)
    repeat(steps) { stepInstruction() }
    return this
}

private fun NES.poke(address: Int, value: Int) = cpuMemory.write(address, value.toShort())

private fun NES.readPort(address: Int): List<Int> {
    memoryMapper!!.write(0x4016, 1)
    memoryMapper!!.write(0x4016, 0)
    return List(8) { memoryMapper!!.load(address).toInt() and 1 }
}

class ControllerPayloadTest : FunSpec({

    test("the second controller is read on its own port") {
        val nes = console(second = Pad(setOf(InputHandler.KEY_B, InputHandler.KEY_RIGHT)))
        nes.readPort(0x4016) shouldBe listOf(1, 0, 0, 0, 0, 0, 0, 0)
        nes.readPort(0x4017) shouldBe listOf(0, 1, 0, 0, 0, 0, 0, 1)
    }

    test("an empty second port reads as no buttons") {
        console().readPort(0x4017) shouldBe List(8) { 0 }
    }

    test("a second pad can be plugged in and pulled out while the game runs") {
        var plugged = false
        val nes = console(second = object : InputHandler {
            override fun getKeyState(padKey: Int): Short = 0x41
            override val isConnected: Boolean get() = plugged
        })
        // All 24 reads, and all the bits: exactly what a console with no second pad answers.
        fun raw(nes: NES): List<Int> {
            nes.readPort(0x4017)
            nes.memoryMapper!!.write(0x4016, 1)
            nes.memoryMapper!!.write(0x4016, 0)
            return List(24) { nes.memoryMapper!!.load(0x4017).toInt() }
        }
        raw(nes) shouldBe raw(console())
        plugged = true
        nes.readPort(0x4017) shouldBe List(8) { 1 }
        plugged = false
        raw(nes) shouldBe raw(console())
    }

    test("each strobe is announced once, before the buttons are read, even if port two is not") {
        val seen = mutableListOf<String>()
        val nes = console(second = object : InputHandler {
            override fun getKeyState(padKey: Int): Short = 0x40.toShort().also { seen += "read" }
            override fun strobed() { seen += "strobe" }
        })
        nes.readPort(0x4016)
        nes.readPort(0x4017)
        seen shouldBe listOf("strobe", "strobe") + List(8) { "read" }
    }

    test("SLO shifts memory and ORs it into A") {
        val nes = console()
        nes.poke(0x01, 0x83)
        nes.run(2, 0xA9, 0x18, 0x07, 0x01) // LDA #$18, SLO $01
        nes.readByte(0x01) shouldBe 0x06
        nes.cpu.REG_ACC_NEW shouldBe 0x1E
        nes.cpu.crash shouldBe false
    }

    test("a zero-page pointer at \$FF takes its high byte from \$00") {
        val nes = console()
        nes.poke(0xFF, 0x34)
        nes.poke(0x00, 0x02)
        nes.poke(0x100, 0x05)
        nes.poke(0x0234, 0x5A)
        nes.run(2, 0xA0, 0x00, 0xB1, 0xFF) // LDY #0, LDA ($FF),Y
        nes.cpu.REG_ACC_NEW shouldBe 0x5A
    }

    test("a taken branch pays for a page only when it leaves the next instruction's page") {
        // The branch ends its page, so the instruction after it is already on the target's.
        val near = console().enter(0x02FC, 0xA9, 0x00, 0xF0, 0x05) // LDA #0, BEQ $0305
        near.stepInstruction()
        near.stepInstruction() shouldBe 3
        near.programCounter shouldBe 0x0305

        // BMI used to be charged one cycle wherever it went.
        val far = console().enter(0x02F0, 0xA9, 0x80, 0x30, 0x20) // LDA #$80, BMI $0314
        far.stepInstruction()
        far.stepInstruction() shouldBe 4
        far.programCounter shouldBe 0x0314
    }
})
