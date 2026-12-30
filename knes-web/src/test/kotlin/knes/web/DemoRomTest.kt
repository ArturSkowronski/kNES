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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import knes.controllers.ace.Assembler
import java.io.File

class DemoRomTest : FunSpec({

    for (name in listOf("demo", "hack")) test("the $name cartridge is what its source assembles to") {
        val rom = File("src/main/webapp/roms/$name.nes")
        val sources = File("src/main/demo")
        val assembled = Assembler(include = { sources.resolve(it).readText() })
            .assemble(sources.resolve("$name.asm").readText(), 0xBFF0, 0x12000)

        // After changing the source: UPDATE_DEMO_ROM=1 ./gradlew :knes-web:test
        if (System.getenv("UPDATE_DEMO_ROM") != null) rom.writeBytes(assembled)

        rom.readBytes().contentEquals(assembled) shouldBe true
    }
})
