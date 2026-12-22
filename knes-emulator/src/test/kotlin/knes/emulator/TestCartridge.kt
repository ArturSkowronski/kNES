package knes.emulator

import java.io.File
import java.nio.file.Files

/**
 * Builds an iNES image in memory, so cartridge hardware can be tested without shipping
 * a ROM — and so a test can say exactly what is in every bank.
 *
 * @param mapper iNES mapper number
 * @param prgBanks PRG-ROM size in 16 KB banks, as the header counts them
 * @param chrBanks CHR-ROM size in 8 KB banks; zero for a cartridge with CHR-RAM
 */
class TestCartridge(private val mapper: Int, prgBanks: Int, chrBanks: Int = 0) {
    val prg = ByteArray(prgBanks * 0x4000)
    val chr = ByteArray(chrBanks * 0x2000)

    /** Fills every 8 KB of PRG with its own bank number, so one read says which bank is mapped. */
    fun numberPrgBanks(): TestCartridge = apply {
        for (i in prg.indices) prg[i] = (i / 0x2000).toByte()
    }

    /**
     * Fills every 1 KB of CHR with its own page number: the low byte at even addresses
     * and the high byte at odd ones, so pages past the 256th can be told apart too.
     */
    fun numberChrPages(): TestCartridge = apply {
        for (i in chr.indices) {
            val page = i / 0x400
            chr[i] = (if (i % 2 == 0) page else page shr 8).toByte()
        }
    }

    /** Places [code] in PRG so that it appears at [address] with the last 32 KB mapped at `$8000`. */
    fun program(address: Int, vararg code: Int): TestCartridge = apply {
        val start = prg.size - 0x8000 + (address - 0x8000)
        for ((i, byte) in code.withIndex()) prg[start + i] = byte.toByte()
    }

    /** Sets the NMI, reset and IRQ vectors, read from the last bank. */
    fun vectors(nmi: Int, reset: Int, irq: Int): TestCartridge =
        program(0xFFFA, nmi and 0xFF, nmi shr 8, reset and 0xFF, reset shr 8, irq and 0xFF, irq shr 8)

    fun bytes(): ByteArray {
        val header = ByteArray(16)
        header[0] = 'N'.code.toByte()
        header[1] = 'E'.code.toByte()
        header[2] = 'S'.code.toByte()
        header[3] = 0x1A
        header[4] = (prg.size / 0x4000).toByte()
        header[5] = (chr.size / 0x2000).toByte()
        header[6] = ((mapper and 0x0F) shl 4).toByte()
        header[7] = (mapper and 0xF0).toByte()
        return header + prg + chr
    }

    /** Writes the image to a temporary file and returns it. */
    fun file(): File {
        val directory = Files.createTempDirectory("knes-test-cartridge").toFile().apply { deleteOnExit() }
        return File(directory, "mapper$mapper.nes").apply {
            writeBytes(bytes())
            deleteOnExit()
        }
    }
}
