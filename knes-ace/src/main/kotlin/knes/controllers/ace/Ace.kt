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
import knes.controllers.MovieFormatException
import java.io.File

/**
 * Something to do to Super Mario Bros. once it runs our code.
 *
 * @property takesText whether it shows a line the player has typed.
 * @property takesHours whether fast forward should go on once it runs.
 */
abstract class Ace internal constructor(
    val title: String,
    val summary: String,
    val takesText: Boolean = false,
    val takesHours: Boolean = false
) {

    /**
     * What to press for it.
     *
     * @property checkAt the entry by which it shows whether the glitch happened.
     * @property happened tells that from the console's memory.
     */
    internal class Tape(val movie: InputMovie, val checkAt: Int, val happened: (ram: (Int) -> Int) -> Boolean)

    /** @param rom reads the game, for what depends on the dump. */
    internal abstract fun tape(text: String, rom: (Int) -> Int): Tape

    /** What will be pressed, near enough to show it to people when there is no game for [rom] to read. */
    fun preview(text: String, rom: (Int) -> Int = { 0 }): InputMovie = tape(text, rom).movie

    companion object {
        const val DEFAULT_TEXT = "HELLO FROM KNES!"
        const val LONGEST_TEXT = 28

        /** [text] in what the game has letters for. */
        fun clean(text: String): String = text.uppercase().filter(Tiles::has).take(LONGEST_TEXT)

        /**
         * Worlds past the eighth that Mario can walk or swim into, of each kind one or two.
         * In others he is stuck, or the game hangs; 9-1 (8 here) crashes a little way in.
         */
        internal val LOST_WORLDS = listOf(10, 16, 18, 19, 20, 22, 25, 26, 29, 32, 40, 50, 60, 80)

        val ALL: List<Ace> = listOf(
            RecordAce,
            MarioGptAce,
            LearnAce,
            ProgramAce("World -1", "The Minus World. No wall trick is necessary.", "world.asm", worlds = listOf(35)),
            ProgramAce("Lost worlds", "World J, Q, U and others. You get a different one each time.", "world.asm", worlds = LOST_WORLDS),
            ProgramAce("Swim in the sky", "World 1-1 is under water. Tap A to swim.", "swim.asm"),
            ProgramAce("Moon Mario", "Hold A. Mario continues to rise.", "moon.asm"),
            ProgramAce("Bowser Street", "World 1-1. Every enemy is Bowser.", "bowser.asm"),
            ProgramAce("Hammer time", "World 1-1. Every enemy is a Hammer Bro.", "hammer.asm"),
            ProgramAce("Straight to the Princess", "The end of World 8-4. The fight is already won.", "princess.asm"),
            ProgramAce("Your words", "The screen shows your text.", "text.asm", takesText = true),
            ProgramAce("Mario Snake", "Snake. Press Start to play again.", "snake.asm"),
            ProgramAce("Mario Pong", "Press Up and Down. Seven points win. A second player can control Luigi.", "pong.asm"),
            ProgramAce("Mario Minesweeper", "A opens a square. B marks it. The first square is safe.", "mines.asm")
        )
    }
}

/** One that goes in through a receiver, so whether that got there says it all. */
abstract class LoadedAce internal constructor(
    title: String,
    summary: String,
    takesText: Boolean = false,
    takesHours: Boolean = false
) : Ace(title, summary, takesText, takesHours) {

    internal open val receiver get() = AceTape.ours

    internal abstract fun movie(text: String, rom: (Int) -> Int): InputMovie

    final override fun tape(text: String, rom: (Int) -> Int) = Tape(movie(text, rom), receiver.readyAt) { ram ->
        receiver.code.withIndex().all { (i, byte) -> ram(receiver.at + i) == byte }
    }
}

private fun assemble(source: String, values: Map<String, Int>, data: Map<String, ByteArray> = emptyMap()): ByteArray =
    Assembler(include = { AceTape.source(it) }, data, values)
        .assemble(AceTape.source(source), AceTape.PROGRAM_START, AceTape.PROGRAM_END)

/**
 * A program of ours.
 *
 * @property source the program, a file among this one's resources.
 * @property worlds what the program's WORLD can be; one of them is picked each time.
 */
class ProgramAce internal constructor(
    title: String,
    summary: String,
    private val source: String,
    private val worlds: List<Int> = emptyList(),
    takesText: Boolean = false
) : LoadedAce(title, summary, takesText) {

    /** The bytes for `$0200-$07FF`. */
    fun program(text: String = "", pick: (List<Int>) -> Int = { it.random() }): ByteArray = assemble(
        source,
        values = if (worlds.isEmpty()) emptyMap() else mapOf("WORLD" to pick(worlds)),
        data = if (takesText) mapOf("TEXT" to Tiles.of(clean(text).ifBlank { DEFAULT_TEXT })) else emptyMap()
    )

    /** The program as somebody can read it, change it and give it to [CodeAce]. */
    fun listing(text: String = ""): String {
        val named = if (worlds.isEmpty()) "" else "WORLD = ${worlds.random()}\n"
        val words = clean(text).ifBlank { DEFAULT_TEXT }
        return named + AceTape.source(source).replace(".data TEXT", ".text \"$words\"")
    }

    override fun movie(text: String, rom: (Int) -> Int) = AceTape.of(program(text))
}

/** A program somebody has just written, in the language of [Assembler]. */
class CodeAce private constructor(
    private val program: ByteArray,
    /** Which bytes of the console's memory it takes, from [AceTape.PROGRAM_START]. */
    val used: BooleanArray,
    /** What its labels and names stand for. */
    val names: Map<String, Int>
) : LoadedAce("Your own code", "") {

    override fun movie(text: String, rom: (Int) -> Int) = AceTape.of(program)

    companion object {
        /** What a program can `.include`. */
        val INCLUDES = listOf("game.inc", "console.inc", "screen.inc", "kit.inc", "enemies.inc")

        /** A small whole game with `kit.inc`, to start another one from. */
        val STARTER: String get() = AceTape.source("catch.asm")

        fun include(name: String): String =
            if (name in INCLUDES) AceTape.source(name) else throw AssemblyException("there is no $name to include")

        /** @throws AssemblyException with the line that is wrong. */
        fun of(source: String): CodeAce {
            val assembler = Assembler(::include)
            val program = assembler.assemble(source, AceTape.PROGRAM_START, AceTape.PROGRAM_END)
            if (program[AceTape.ENTRY - AceTape.PROGRAM_START] == 0.toByte()) {
                throw AssemblyException("nothing at \$0201, where a program starts: include game.inc, or begin with .org \$0201")
            }
            return CodeAce(program, assembler.written, assembler.names.toMap())
        }
    }
}

/**
 * The rest of the run our route is from: a few instructions, and the game is over.
 *
 * It builds an address in the zero page and jumps into the title menu, which starts a
 * world, and then again to where the game goes on to its next mode, the ending. (The
 * operand's high byte does not come from the pads, and is 0.)
 */
private object RecordAce : Ace("The 57-second ending", "The record of December 2026, by Mikola Lysenko.") {
    private const val MODE = 0x0770
    private const val VICTORY = 2
    private const val WORLD = 0x075F
    private const val EIGHTH = 7

    // ASL $8C, ASL $8D, INC $87, ASL $1D, JMP ($008C): $82A0
    private val TO_THE_MENU = listOf(0x0E to 0x8C, 0x0E to 0x8D, 0xEE to 0x87, 0x0E to 0x1D, 0x6C to 0x8C)

    // STY, INC and three ASLs of $8C, INC $8D twice, JMP ($008C): $8478, INC $075F
    private val A_WORLD_FURTHER = listOf(
        0x8C to 0x8C, 0xEE to 0x8C, 0x0E to 0x8C, 0xEE to 0x8D, 0x0E to 0x8C, 0xEE to 0x8D, 0x0E to 0x8C, 0x6C to 0x8C
    )

    // ASL $86, JMP ($0086): $82EE
    private val TO_THE_END = listOf(0x0E to 0x86, 0x6C to 0x86)

    /** There are dumps with another menu, and there it starts World 7, where the princess is in another castle. */
    private val OTHER_MENU = listOf(0x3E, 0x01, 0xEA)

    /** Reads of the pads to give the game before looking at what it did. */
    private const val PATIENCE = 30

    override fun tape(text: String, rom: (Int) -> Int): Tape {
        val startsSeventh = OTHER_MENU.withIndex().all { (i, byte) -> rom(0x82A0 + i) == byte }
        val typed = TO_THE_MENU + (if (startsSeventh) A_WORLD_FURTHER else emptyList()) + TO_THE_END
        val movie = AceTape.routeThen(typed + List(PATIENCE) { 0 to 0 })
        return Tape(movie, movie.length - 1) { ram -> ram(MODE) == VICTORY && ram(WORLD) == EIGHTH }
    }
}

/** Mario-GPT by logitsml, see mario-gpt.txt. It brings a loader of its own, which ours starts. */
private object MarioGptAce : LoadedAce("Mario-GPT", "An AI in 2 KB. Arrows and A type, Select is a space, Start asks. Try PEACH.") {
    private const val ITS_LOADER = 0x0600
    private const val ITS_LOADER_SIZE = 0x200

    override fun movie(text: String, rom: (Int) -> Int): InputMovie {
        val all = AceTape.resource("mario-gpt.bin")
        val program = ByteArray(AceTape.PROGRAM_END - AceTape.PROGRAM_START)
        byteArrayOf(0x4C, 0x00, (ITS_LOADER shr 8).toByte()).copyInto(program, AceTape.ENTRY - AceTape.PROGRAM_START)
        all.copyInto(program, ITS_LOADER - AceTape.PROGRAM_START, 0, ITS_LOADER_SIZE)
        return AceTape.of(program, all.copyOfRange(ITS_LOADER_SIZE, all.size))
    }
}

/**
 * Mario learns World 1-1 by himself: smb1-ace-rl by paapa-kusi, see learn.txt.
 *
 * The game looks up what to do in a table of four and does not check the number, so with
 * the right one it finds the agent in RAM instead. Which one that is depends on the dump.
 */
private object LearnAce : LoadedAce(
    "Mario learns", "He knows nothing and plays 1-1 until he does. COINS counts his tries.", takesHours = true
) {
    private const val TABLE = 0x8218

    /** Where the agent has an entrance, in learn-agent.inc. */
    private val ENTRANCES = listOf(0x076B, 0x0766)

    /** The number in the original's dump. */
    private const val USUAL = 0x46

    override fun movie(text: String, rom: (Int) -> Int): InputMovie {
        fun leadsTo(mode: Int) = rom(TABLE + 2 * mode) or (rom(TABLE + 2 * mode + 1) shl 8)
        val mode = (listOf(USUAL) + (4..0x7F)).firstOrNull { leadsTo(it) in ENTRANCES } ?: USUAL
        return AceTape.of(program(mode))
    }

    private fun program(mode: Int) = assemble("learn.asm", mapOf("OPERMODE" to mode))
}

/**
 * Somebody else's tape, made for another route to the same glitch.
 *
 * What such a tape types in first is one of three receivers that we know. We type the same
 * one after our route, and then what the tape has for it.
 */
class FileAce private constructor(
    title: String,
    override val receiver: AceTape.Receiver,
    private val said: ByteArray
) : LoadedAce(title, "") {

    override fun movie(text: String, rom: (Int) -> Int) = AceTape.routeThen(receiver.typed, said)

    companion object {
        /** @throws MovieFormatException when there is nothing in [file] for a receiver. */
        fun read(file: File): FileAce = of(file.name, InputMovie.read(file))

        /** The same for a [movie] that is in memory already, with the name to show for it. */
        fun of(name: String, movie: InputMovie): FileAce {
            val (receiver, jump) = AceTape.receivers.firstNotNullOfOrNull { r -> AceTape.jumpTo(r, movie)?.let { r to it } }
                ?.takeIf { (_, jump) -> movie.clock == InputMovie.Clock.STROBE && jump < movie.length - 1 }
                ?: throw MovieFormatException("$name is not a tape that loads in a way we know")
            val said = ByteArray(2 * (movie.length - jump - 1)) {
                val at = jump + 1 + it / 2
                (if (it % 2 == 0) movie.first(at) else movie.second(at)).toByte()
            }
            return FileAce(name, receiver, said)
        }
    }
}
