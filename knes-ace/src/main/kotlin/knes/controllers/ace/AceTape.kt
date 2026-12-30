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
 * 2. A [Receiver] of 13 bytes is typed in that way, one instruction a frame. It takes one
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
    private val route: ByteArray by lazy { resource("route.r08") }

    // The registers as the glitch leaves them, which is what there is to build bytes from.
    private const val A = 0x06
    private const val X = 0xFF
    private const val Y = 0x0E
    private const val INC = 0xEE
    private const val JMP = 0x4C
    private const val START_AND_SELECT = 0x30

    /** CMP $000A, which does nothing we would notice. */
    private val IDLE = 0xCD to 0x0A

    /** No buttons that matter: Start and Select are up, and as a receiver entry it writes over itself harmlessly. */
    private val GAP = 0xC0 to 0xC0

    /** A little program that is typed in at [at], in the zero page, and takes over the pads there. */
    internal class Receiver(val at: Int, end: Int, source: String) {
        val code: List<Int> by lazy { assemble(source, at, end) }

        /** One instruction a frame, and at the end the jump to it. */
        val typed: List<Pair<Int, Int>> by lazy { type(code, at) }

        /** The entry of our tape that jumps to it: by then all of it must be there. */
        val readyAt: Int by lazy { glitchAt + typed.size - 1 }
    }

    private const val ZERO_PAGE_PROGRAM = 0x8E

    internal val ours = Receiver(0x81, ZERO_PAGE_PROGRAM, "receiver.asm")

    /** Those that the tapes of December 2026 are made for. */
    internal val receivers = listOf(ours, Receiver(0x40, 0x50, "receiver-40.asm"), Receiver(0x80, 0xA0, "receiver-80.asm"))

    /** @param more what [program] reads from the pads itself once it runs. */
    fun of(program: ByteArray, more: ByteArray = ByteArray(0)): InputMovie {
        require(program.size == PROGRAM_END - PROGRAM_START) { "a program is ${PROGRAM_END - PROGRAM_START} bytes" }
        return routeThen(ours.typed + loader(), program + more)
    }

    /** The route, then [typed] and then [rest]. */
    internal fun routeThen(typed: List<Pair<Int, Int>>, rest: ByteArray = ByteArray(0)): InputMovie =
        InputMovie.r08(route + typed.flatMap { (one, two) -> listOf(one.toByte(), two.toByte()) } + rest)

    /** Where [movie] jumps to [receiver] after typing it in, or null. */
    internal fun jumpTo(receiver: Receiver, movie: InputMovie): Int? = (receiver.code.size until movie.length).firstOrNull { at ->
        movie.first(at) == JMP && movie.second(at) == receiver.at &&
            // Typed in the entries just before, in whatever order.
            (at - receiver.code.size until at).count { movie.second(it) - receiver.at in receiver.code.indices } > receiver.code.size / 2
    }

    /** By a stream, because that is all a browser has. */
    internal fun resource(name: String): ByteArray =
        checkNotNull(AceTape::class.java.classLoader.getResourceAsStream("ace/$name")) { "ace/$name is missing" }
            .use { it.readBytes() }

    internal fun source(name: String): String = resource(name).decodeToString()

    private fun assemble(name: String, origin: Int, end: Int) =
        Assembler().assemble(source(name), origin, end).map { it.toInt() and 0xFF }

    /** One instruction a frame, each of them storing or shifting towards a byte of [code]. */
    private fun type(code: List<Int>, at: Int): List<Pair<Int, Int>> {
        val todo = code.mapIndexed { i, byte -> at + i to ArrayDeque(stepsTo(byte)) }.toMap()
        val out = mutableListOf(IDLE)
        while (todo.values.any { it.isNotEmpty() }) {
            val cell = todo.keys.filter { todo.getValue(it).isNotEmpty() }
                .sortedByDescending { todo.getValue(it).size }
                .firstOrNull { !isDropped(out.last(), todo.getValue(it).first() to it) }
            out += if (cell == null) IDLE else todo.getValue(cell).removeFirst() to cell
        }
        if (isDropped(out.last(), JMP to at)) out += IDLE
        return out + (JMP to at)
    }

    /** The game drops Start and Select, on either pad, when they are held over two reads. */
    private fun isDropped(last: Pair<Int, Int>, next: Pair<Int, Int>) =
        (last.first and next.first or (last.second and next.second)) and START_AND_SELECT != 0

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
        var last = JMP to ours.at
        code.forEachIndexed { offset, byte ->
            val entry = byte to offset
            if (isDropped(last, entry)) out += GAP
            out += entry
            last = entry
        }
        return out + GAP + (0x00 to 0xC0)
    }
}
