package nl.markmaaktmedia.keeper.convert

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import nl.markmaaktmedia.keeper.lightroom.OppoTrailer

/**
 * De filtergegevens van de Oppo-camera meenemen naar de uitvoer, zodat de Oppo-fotobewerker bij Filter nog laat zien welk filter de foto heeft
 * en je het kunt wisselen of uitzetten (zonder de trailer staat daar "Original").
 *
 * Gemeten op de Find X9 Ultra (2026-11-22, de bewerker geopend via de viewer en het potlood): de bewerker wil de trailer mét het blok
 * `src.image` (de ongefilterde bron). Zonder dat blok, of zonder trailer, staat het filter op "Original". De pixels van `src.image` gebruikt hij
 * daarvoor niet: met een bron van 512 px lang (38 kB, tegen 1,6 tot 23 MB in het origineel) toont hij het filter, wisselt hij het en geeft
 * "Original" na opslaan op volle afmeting en scherpte de ongefilterde foto terug. Dus nemen we de kleine blokken (samen ongeveer 14 kB) mee
 * en een verkleinde `src.image`; de volle bron zou de omzetting teniet doen (19 tot 23 MB bij 50 MP).
 *
 * Alleen als de trailer een `src.image` heeft (anders valt er niets te bewaren: nachtfoto's en dergelijke blijven zoals ze waren). Het
 * resultaat is de byte-reeks die achter de uitvoer-JPEG komt; ontstaat er een fout, dan is de uitvoer gewoon zonder trailer.
 */
object OppoTrailerCopy {
    const val SRC = "src.image"
    const val HDR_TRANSFORM = "hdr.transform.data"

    /** Een ander blok dan `src.image` groter dan dit gaat niet mee: de kleine blokken zijn alle onder 10 kB, zo blijft de uitvoer klein. */
    const val MAX_BLOCK = 64 * 1024

    /**
     * Verkleint de bron (een complete JPEG van [open]; elke aanroep geeft een verse stroom vanaf het begin) tot een JPEG zonder metadata, of null als dat niet
     * lukt. De Exif van het origineel (de oriëntatie) zet [build] er zelf weer bij.
     */
    fun interface Shrinker {
        fun shrink(open: () -> InputStream): ByteArray?
    }

    /**
     * De bytes voor achter de uitvoer, of null als er niets mee hoeft ([f] is het origineel). [keepHdrTransform] zegt of het blok
     * `hdr.transform.data` meegaat (dat hoort bij de gain map van het origineel).
     */
    fun build(f: FileChannel, keepHdrTransform: Boolean, shrinker: Shrinker): ByteArray? {
        val entries = OppoTrailer.entries(f) ?: return null
        if (entries.none { it.name == SRC }) return null
        val blocks = ArrayList<Pair<OppoTrailer.Entry, ByteArray>>()
        for (e in entries) {
            val data = when {
                e.name == SRC -> shrunkSource(f, e, shrinker) ?: return null
                e.name == HDR_TRANSFORM && !keepHdrTransform -> continue
                e.length > MAX_BLOCK -> continue
                else -> ByteArray(e.length.toInt()).also { OppoTrailer.readFully(f, e.start, it) }
            }
            blocks += e to data
        }
        return assemble(blocks.map { Block(it.first.name, it.first.version, it.second) })
    }

    class Block(val name: String, val version: Int, val data: ByteArray)

    /** `[blokken][eventueel 8 nullen][JSON-index][0x00]["jxrs"][lengte u32 LE]`, de offsets tellen terug vanaf de `[`; zoals de camera het schrijft. */
    fun assemble(blocks: List<Block>): ByteArray {
        require(blocks.isNotEmpty())
        val out = ByteArrayOutputStream()
        val starts = ArrayList<Int>()
        for (b in blocks) { starts += out.size(); out.write(b.data) }
        // De camera laat de laatste 8 bytes voor de index nul zijn (die horen bij het laatste blok); zijn ze dat niet, dan komen ze er los bij.
        val last = blocks.last().data
        val zeroTail = last.size >= 8 && (last.size - 8 until last.size).all { last[it] == 0.toByte() }
        val padding = if (zeroTail) 0 else 8
        out.write(ByteArray(padding))
        val dirStart = out.size()
        val json = blocks.indices.sortedBy { blocks[it].name }.joinToString(",", "[", "]") { i ->
            """{"length":${blocks[i].data.size},"name":"${blocks[i].name}","offset":${dirStart - starts[i]},"version":${blocks[i].version}}"""
        }.toByteArray(Charsets.UTF_8)
        out.write(json)
        out.write(0)
        out.write("jxrs".toByteArray(Charsets.US_ASCII))
        // De lengte telt de 8 bytes voor de index (nullen van het laatste blok of de opvulling) mee, de index en de afsluitende nul.
        val n = 8 + json.size + 1
        out.write(ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(n).array())
        return out.toByteArray()
    }

    private fun shrunkSource(f: FileChannel, e: OppoTrailer.Entry, shrinker: Shrinker): ByteArray? {
        val jpeg = shrinker.shrink { RegionStream(f, e.start, e.length) } ?: return null
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return null
        val head = ByteArray(minOf(e.length, 70_000L).toInt()).also { OppoTrailer.readFully(f, e.start, it) }
        val exif = exifSegment(head) ?: return jpeg
        return insertAfterSoi(jpeg, exif)
    }

    /** Het eerste Exif-segment (APP1, compleet met marker en lengte) in de kop van een JPEG, of null. */
    internal fun exifSegment(head: ByteArray): ByteArray? {
        if (head.size < 4 || head[0] != 0xFF.toByte() || head[1] != 0xD8.toByte()) return null
        var p = 2
        while (p + 4 <= head.size && head[p] == 0xFF.toByte()) {
            val marker = head[p + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) return null
            val len = ((head[p + 2].toInt() and 0xFF) shl 8) or (head[p + 3].toInt() and 0xFF)
            val end = p + 2 + len
            if (len < 2 || end > head.size) return null
            if (marker == 0xE1 && len >= 8 && String(head, p + 4, 6, Charsets.ISO_8859_1) == "Exif\u0000\u0000") return head.copyOfRange(p, end)
            p = end
        }
        return null
    }

    internal fun insertAfterSoi(jpeg: ByteArray, segment: ByteArray): ByteArray {
        val out = ByteArray(jpeg.size + segment.size)
        out[0] = jpeg[0]; out[1] = jpeg[1]
        segment.copyInto(out, 2)
        jpeg.copyInto(out, 2 + segment.size, 2, jpeg.size)
        return out
    }

    /** Een stuk van een bestand als stroom, met leesopdrachten op een vaste plek (de positie van [f] blijft onaangeraakt). */
    internal class RegionStream(private val f: FileChannel, start: Long, length: Long) : InputStream() {
        private var pos = start
        private val end = start + length
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos >= end) return -1
            val want = minOf(len.toLong(), end - pos).toInt()
            val n = f.read(ByteBuffer.wrap(b, off, want), pos)
            if (n <= 0) return -1
            pos += n
            return n
        }
        override fun available(): Int = minOf(end - pos, Int.MAX_VALUE.toLong()).toInt()
    }
}
