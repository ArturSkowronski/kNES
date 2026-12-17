package knes.emulator.cpu

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * Maskable interrupts, in both of the forms the CPU accepts.
 *
 * [CPU.requestIrq] is an edge: one request, serviced once or lost. [CPU.irqLine] is a
 * level: hardware that holds /IRQ low until it is acknowledged, which is what a cartridge
 * like the MMC5 does.
 */
class InterruptTest : FunSpec({
    val handler = 0x9000

    fun harness(): CpuTestHarness {
        val h = CpuTestHarness()
        h.writeMem(0xFFFE, handler and 0xFF)
        h.writeMem(0xFFFF, handler shr 8)
        return h
    }

    context("an edge request") {
        test("is serviced through the IRQ vector when interrupts are enabled") {
            val h = harness()
            h.setInterruptDisable(false)
            h.writeMem(handler, 0xA9) // LDA #$42
            h.writeMem(handler + 1, 0x42)

            h.cpu.requestIrq(CPU.IRQ_NORMAL)
            h.execute(0xEA)

            h.a shouldBe 0x42
            h.pc shouldBe handler + 1
            h.interruptDisable shouldBe true
        }

        test("made while interrupts are masked does not stop the CPU") {
            // The request used to break out of the run loop without being consumed, so
            // every later step returned at once, having executed nothing: the machine
            // stopped dead, and stepFrame() eventually threw.
            val h = harness()
            h.setInterruptDisable(true)

            h.cpu.requestIrq(CPU.IRQ_NORMAL)
            h.execute(0xA9, 0x42) // LDA #$42

            h.a shouldBe 0x42
        }

        test("made while interrupts are masked is lost, not remembered") {
            // The original vNES behaviour. A source that needs to be heard after CLI has
            // to keep asking, which is what the APU does every time it is clocked.
            val h = harness()
            h.setInterruptDisable(true)

            h.cpu.requestIrq(CPU.IRQ_NORMAL)
            h.executeN(2, 0x58, 0xEA) // CLI, NOP

            h.pc shouldBe 0x8001
        }
    }

    context("a held line") {
        test("waits while interrupts are masked, and the CPU keeps running") {
            val h = harness()
            h.setInterruptDisable(true)

            h.cpu.irqLine = true
            h.executeN(2, 0xA9, 0x42, 0xEA) // LDA #$42, NOP

            h.a shouldBe 0x42
            h.pc shouldBe 0x8002
        }

        test("is serviced as soon as interrupts are enabled") {
            val h = harness()
            h.setInterruptDisable(true)
            h.writeMem(handler, 0xA9) // LDA #$42
            h.writeMem(handler + 1, 0x42)

            h.cpu.irqLine = true
            h.executeN(2, 0x58, 0xEA) // CLI, then the instruction the interrupt replaces

            h.a shouldBe 0x42
            h.pc shouldBe handler + 1
        }

        test("is serviced again after RTI for as long as it stays asserted") {
            val h = harness()
            h.setInterruptDisable(false)
            h.writeMem(handler, 0xE8) // INX
            h.writeMem(handler + 1, 0x40) // RTI

            h.cpu.irqLine = true
            // Enter, INX, RTI — then enter again, INX, RTI: the line was never released.
            h.executeN(4, 0xEA)

            h.x shouldBe 2
        }

        test("stops interrupting once it is released") {
            val h = harness()
            h.setInterruptDisable(false)
            h.writeMem(handler, 0xE8) // INX
            h.writeMem(handler + 1, 0x40) // RTI

            h.cpu.irqLine = true
            h.execute(0xEA, 0xEA, 0xEA) // enters the handler and runs INX
            h.cpu.irqLine = false
            repeat(3) { h.cpu.step() } // RTI, then back in the program

            h.x shouldBe 1
            h.pc shouldBe 0x8001
        }

        test("is released by a reset") {
            val h = harness()
            h.cpu.irqLine = true

            h.cpu.reset()

            h.cpu.irqLine shouldBe false
        }
    }
})
