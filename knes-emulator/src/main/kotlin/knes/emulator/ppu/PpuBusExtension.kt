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

package knes.emulator.ppu

import knes.emulator.Tile

/**
 * What a cartridge can do on the PPU's side of the bus beyond supplying pattern data.
 *
 * Most boards only bank CHR, and the PPU never needs to ask them anything: they copy
 * the banks into its pattern tables and pick one of the standard mirrorings. A board
 * like the MMC5 sits on the PPU's address and data lines and answers some fetches
 * itself — a different tile for the same nametable byte, a palette per tile — and it
 * watches the fetches go by to count scanlines.
 *
 * A mapper that needs any of this implements the interface, and [PPU.setMapper] picks
 * it up. A mapper that does not costs the PPU a null check per background tile.
 */
interface PpuBusExtension {

    /**
     * The PPU is about to fetch visible scanline [line] (0–239) with rendering enabled.
     *
     * Not called for a line that starts with both background and sprites switched off:
     * the PPU makes no fetches then, and hardware that counts scanlines by watching
     * fetches sees nothing.
     */
    fun scanlineStarted(line: Int)

    /** The visible frame is over; the PPU makes no more fetches until the next one. */
    fun renderingStopped()

    /**
     * The pattern to draw for the background tile at [column], [row] of a nametable.
     *
     * [pattern] is what the PPU would use on its own: the nametable byte, plus 256 when
     * the background reads from the second pattern table. Return null to let it.
     */
    fun backgroundTile(column: Int, row: Int, pattern: Int): Tile?

    /**
     * The palette for the background tile at [column], [row], as the PPU keeps it: the
     * two palette bits shifted left by two, so 0, 4, 8 or 12. Return a negative number
     * to use the attribute table instead.
     */
    fun backgroundAttribute(column: Int, row: Int): Int

    /**
     * The CPU is writing [value] through `$2007` to byte [offset] of nametable [table],
     * under a layout the cartridge chose with [PPU.setNametableLayout].
     *
     * @return true for the PPU to store the byte, false to drop it — a table the
     *   cartridge generates rather than stores cannot be written this way.
     */
    fun nametableWrite(table: Int, offset: Int, value: Int): Boolean

    /**
     * The CPU is writing [value] through `$2007` to [address] in the pattern tables
     * (`$0000`–`$1FFF`).
     *
     * @return true for the PPU to store the byte, false to drop it — which is what
     *   happens on a cartridge whose patterns are in ROM.
     */
    fun patternWrite(address: Int, value: Int): Boolean
}
