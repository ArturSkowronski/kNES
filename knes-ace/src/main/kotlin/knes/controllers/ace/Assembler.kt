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

/** A mistake in a payload's source, with the line it is on. */
class AssemblyException(message: String) : IllegalArgumentException(message)

/**
 * A small two-pass 6502 assembler, so that a payload can be read and changed as a text
 * file instead of being a blob.
 *
 * It knows the official instructions, `label:`, `name = value`, `.org`, `.byte`, `.word`,
 * `.text "..."` in the game's own tiles, `.data name` for bytes given by the caller,
 * `.include "file"`, and `.phase address` ... `.dephase` for code that is copied somewhere
 * else before it runs. `.reserve address,length` keeps a part of the memory for what the program
 * writes there itself. The caller can name some values as well. Values are `$hex`, `%binary`, decimal, names and `*`, joined with
 * `+` and `-`; a leading `<` or `>` takes the low or high byte of the whole.
 */
class Assembler(
    private val include: (String) -> String = { throw AssemblyException("no file $it") },
    private val data: Map<String, ByteArray> = emptyMap(),
    private val values: Map<String, Int> = emptyMap()
) {
    private class Line(val where: String, val text: String)

    private val symbols = HashMap<String, Int>()
    private val shortForms = ArrayList<Boolean>()

    /** Which of the bytes the last [assemble] made were asked for or reserved, and are not just left at zero. */
    var written = BooleanArray(0)
        private set

    /** The names of the last [assemble], with their values. */
    val names: Map<String, Int> get() = symbols

    /** Assembles [source] into the bytes from [origin] up to [end]; what nothing is put into stays zero. */
    fun assemble(source: String, origin: Int, end: Int): ByteArray {
        symbols.clear()
        symbols += values
        shortForms.clear()
        val lines = expand("source", source)
        pass(lines, origin, end, final = false)
        return pass(lines, origin, end, final = true)
    }

    private fun expand(name: String, source: String): List<Line> = source.lines().flatMapIndexed { i, raw ->
        val text = withoutComment(raw).trim()
        if (text.startsWith(".include")) {
            val file = text.removePrefix(".include").trim().trim('"')
            expand(file, include(file))
        } else {
            listOf(Line("$name:${i + 1}", text))
        }
    }

    private fun withoutComment(line: String): String {
        var quoted = false
        line.forEachIndexed { i, c ->
            if (c == '"') quoted = !quoted
            if (c == ';' && !quoted) return line.substring(0, i)
        }
        return line
    }

    private fun pass(lines: List<Line>, origin: Int, end: Int, final: Boolean): ByteArray {
        val out = ByteArray(end - origin)
        val written = BooleanArray(out.size).also { this.written = it }
        val keepers = arrayOfNulls<String>(out.size) // the file that reserved it
        var at = origin // where the bytes go
        var shift = 0 // what .phase adds to that to get where they run
        var instruction = 0

        for (line in lines) {
            fun fail(why: String): Nothing = throw AssemblyException("${line.where}: $why: ${line.text}")

            fun value(expression: String): Int? = try {
                evaluate(expression, at + shift)
            } catch (e: NumberFormatException) {
                fail("not a number")
            }

            fun known(expression: String): Int = value(expression) ?: if (final) fail("unknown name") else 0

            fun emit(byte: Int) {
                val i = at++ - origin
                if (i !in out.indices) fail("outside the program's memory")
                keepers[i]?.let { fail("runs into the memory that $it keeps for itself") }
                if (written[i]) fail("overlaps what is already there")
                written[i] = true
                out[i] = byte.toByte()
            }

            var text = line.text
            LABEL.find(text)?.let {
                val name = it.groupValues[1]
                if (!final && symbols.put(name, at + shift) != null) fail("defined twice")
                text = text.substring(it.range.last + 1).trim()
            }
            if (text.isEmpty()) continue

            val assignment = ASSIGNMENT.find(text)
            if (assignment != null) {
                val value = value(assignment.groupValues[2]) ?: fail("must be known by now")
                if (!final && symbols.put(assignment.groupValues[1], value) != null) fail("defined twice")
                continue
            }

            val word = text.substringBefore(' ').lowercase()
            val rest = text.substring(word.length).trim()
            when (word) {
                ".org" -> { at = known(rest); shift = 0 }
                ".reserve" -> {
                    val (from, length) = rest.split(',').map { known(it) }.takeIf { it.size == 2 } ?: fail("needs an address and a length")
                    for (i in from - origin until from - origin + length) {
                        if (i !in out.indices) fail("outside the program's memory")
                        if (written[i]) fail("overlaps what is already there")
                        written[i] = true
                        keepers[i] = line.where.substringBefore(':')
                    }
                }
                ".phase" -> shift = known(rest) - at
                ".dephase" -> shift = 0
                ".byte" -> rest.split(',').forEach { emit(byte(known(it), ::fail)) }
                ".word" -> rest.split(',').forEach { val v = known(it); emit(v and 0xFF); emit(v shr 8) }
                ".text" -> Tiles.of(rest.trim('"')).forEach { emit(it.toInt()) }
                ".data" -> (data[rest] ?: fail("no such data")).forEach { emit(it.toInt()) }
                else -> {
                    val forms = OPCODES[word] ?: fail("no such instruction")
                    if ("rel" in forms) {
                        val distance = known(rest) - (at + shift + 2)
                        if (final && distance !in -128..127) fail("too far for a branch, $distance bytes when -128 to 127 is all there is")
                        emit(forms.getValue("rel")); emit(distance)
                        continue
                    }
                    val (mode, operand) = mode(rest)
                    if (mode == "") {
                        emit(forms[""] ?: fail("needs an operand"))
                        continue
                    }
                    if (mode == "#" || mode == "(,x)" || mode == "(),y") {
                        emit(forms[mode] ?: fail("no such form"))
                        emit(byte(known(operand), ::fail))
                        continue
                    }
                    val value = value(operand)
                    // Both passes must agree on the length, so the first one decides.
                    if (!final) shortForms += "z$mode" in forms && value != null && value in 0..0xFF
                    if (shortForms[instruction++]) {
                        emit(forms.getValue("z$mode")); emit(known(operand))
                    } else {
                        val v = known(operand)
                        emit(forms[mode] ?: fail("no such form")); emit(v and 0xFF); emit(v shr 8 and 0xFF)
                    }
                }
            }
        }
        return out
    }

    private fun byte(value: Int, fail: (String) -> Nothing): Int =
        if (value in -128..0xFF) value and 0xFF else fail("does not fit in a byte")

    /** The addressing mode of an operand, named by what surrounds the value, and the value. */
    private fun mode(operand: String): Pair<String, String> {
        val o = tight(operand)
        val l = o.lowercase()
        return when {
            o.isEmpty() || l == "a" -> "" to ""
            o[0] == '#' -> "#" to o.drop(1)
            o[0] == '(' && l.endsWith(",x)") -> "(,x)" to o.drop(1).dropLast(3)
            o[0] == '(' && l.endsWith("),y") -> "(),y" to o.drop(1).dropLast(3)
            o[0] == '(' && o.endsWith(")") -> "()" to o.drop(1).dropLast(1)
            l.endsWith(",x") -> ",x" to o.dropLast(2)
            l.endsWith(",y") -> ",y" to o.dropLast(2)
            else -> "abs" to o
        }
    }

    /** Without the spaces that mean nothing. One between two values is a mistake, and stays. */
    private fun tight(text: String) = text.trim().replace(SPACED, "$1")

    private fun evaluate(expression: String, here: Int): Int? {
        val e = tight(expression)
        if (e.startsWith("<")) return evaluate(e.drop(1), here)?.and(0xFF)
        if (e.startsWith(">")) return evaluate(e.drop(1), here)?.shr(8)?.and(0xFF)
        val terms = TERM.findAll(e).toList()
        if (terms.isEmpty() || terms.sumOf { it.value.length } != e.length) throw NumberFormatException(expression)
        var total = 0
        for (term in terms) {
            val (sign, name) = term.destructured
            val value = when {
                name == "*" -> here
                name.startsWith("$") -> name.drop(1).toInt(16)
                name.startsWith("%") -> name.drop(1).toInt(2)
                name[0].isDigit() -> name.toInt()
                else -> symbols[name] ?: return null
            }
            total += if (sign == "-") -value else value
        }
        return total
    }

    private companion object {
        val LABEL = Regex("""^([A-Za-z_]\w*):""")
        val ASSIGNMENT = Regex("""^([A-Za-z_]\w*)\s*=\s*(.+)$""")
        val SPACED = Regex("""\s*([^\w\s$%])\s*""")
        val TERM = Regex("""([+-]?)([^+-]+)""")

        val OPCODES: Map<String, Map<String, Int>> = buildMap {
            fun op(name: String, vararg forms: Pair<String, Int>) = put(name, mapOf(*forms))

            // The eight that share one layout.
            listOf("ora", "and", "eor", "adc", "sta", "lda", "cmp", "sbc").forEachIndexed { i, name ->
                val base = i * 0x20
                val forms = mutableMapOf(
                    "(,x)" to base + 0x01, "zabs" to base + 0x05, "#" to base + 0x09, "abs" to base + 0x0D,
                    "(),y" to base + 0x11, "z,x" to base + 0x15, ",y" to base + 0x19, ",x" to base + 0x1D
                )
                if (name == "sta") forms -= "#"
                put(name, forms)
            }
            listOf("asl", "rol", "lsr", "ror").forEachIndexed { i, name ->
                val base = i * 0x20
                op(name, "" to base + 0x0A, "zabs" to base + 0x06, "abs" to base + 0x0E, "z,x" to base + 0x16, ",x" to base + 0x1E)
            }
            op("inc", "zabs" to 0xE6, "abs" to 0xEE, "z,x" to 0xF6, ",x" to 0xFE)
            op("dec", "zabs" to 0xC6, "abs" to 0xCE, "z,x" to 0xD6, ",x" to 0xDE)
            op("ldx", "#" to 0xA2, "zabs" to 0xA6, "abs" to 0xAE, "z,y" to 0xB6, ",y" to 0xBE)
            op("ldy", "#" to 0xA0, "zabs" to 0xA4, "abs" to 0xAC, "z,x" to 0xB4, ",x" to 0xBC)
            op("stx", "zabs" to 0x86, "abs" to 0x8E, "z,y" to 0x96)
            op("sty", "zabs" to 0x84, "abs" to 0x8C, "z,x" to 0x94)
            op("cpx", "#" to 0xE0, "zabs" to 0xE4, "abs" to 0xEC)
            op("cpy", "#" to 0xC0, "zabs" to 0xC4, "abs" to 0xCC)
            op("bit", "zabs" to 0x24, "abs" to 0x2C)
            op("jmp", "abs" to 0x4C, "()" to 0x6C)
            op("jsr", "abs" to 0x20)
            for ((name, code) in listOf(
                "bpl" to 0x10, "bmi" to 0x30, "bvc" to 0x50, "bvs" to 0x70,
                "bcc" to 0x90, "bcs" to 0xB0, "bne" to 0xD0, "beq" to 0xF0
            )) op(name, "rel" to code)
            for ((name, code) in listOf(
                "brk" to 0x00, "php" to 0x08, "clc" to 0x18, "plp" to 0x28, "sec" to 0x38, "rti" to 0x40,
                "pha" to 0x48, "cli" to 0x58, "rts" to 0x60, "pla" to 0x68, "sei" to 0x78, "dey" to 0x88,
                "txa" to 0x8A, "tya" to 0x98, "txs" to 0x9A, "tay" to 0xA8, "tax" to 0xAA, "clv" to 0xB8,
                "tsx" to 0xBA, "iny" to 0xC8, "dex" to 0xCA, "cld" to 0xD8, "inx" to 0xE8, "nop" to 0xEA, "sed" to 0xF8
            )) op(name, "" to code)
        }
    }
}

/** The letters Super Mario Bros. has in its background tiles. */
object Tiles {
    private const val BLANK = 0x24
    private val MARKS = mapOf(' ' to BLANK, '-' to 0x28, '*' to 0x29, '!' to 0x2B, '.' to 0xAF)

    private val LETTERS = (('0'..'9') + ('A'..'Z') + MARKS.keys).associateBy { tile(it)!! }

    fun has(c: Char): Boolean = tile(c) != null

    /** What [tile] says, or null if it is a picture. */
    fun letter(tile: Int): Char? = LETTERS[tile]

    fun of(text: String): ByteArray = ByteArray(text.length) { (tile(text[it]) ?: BLANK).toByte() }

    private fun tile(c: Char): Int? = when (val u = c.uppercaseChar()) {
        in '0'..'9' -> u - '0'
        in 'A'..'Z' -> u - 'A' + 10
        else -> MARKS[u]
    }
}
