package nl.markmaaktmedia.keeper.convert

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import nl.markmaaktmedia.keeper.lightroom.OppoTrailer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OppoTrailerCopyTest {
    private val soi = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
    private val eoi = byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    /** Een JPEG-achtig bestand: `FFD8 … FFD9`, optioneel met een Exif-segment dat de oriëntatie draagt. */
    private fun fakeJpeg(size: Int, exif: Boolean = false, fill: Int = 9): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(soi)
        if (exif) out.write(exifSegment())
        out.write(ByteArray(size) { fill.toByte() })
        out.write(eoi)
        return out.toByteArray()
    }

    private fun exifSegment(): ByteArray {
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(20) { (it + 1).toByte() }
        val len = payload.size + 2
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()) + payload
    }

    /** Dezelfde blokken als een echte foto van de Find X9 Ultra, met de lengtes uit een gemeten bestand (src.image kleiner gehouden). */
    private fun cameraBlocks(srcSize: Int = 5000) = listOf(
        OppoTrailerCopy.Block("private.emptyspace", 1, ByteArray(4)),
        OppoTrailerCopy.Block("watermark.device", 1, "OPPO Find X9 Ultra".toByteArray().copyOf(80)),
        OppoTrailerCopy.Block("src.image", 1, fakeJpeg(srcSize, exif = true)),
        OppoTrailerCopy.Block("hdr.transform.data", 1, ByteArray(4300) { 3 }),
        OppoTrailerCopy.Block("capture.mode", 1, "\u0000master\u0000".toByteArray()),
        OppoTrailerCopy.Block("basictone.info", 1, ByteArray(8216) { 5 }.also { it.fill(0, it.size - 6, it.size) }),
        OppoTrailerCopy.Block("basictone.vig.table", 1, ByteArray(884) { 6 }),
        OppoTrailerCopy.Block("filter.info", 1, "ccd_base_warm.bin".toByteArray().copyOf(216)),
        OppoTrailerCopy.Block("fb.param", 1, "lighthousemain".toByteArray().copyOf(88)),
        OppoTrailerCopy.Block("master.mode.preset.info", 1, ByteArray(496).also { "Warm flash".toByteArray().copyInto(it, 236) }),
    )

    /** Een hele camera-foto: hoofdbeeld, dan de trailer. */
    private fun camera(blocks: List<OppoTrailerCopy.Block> = cameraBlocks()): File {
        val bytes = fakeJpeg(2000) + OppoTrailerCopy.assemble(blocks)
        return File.createTempFile("keeper-cam", ".jpg").apply { deleteOnExit(); writeBytes(bytes) }
    }

    private val tiny = OppoTrailerCopy.Shrinker { open ->
        val all = open().readBytes()
        // Als de echte verkleiner: een nieuwe, kleinere JPEG zonder metadata.
        assertTrue(all.size > 100)
        fakeJpeg(300, fill = 7)
    }

    private fun build(f: File, hdr: Boolean = true, shrinker: OppoTrailerCopy.Shrinker = tiny) =
        RandomAccessFile(f, "r").use { OppoTrailerCopy.build(it.channel, hdr, shrinker) }

    /** De trailer achter een uitvoer-JPEG gezet, zoals Keeper het doet, en weer gelezen. */
    private fun roundTrip(trailer: ByteArray): Pair<File, Map<String, ByteArray>> {
        val file = File.createTempFile("keeper-out", ".jpg").apply { deleteOnExit(); writeBytes(fakeJpeg(1000) + trailer) }
        val entries = RandomAccessFile(file, "r").use { OppoTrailer.entries(it.channel) }!!
        val bytes = file.readBytes()
        return file to entries.associate { it.name to bytes.copyOfRange(it.start.toInt(), (it.start + it.length).toInt()) }
    }

    @Test fun `kleine blokken gaan byte voor byte mee en de bron is verkleind met zijn Exif`() {
        val blocks = cameraBlocks()
        val trailer = build(camera(blocks))!!
        val (_, out) = roundTrip(trailer)
        for (b in blocks) {
            if (b.name == "src.image") continue
            assertArrayEquals(b.name, b.data, out[b.name])
        }
        val src = out["src.image"]!!
        assertTrue("verkleind", src.size < blocks.first { it.name == "src.image" }.data.size)
        assertArrayEquals("Exif van de oorspronkelijke bron staat direct na SOI", exifSegment(), src.copyOfRange(2, 2 + exifSegment().size))
        assertEquals(0xFF.toByte(), src[0]); assertEquals(0xD8.toByte(), src[1])
        assertEquals(0xD9.toByte(), src[src.size - 1])
    }

    @Test fun `het preset-blok blijft leesbaar in de uitvoer`() {
        val (file, _) = roundTrip(build(camera())!!)
        assertEquals("Warm flash", RandomAccessFile(file, "r").use { OppoTrailer.presetName(it.channel) })
    }

    @Test fun `de volgorde blijft die van de camera en de index is alfabetisch`() {
        val trailer = build(camera())!!
        val file = File.createTempFile("keeper-order", ".jpg").apply { deleteOnExit(); writeBytes(fakeJpeg(10) + trailer) }
        val entries = RandomAccessFile(file, "r").use { OppoTrailer.entries(it.channel) }!!
        assertEquals(cameraBlocks().map { it.name }, entries.map { it.name })
        val text = String(trailer, Charsets.UTF_8)
        val json = text.substring(text.indexOf('['), text.lastIndexOf(']') + 1)
        val names = Regex("\"name\":\"([^\"]+)\"").findAll(json).map { it.groupValues[1] }.toList()
        assertEquals(names.sorted(), names)
        assertTrue(json.contains("\"version\":1"))
    }

    @Test fun `de camera sluit af met acht nullen voor de index en dat doen wij ook`() {
        val trailer = build(camera())!!
        val bracket = trailer.indexOf('['.code.toByte())
        assertTrue((bracket - 8 until bracket).all { trailer[it] == 0.toByte() })
        assertEquals("jxrs", String(trailer, trailer.size - 8, 4, Charsets.US_ASCII))
    }

    @Test fun `eindigt het laatste blok niet op nullen dan komt er opvulling bij`() {
        val blocks = cameraBlocks().map { if (it.name == "master.mode.preset.info") OppoTrailerCopy.Block(it.name, 1, "[master]".toByteArray()) else it }
        val trailer = build(camera(blocks))!!
        // De acht bytes voor de index mogen geen `[` uit een blok zijn: de lezer zoekt de eerste `[` in dat stuk.
        val (_, out) = roundTrip(trailer)
        assertArrayEquals("[master]".toByteArray(), out["master.mode.preset.info"])
    }

    @Test fun `zonder HDR-transformatie valt dat blok weg`() {
        val (_, out) = roundTrip(build(camera(), hdr = false)!!)
        assertNull(out["hdr.transform.data"])
        assertNotNull(out["filter.info"])
    }

    @Test fun `grote blokken behalve de bron gaan niet mee`() {
        val blocks = cameraBlocks() + OppoTrailerCopy.Block("final.quick.jpegr", 1, ByteArray(300_000) { 1 })
        val (_, out) = roundTrip(build(camera(blocks))!!)
        assertNull(out["final.quick.jpegr"])
        assertNotNull(out["src.image"])
    }

    @Test fun `zonder src_image blijft de uitvoer zoals hij was`() {
        val blocks = cameraBlocks().filter { it.name != "src.image" }
        assertNull(build(camera(blocks)))
    }

    @Test fun `bestand zonder trailer geeft null`() {
        val plain = File.createTempFile("keeper-plain", ".jpg").apply { deleteOnExit(); writeBytes(fakeJpeg(5000)) }
        assertNull(build(plain))
    }

    @Test fun `een verkleiner die niets geeft laat de trailer weg`() {
        assertNull(build(camera(), shrinker = { null }))
        assertNull(build(camera(), shrinker = { byteArrayOf(1, 2, 3, 4, 5) }))
    }

    @Test fun `de versie van een blok blijft zoals het origineel`() {
        val blocks = cameraBlocks().map { if (it.name == "filter.info") OppoTrailerCopy.Block(it.name, 2, it.data) else it }
        val trailer = build(camera(blocks))!!
        val text = String(trailer, Charsets.UTF_8)
        assertTrue(Regex("\"name\":\"filter.info\",\"offset\":\\d+,\"version\":2").containsMatchIn(text))
    }

    @Test fun `de bron zonder Exif krijgt er geen bij`() {
        val blocks = cameraBlocks().map { if (it.name == "src.image") OppoTrailerCopy.Block(it.name, 1, fakeJpeg(5000, exif = false)) else it }
        val (_, out) = roundTrip(build(camera(blocks))!!)
        assertArrayEquals(fakeJpeg(300, fill = 7), out["src.image"])
    }

    @Test fun `exifSegment vindt het segment en slaat andere over`() {
        val other = byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0, 4, 1, 2)
        val head = soi + other + exifSegment() + eoi
        assertArrayEquals(exifSegment(), OppoTrailerCopy.exifSegment(head))
        assertNull(OppoTrailerCopy.exifSegment(soi + other + eoi))
        assertNull(OppoTrailerCopy.exifSegment(byteArrayOf(1, 2, 3, 4, 5)))
    }

    @Test fun `de stroom leest het stuk dat gevraagd is en niets meer`() {
        val f = File.createTempFile("keeper-region", ".bin").apply { deleteOnExit(); writeBytes(ByteArray(100) { it.toByte() }) }
        RandomAccessFile(f, "r").use { raf ->
            val bytes = OppoTrailerCopy.RegionStream(raf.channel, 10, 30).readBytes()
            assertArrayEquals(ByteArray(30) { (it + 10).toByte() }, bytes)
            // Een tweede stroom begint weer vooraan: de positie van het kanaal is niet gebruikt.
            assertEquals(10, OppoTrailerCopy.RegionStream(raf.channel, 10, 30).read())
        }
    }
}
