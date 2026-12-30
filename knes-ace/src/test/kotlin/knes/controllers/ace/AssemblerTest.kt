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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

private fun assemble(source: String, vararg values: Pair<String, Int>): String =
    Assembler(values = mapOf(*values)).assemble(source.trimIndent(), 0x200, 0x240)
        .dropLastWhile { it.toInt() == 0 }.joinToString(" ") { "%02X".format(it) }

private fun mistake(source: String): String = shouldThrow<AssemblyException> { assemble(source) }.message!!

class AssemblerTest : FunSpec({

    test("every way to name an operand") {
        assemble(
            """
            zp = ${'$'}10
            lda #zp+1          ; a comment
            lda zp
            lda zp,x
            ldx zp,y
            lda ${'$'}1234
            lda ${'$'}1234,X
            lda ${'$'}1234, y
            lda (zp,x)
            lda (zp),y
            sta zp,y           ; only the long form exists
            asl a
            lsr
            jmp (${'$'}1234)
            """
        ) shouldBe "A9 11 A5 10 B5 10 B6 10 AD 34 12 BD 34 12 B9 34 12 A1 10 B1 10 99 10 00 0A 4A 6C 34 12"
    }

    test("labels work in both directions, and a name not known yet takes the long form") {
        assemble(
            """
            back:  dex
                   bne back
                   beq on
                   jmp on
            on:    lda later
            later = 5
            """
        ) shouldBe "CA D0 FD F0 03 4C 08 02 AD 05"
    }

    test("low and high bytes, numbers, text and words") {
        assemble(
            """
            .byte <${'$'}1234, >${'$'}1234, %101, 10, 5-1
            .word ${'$'}ABCD
            .text "A-1 ;!"
            """
        ) shouldBe "34 12 05 0A 04 CD AB 0A 28 01 24 24 2B"
    }

    test("a phase runs somewhere else than it is stored") {
        assemble(
            """
            nop
            .phase ${'$'}0160
            here: jmp here
            .dephase
            after: jmp after
            """
        ) shouldBe "EA 4C 60 01 4C 04 02"
    }

    test("the caller can name a value") {
        assemble("lda #WORLD", "WORLD" to 35) shouldBe "A9 23"
    }

    test("a mistake is reported with its line") {
        mistake("nop\nlda nowhere") shouldContain "source:2: unknown name"
        mistake("lad #1") shouldContain "no such instruction"
        mistake("lda #256") shouldContain "does not fit"
        mistake("sta #1") shouldContain "no such form"
        mistake("x: nop\nx: nop") shouldContain "defined twice"
        mistake(".org \$0300\nnop") shouldContain "outside"
        mistake("nop\n.org \$0200\nnop") shouldContain "overlaps"
        mistake(".reserve \$0202,2\nnop\nnop\nnop") shouldContain "source:4: runs into the memory that source keeps"
        mistake("nop\n.reserve \$0200,1") shouldContain "overlaps"
        mistake("beq far\n.org \$0290\nfar:") shouldContain "too far"
    }
})
