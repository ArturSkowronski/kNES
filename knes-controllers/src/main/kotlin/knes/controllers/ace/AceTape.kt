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

import knes.controllers.InputMovie

/**
 * The controller input that makes Super Mario Bros. run a program of ours, from the Start
 * button on the title screen to the last byte.
 *
 * 1. The route plays through World 1-1 into 1-2 and overflows the game's picture buffer.
 *    From then on the game runs the bytes at `$06FC` once a frame, and that is where it
 *    keeps the two controllers: pad one is an opcode, pad two its operand.
 * 2. [receiver] types a 13-byte program that way, one instruction a frame. It takes one
 *    byte for each read of the pads, with no wait for the next frame.
 * 3. [loader] goes through that receiver, into the zero page. It fills `$0200-$07FF`,
 *    two bytes a read, and jumps to `$0201`.
 */
object AceTape {
    const val PROGRAM_START = 0x0200
    const val PROGRAM_END = 0x0800

    /** Where the loader jumps to. Not [PROGRAM_START]: it could not hold that address's zero byte. */
    const val ENTRY = PROGRAM_START + 1

    /** How many entries the route takes: up to here Mario plays, after it we type. */
    val glitchAt: Int get() = route.size / 2

    /** From mario-3416.fm2 of ratnes, see route.txt. Two bytes a frame, the first of them presses Start. */
    private val route: ByteArray by lazy { resource("route.r08").readBytes() }

    // The registers as the glitch leaves them, which is what there is to build bytes from.
    private const val A = 0x06
    private const val X = 0xFF
    private const val Y = 0x0E
    private const val INC = 0xEE
    private const val JMP = 0x4C

    /** CMP $000A, which does nothing we would notice. */
    private val IDLE = 0xCD to 0x0A

    /** No buttons that matter: Start and Select are up, and as a receiver entry it writes over itself harmlessly. */
    private val GAP = 0xC0 to 0xC0

    internal const val RECEIVER = 0x81
    private const val ZERO_PAGE_PROGRAM = 0x8E

    internal val receiverCode: List<Int> by lazy { assemble("receiver.asm", RECEIVER, ZERO_PAGE_PROGRAM) }

    /** The entry that jumps to the receiver: by then all of it must be there. */
    internal val receiverReadyAt: Int by lazy { glitchAt + receiver().size - 1 }

    /** @param more what [program] reads from the pads itself once it runs. */
    fun of(program: ByteArray, more: ByteArray = ByteArray(0)): InputMovie {
        require(program.size == PROGRAM_END - PROGRAM_START) { "a program is ${PROGRAM_END - PROGRAM_START} bytes" }
        return routeThen(receiver() + loader(), program + more)
    }

    /** @param said two bytes for each time the receiver, and whatever it has loaded, reads the pads. */
    internal fun ofReceived(said: ByteArray): InputMovie = routeThen(receiver(), said)

    /** The route, then [typed] and then [rest]. */
    internal fun routeThen(typed: List<Pair<Int, Int>>, rest: ByteArray = ByteArray(0)): InputMovie =
        InputMovie.r08(route + typed.flatMap { (one, two) -> listOf(one.toByte(), two.toByte()) } + rest)

    /** Whether this is the entry after which the receiver listens. */
    internal fun startsReceiver(one: Int, two: Int) = one == JMP && two == RECEIVER

    internal fun resource(name: String) =
        checkNotNull(AceTape::class.java.getResource("/ace/$name")) { "ace/$name is missing" }

    private fun assemble(name: String, origin: Int, end: Int) =
        Assembler().assemble(resource(name).readText(), origin, end).map { it.toInt() and 0xFF }

    /** One instruction a frame, each of them storing or shifting towards a byte of the receiver. */
    private fun receiver(): List<Pair<Int, Int>> {
        val todo = receiverCode
            .mapIndexed { i, byte -> RECEIVER + i to ArrayDeque(stepsTo(byte)) }.toMap()
        val out = mutableListOf(IDLE)
        while (todo.values.any { it.isNotEmpty() }) {
            // INC's opcode has the Select bit, which the game drops when it is held for two frames.
            val cell = todo.keys.filter { todo.getValue(it).isNotEmpty() }
                .sortedByDescending { todo.getValue(it).size }
                .firstOrNull { !(out.last().first == INC && todo.getValue(it).first() == INC) }
            out += if (cell == null) IDLE else todo.getValue(cell).removeFirst() to cell
        }
        if (out.last().first == INC) out += IDLE
        return out + (JMP to RECEIVER)
    }

    /** The fewest instructions that leave [target] in a cell: store a register, then shift and step it. */
    private fun stepsTo(target: Int): List<Int> {
        val queue = ArrayDeque(listOf(A to listOf(0x8D), X to listOf(0x8E), Y to listOf(0x8C)))
        val seen = HashSet<Int>()
        while (true) {
            val (value, steps) = queue.removeFirst()
            if (value == target) return steps
            if (!seen.add(value)) continue
            queue += (value shl 1 and 0xFF) to steps + 0x0E
            queue += (value shr 1) to steps + 0x4E
            queue += (value - 1 and 0xFF) to steps + 0xCE
            queue += (value + 1 and 0xFF) to steps + INC
        }
    }

    /** Pad one is the byte, pad two how far after [ZERO_PAGE_PROGRAM] it goes. A zero ends it. */
    private fun loader(): List<Pair<Int, Int>> {
        val code = assemble("loader.asm", ZERO_PAGE_PROGRAM, 0x100).dropLastWhile { it == 0 }
        check(0 !in code) { "the receiver stops at a zero byte" }
        val out = mutableListOf<Pair<Int, Int>>()
        var last = JMP to RECEIVER
        code.forEachIndexed { offset, byte ->
            val entry = byte to offset
            // Start and Select held over two reads are dropped, on either pad.
            if ((last.first and entry.first or (last.second and entry.second)) and 0x30 != 0) out += GAP
            out += entry
            last = entry
        }
        return out + GAP + (0x00 to 0xC0)
    }
}
