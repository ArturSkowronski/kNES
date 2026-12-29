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
package knes.controllers

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties

/** Keeps [ControllerSettings] between runs. */
class ControllerSettingsFile(val path: Path = defaultPath()) {

    /** The saved settings, or the defaults when there are none or they cannot be read. */
    fun load(): ControllerSettings {
        if (!Files.exists(path)) return ControllerSettings()
        return try {
            ControllerSettings.fromProperties(
                Properties().apply { Files.newBufferedReader(path).use { load(it) } }
            )
        } catch (e: Exception) {
            // Properties.load answers a bad escape with IllegalArgumentException.
            System.err.println("Ignoring the controller settings in $path: ${e.message}")
            ControllerSettings()
        }
    }

    /** False when they could not be written. They still apply to this run. */
    fun save(settings: ControllerSettings): Boolean = try {
        Files.createDirectories(path.parent)
        val temporary = Files.createTempFile(path.parent, "controllers", ".tmp")
        try {
            Files.newBufferedWriter(temporary).use { settings.toProperties().store(it, "kNES controllers") }
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        true
    } catch (e: IOException) {
        System.err.println("Could not save the controller settings to $path: ${e.message}")
        false
    }

    companion object {
        fun defaultPath(): Path = Path.of(System.getProperty("user.home"), ".knes", "controllers.properties")
    }
}
