package nl.markmaaktmedia.keeper.lightroom

import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Leest uit de Oppo-trailer achter een camera-JPG welke preset (filter) gebruikt is. Gemeten op de Find X9 Ultra:
 * het bestand eindigt op `[JSON-index][0x00]["jxrs"][lengte u32 LE]`; de index noemt blokken, de offsets tellen terug vanaf de `[` van de index.
 * Het blok `master.mode.preset.info` (496 bytes) heeft de naam als ASCII op byte 236 ("Warm flash", "Fresh", "Vintage", "Standard").
 * Zonder preset ontbreekt het blok. Een DNG heeft dit niet (zie CLAUDE.md), alleen JPG's.
 */
object OppoTrailer {
    private const val NAME_OFFSET = 236
    private const val NAME_MAX = 40
    private const val BLOCK = "master.mode.preset.info"
    private const val FILTER = "filter.info"
    private const val LUT_OFFSET = 28

    /**
     * Van welk filterbestand de presetnaam bekend is. Alleen wat gemeten is: JPG's uit de Master-modus met "Warm flash" noemen dit bestand in
     * `filter.info`, en foto's uit de gewone modus noemen hetzelfde bestand zonder presetblok (gezien op 2026-12-03).
     */
    private val PRESET_OF_LUT = mapOf("ccd_base_warm.bin" to "Warm flash")

    /** Eén blok uit de index: waar het in het bestand begint ([start]) en hoe lang het is. */
    class Entry(val name: String, val start: Long, val length: Long, val version: Int)

    /**
     * De blokken van de trailer, in de volgorde waarin ze in het bestand staan, of null als er geen (leesbare) trailer is. Een blok dat niet
     * klopt (ontbrekend veld, of buiten het bestand, zoals in een afgeknipte staart) telt niet mee. [f] mag een groot bestand zijn: alleen de
     * staart wordt gelezen.
     */
    fun entries(f: FileChannel): List<Entry>? {
        val size = f.size()
        if (size < 16) return null
        val tail = ByteArray(8)
        f.readAt(size - 8, tail)
        if (tail[0] != 'j'.code.toByte() || tail[1] != 'x'.code.toByte() || tail[2] != 'r'.code.toByte() || tail[3] != 's'.code.toByte()) return null
        val n = (tail[4].toLong() and 0xFF) or ((tail[5].toLong() and 0xFF) shl 8) or ((tail[6].toLong() and 0xFF) shl 16) or ((tail[7].toLong() and 0xFF) shl 24)
        val end = size - 8
        if (n <= 0 || n > end || n > 1_000_000) return null
        val dir = ByteArray(n.toInt())
        f.readAt(end - n, dir)
        val bracket = dir.indexOf('['.code.toByte())
        if (bracket < 0) return null
        var jsonEnd = dir.size
        while (jsonEnd > bracket && dir[jsonEnd - 1] == 0.toByte()) jsonEnd--
        val json = String(dir, bracket, jsonEnd - bracket, Charsets.UTF_8)
        val dirStart = end - n + bracket
        // De index is een platte lijst van objecten; een regex is genoeg en werkt ook in JVM-tests zonder org.json.
        val list = ArrayList<Entry>()
        for (obj in Regex("\\{[^{}]*\\}").findAll(json)) {
            val text = obj.value
            val name = Regex("\"name\"\\s*:\\s*\"([^\"]*)\"").find(text)?.groupValues?.get(1) ?: continue
            val length = Regex("\"length\"\\s*:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            val offset = Regex("\"offset\"\\s*:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            val version = Regex("\"version\"\\s*:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val start = dirStart - offset
            if (start < 0 || start + length > size) continue
            list += Entry(name, start, length, version)
        }
        return list.takeIf { it.isNotEmpty() }?.sortedBy { it.start }
    }

    /** Naam van de preset, of null als er geen (leesbaar) blok is. [f] mag een groot bestand zijn: alleen de staart wordt gelezen. */
    fun presetName(f: FileChannel): String? {
        val entry = entries(f)?.firstOrNull { it.name == BLOCK } ?: return null
        if (entry.length < NAME_OFFSET + 2) return null
        val block = ByteArray(entry.length.toInt())
        f.readAt(entry.start, block)
        return asciiName(block)
    }

    /**
     * Welke look deze foto volgens zijn trailer heeft: de naam, "" als de camera er geen gebruikte, of null als het bestand er niets over zegt. Dat
     * laatste geldt voor elk bestand zonder trailer (een Lightroom-export, een foto die in de Galerij is opgeslagen) en voor een filter dat we niet bij naam kennen.
     */
    fun lookName(f: FileChannel): String? {
        val entries = entries(f) ?: return null
        presetName(f)?.let { return it }
        val filter = entries.firstOrNull { it.name == FILTER && it.length in LUT_OFFSET + 1L..4096L } ?: return ""
        val block = ByteArray(filter.length.toInt())
        f.readAt(filter.start, block)
        val lut = asciiName(block, LUT_OFFSET) ?: return ""
        return PRESET_OF_LUT[lut]
    }

    /** Leest [into] vol vanaf [position]. */
    fun readFully(f: FileChannel, position: Long, into: ByteArray) = f.readAt(position, into)

    private fun FileChannel.readAt(position: Long, into: ByteArray) {
        val bb = ByteBuffer.wrap(into)
        var at = position
        while (bb.hasRemaining()) {
            val n = read(bb, at)
            if (n < 0) throw EOFException()
            at += n
        }
    }

    internal fun asciiName(block: ByteArray, offset: Int = NAME_OFFSET): String? {
        var i = offset
        val sb = StringBuilder()
        while (i < block.size && i < offset + NAME_MAX) {
            val c = block[i].toInt() and 0xFF
            if (c < 0x20 || c > 0x7E) break
            sb.append(c.toChar()); i++
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }
}
