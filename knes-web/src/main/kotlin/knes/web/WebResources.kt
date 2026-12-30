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

import knes.controllers.ace.AceTape
import org.teavm.extension.spi.resources.DefaultResourcesPolicy
import java.io.File
import java.util.jar.JarFile

/** Build-time only: tells TeaVM which files to put into the JavaScript it writes. */
class WebResources : DefaultResourcesPolicy() {
    override fun supplyResources(availableClassNames: Collection<String>): Array<String> =
        (acePrograms() + "palettes/ntsc.txt").toTypedArray()

    /** All that knes-ace has, but for the licences, which are files of the site. */
    private fun acePrograms(): List<String> {
        val jar = File(AceTape::class.java.protectionDomain.codeSource.location.toURI())
        return JarFile(jar).use { it.entries().asSequence().filter { e -> !e.isDirectory }.map { e -> e.name }.toList() }
            .filter { it.startsWith("ace/") && !it.endsWith(".txt") }
    }
}
