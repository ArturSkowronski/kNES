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
package knes.emulator.utils

/**
 * Hue, saturation and brightness, as `java.awt.Color` computes them to the last bit.
 * The palette passes through here, and AWT is not available everywhere the core runs.
 */
internal object Hsb {
    /** Hue, saturation and brightness of a colour, each from 0 to 1, written into [out]. */
    fun fromRgb(r: Int, g: Int, b: Int, out: FloatArray) {
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val range = (max - min).toFloat()

        var hue = 0f
        if (max != min) {
            val red = (max - r) / range
            val green = (max - g) / range
            val blue = (max - b) / range
            hue = when (max) {
                r -> blue - green
                g -> 2f + red - blue
                else -> 4f + green - red
            } / 6f
            if (hue < 0) hue += 1f
        }
        out[0] = hue
        out[1] = if (max == 0) 0f else range / max
        out[2] = max / 255f
    }

    /** The opaque `0xFFRRGGBB` colour of this hue, saturation and brightness. */
    fun toRgb(hue: Float, saturation: Float, brightness: Float): Int {
        fun level(v: Float) = (v * 255f + 0.5f).toInt()

        val sector = (hue - Math.floor(hue.toDouble()).toFloat()) * 6f
        val f = sector - Math.floor(sector.toDouble()).toFloat()
        val v = level(brightness)
        val p = level(brightness * (1f - saturation))
        val q = level(brightness * (1f - saturation * f))
        val t = level(brightness * (1f - saturation * (1f - f)))
        val (r, g, b) = when {
            saturation == 0f -> Triple(v, v, v)
            else -> when (sector.toInt()) {
                0 -> Triple(v, t, p)
                1 -> Triple(q, v, p)
                2 -> Triple(p, v, t)
                3 -> Triple(p, q, v)
                4 -> Triple(t, p, v)
                else -> Triple(v, p, q)
            }
        }
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
