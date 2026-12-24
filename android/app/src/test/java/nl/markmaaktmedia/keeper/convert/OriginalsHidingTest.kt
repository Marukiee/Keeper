package nl.markmaaktmedia.keeper.convert

import nl.markmaaktmedia.keeper.scan.MediaItem
import nl.markmaaktmedia.keeper.scan.Photo
import nl.markmaaktmedia.keeper.scan.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalsHidingTest {
    private fun photo(
        name: String = "IMG1.jpg", path: String = "DCIM/Camera/", mime: String = "image/jpeg", status: Status = Status.Convert, favorite: Boolean = false,
    ) = Photo(MediaItem(1, name, path, 5_000_000, 1_000, 1_000, 4000, 3000, mime, favorite), status, hdr = status == Status.Convert)

    private fun eligible(p: Photo, how: How = How.Convert, whole: Boolean = true) = OriginalsHiding.eligible(p, how, whole)

    @Test fun `een camera-JPG uit DCIM die in een hele run is omgezet of gekopieerd mag verborgen worden`() {
        assertTrue(eligible(photo()))
        assertTrue(eligible(photo(status = Status.AsIs), How.Copy))
    }

    @Test fun `een RAW nooit, ook niet als de camera-versie ervan is omgezet`() {
        assertFalse(eligible(photo("IMG1.dng", mime = "image/x-adobe-dng", status = Status.CameraVersion), How.CameraVersion))
        // Ook niet als een DNG ten onrechte als omgezet binnenkomt.
        assertFalse(eligible(photo("IMG1.dng", mime = "image/x-adobe-dng"), How.Convert))
    }

    @Test fun `Lightroom-exports en Galerij-bewerkingen nooit`() {
        assertFalse(eligible(photo(path = "Pictures/AdobeLightroom/", status = Status.LightroomExport), How.Copy))
        assertFalse(eligible(photo("IMG_20261114_120713.jpg", status = Status.GalleryEdit), How.Copy))
        assertFalse(eligible(photo("IMG_20261114_120713.jpg", status = Status.GalleryEdit), How.Convert))
    }

    @Test fun `alleen uit DCIM en alleen JPEG`() {
        assertFalse(eligible(photo(path = "Pictures/Keeper/")))
        assertFalse(eligible(photo(path = "Download/")))
        assertFalse(eligible(photo("a.png", mime = "image/png", status = Status.AsIs), How.Copy))
        assertTrue(eligible(photo(path = "DCIM/Camera/2026/")))
    }

    @Test fun `een live foto blijft staan, want het filmpje zit niet in de uitvoer`() {
        assertFalse(eligible(photo().copy(hasVideo = true)))
        assertFalse(eligible(photo(status = Status.AsIs).copy(hasVideo = true), How.Copy))
        assertTrue(OriginalsHiding.eligibleDone(photo(status = Status.Done)))
        assertFalse(OriginalsHiding.eligibleDone(photo(status = Status.Done).copy(hasVideo = true)))
    }

    @Test fun `een favoriet blijft staan`() {
        assertFalse(eligible(photo(favorite = true)))
    }

    @Test fun `bij alleen deze foto en een nieuwe versie blijft het origineel staan`() {
        assertFalse(eligible(photo(), whole = false))
        assertFalse(eligible(photo(status = Status.AsIs), How.Copy, whole = false))
    }

    @Test fun `de regel voor opslaan en teruglezen is heen en terug`() {
        val e = HideEntry(58, "IMG20261113111455.jpg", 50_337_265, 60, 24_528_357, true)
        assertEquals(e, HideEntry.decode(e.encode()))
        val odd = HideEntry(1, "naam met | streep.jpg", 2, 3, 4, false)
        assertEquals(odd, HideEntry.decode(odd.encode()))
    }

    @Test fun `kapotte regels geven null`() {
        assertNull(HideEntry.decode(""))
        assertNull(HideEntry.decode("1|2|3"))
        assertNull(HideEntry.decode("x|2|3|4|1|a.jpg"))
    }

    @Test fun `dezelfde foto, ook gedraaid en op de helft van de pixels`() {
        assertTrue(OriginalsHiding.outputMatches(4000, 3000, 4000, 3000))
        assertTrue(OriginalsHiding.outputMatches(4000, 3000, 3000, 4000))
        // Resolutie Automatisch: 8192x6144 wordt 5793x4344 (de helft van de pixels), ook staand.
        assertTrue(OriginalsHiding.outputMatches(5793, 4344, 8192, 6144))
        assertTrue(OriginalsHiding.outputMatches(4344, 5793, 8192, 6144))
        // Een andere verhouding, een miniatuur of een kwart van de pixels is niet dezelfde foto.
        assertFalse(OriginalsHiding.outputMatches(4000, 2800, 4000, 3000))
        assertFalse(OriginalsHiding.outputMatches(512, 384, 4000, 3000))
        assertFalse(OriginalsHiding.outputMatches(2000, 1500, 4000, 3000))
        assertFalse(OriginalsHiding.outputMatches(0, 0, 0, 0))
        assertFalse(OriginalsHiding.outputMatches(4000, 3000, 0, 0))
    }

    @Test fun `een klare RAW is een aparte keuze en gaat nooit vanzelf mee`() {
        val raw = photo("IMG1.dng", mime = "image/x-adobe-dng", status = Status.Done)
        assertTrue(OriginalsHiding.eligibleDoneRaw(raw))
        assertFalse(OriginalsHiding.eligibleDone(raw)); assertFalse(eligible(raw, How.CameraVersion))
        assertFalse(OriginalsHiding.eligibleDoneRaw(photo("IMG1.dng", mime = "image/x-adobe-dng", status = Status.NeedsEdit)))
        assertFalse(OriginalsHiding.eligibleDoneRaw(photo("IMG1.dng", mime = "image/x-adobe-dng", status = Status.CameraVersion)))
        assertFalse(OriginalsHiding.eligibleDoneRaw(raw.copy(outputElsewhere = true)))
        assertFalse(OriginalsHiding.eligibleDoneRaw(photo("IMG1.dng", mime = "image/x-adobe-dng", status = Status.Done, favorite = true)))
        assertFalse(OriginalsHiding.eligibleDoneRaw(photo("IMG1.dng", path = "Download/", mime = "image/x-adobe-dng", status = Status.Done)))
        assertFalse(OriginalsHiding.eligibleDoneRaw(photo(status = Status.Done)))
        assertTrue(HideEntry(1, "IMG1.DNG", 2, 3, 4, true).isRaw); assertFalse(HideEntry(1, "IMG1.jpg", 2, 3, 4, true).isRaw)
    }

    @Test fun `de knop Originelen opruimen pakt alleen klare camera-JPG's uit DCIM`() {
        assertTrue(OriginalsHiding.eligibleDone(photo(status = Status.Done)))
        assertFalse(OriginalsHiding.eligibleDone(photo(status = Status.Convert)))
        assertFalse(OriginalsHiding.eligibleDone(photo(status = Status.NotKept)))
        assertFalse(OriginalsHiding.eligibleDone(photo("IMG1.dng", mime = "image/x-adobe-dng", status = Status.Done)))
        // Er is nog een kopie, maar bewerkt of verplaatst: die is niet te controleren, dus het origineel blijft staan.
        assertFalse(OriginalsHiding.eligibleDone(photo(status = Status.Done).copy(outputElsewhere = true)))
        assertFalse(OriginalsHiding.eligibleDone(photo(status = Status.Done, favorite = true)))
        assertFalse(OriginalsHiding.eligibleDone(photo("IMG_20261114_120713.jpg", status = Status.Done)))
        assertFalse(OriginalsHiding.eligibleDone(photo(path = "Pictures/AdobeLightroom/", status = Status.Done)))
        assertFalse(OriginalsHiding.eligibleDone(photo(path = "Pictures/Keeper/", status = Status.Done)))
    }

    // ---- welke uitvoer hoort bij welk origineel ----

    private fun done(id: Long, name: String, taken: Long, path: String = "DCIM/Camera/", favorite: Boolean = false, status: Status = Status.Done) =
        Photo(MediaItem(id, name, path, 5_000_000, 1_000, taken, 4000, 3000, if (name.endsWith(".dng")) "image/x-adobe-dng" else "image/jpeg", favorite), status, hdr = true)

    private fun matched(photos: List<Photo>, vararg outputs: OutputFile) =
        OriginalsHiding.matchDone(photos, outputs.toList(), "Pictures/AdobeLightroom/").map { it.originalId to it.outputId }

    @Test fun `bij een klaar origineel hoort de nieuwste uitvoer, en hdr volgt uit de naam`() {
        val photo = done(1, "A.jpg", 10_000)
        val entries = OriginalsHiding.matchDone(listOf(photo), listOf(OutputFile(7, "a-sdr.JPG", 70, 10_000), OutputFile(8, "A-HDR.jpg", 80, 10_400), OutputFile(9, "B.jpg", 90, 10_000)), "x/")
        assertEquals(listOf(HideEntry(1, "A.jpg", 5_000_000, 8, 80, true, originalHdr = true)), entries)
        assertEquals(emptyList<Pair<Long, Long>>(), matched(listOf(photo)))
        // Zonder opnametijd van de uitvoer of van het origineel blijft het bij de naam, zolang maar een foto zo heet.
        assertEquals(listOf(1L to 8L), matched(listOf(photo), OutputFile(8, "A-HDR.jpg", 80, 0)))
        assertEquals(listOf(2L to 8L), matched(listOf(done(2, "A.jpg", 0)), OutputFile(8, "A-HDR.jpg", 80, 10_000)))
    }

    @Test fun `een andere foto met dezelfde naam blijft staan`() {
        val converted = done(1, "A.jpg", 10_000); val other = done(2, "A.jpg", 55_000, "DCIM/Camera/Cshot/x/")
        assertEquals(listOf(1L to 8L), matched(listOf(converted, other), OutputFile(8, "A-HDR.jpg", 80, 10_900)))
        // Ook als de foto die wel is omgezet al van de telefoon is.
        assertEquals(emptyList<Pair<Long, Long>>(), matched(listOf(other), OutputFile(8, "A-HDR.jpg", 80, 10_900)))
    }

    @Test fun `is niet te zien van welke foto de uitvoer is, dan blijven ze allemaal staan`() {
        val unknown = OutputFile(8, "A-HDR.jpg", 80, 0)
        val a = done(1, "A.jpg", 10_000); val b = done(2, "A.jpg", 55_000, "DCIM/Camera/Cshot/x/")
        assertEquals(emptyList<Pair<Long, Long>>(), matched(listOf(a, b), unknown))
        // Een favoriet gaat zelf nooit weg, maar kan wel de foto zijn waar de uitvoer van komt.
        assertEquals(emptyList<Pair<Long, Long>>(), matched(listOf(a, b.copy(item = b.item.copy(isFavorite = true))), unknown))
        // Is van een van de twee de tijd bekend en gelijk, dan is die het.
        assertEquals(listOf(1L to 8L), matched(listOf(a, done(3, "A.jpg", 0, "DCIM/Camera/Cshot/x/")), OutputFile(8, "A-HDR.jpg", 80, 10_000)))
    }

    @Test fun `een JPG en een RAW van hetzelfde moment met een uitvoer blijven allebei staan`() {
        val jpg = done(1, "X.jpg", 10_000); val raw = done(2, "X.dng", 10_000)
        assertEquals(emptyList<Pair<Long, Long>>(), matched(listOf(jpg, raw), OutputFile(8, "X-HDR.jpg", 80, 10_000)))
        // Ook als de RAW zelf niet als klaar telt.
        assertEquals(emptyList<Pair<Long, Long>>(), matched(listOf(jpg, done(2, "X.dng", 10_000, status = Status.NeedsEdit)), OutputFile(8, "X-HDR.jpg", 80, 10_000)))
        assertEquals(listOf(2L to 8L), matched(listOf(raw), OutputFile(8, "X-HDR.jpg", 80, 10_000)))
    }

    @Test fun `elk van twee foto's met dezelfde naam vindt zijn eigen uitvoer`() {
        val a = done(1, "A.jpg", 10_000); val b = done(2, "A.jpg", 55_000, "DCIM/Camera/Cshot/x/")
        assertEquals(listOf(1L to 8L, 2L to 9L), matched(listOf(a, b), OutputFile(8, "A-HDR.jpg", 80, 10_000), OutputFile(9, "A.jpg", 90, 55_000)))
    }

    @Test fun `alleen een origineel met HDR raakt HDR kwijt`() {
        val hdr = done(1, "A.jpg", 10_000); val plain = done(2, "B.jpg", 20_000).copy(hdr = false); val kept = done(3, "C.jpg", 30_000)
        // Van een RAW is niet gelezen of hij HDR heeft, dus die telt mee.
        val raw = done(4, "D.dng", 40_000).copy(hdr = false); val keptRaw = done(5, "E.dng", 50_000).copy(hdr = false)
        val outputs = listOf("A-SDR.jpg", "B.jpg", "C-HDR.jpg", "D-SDR.jpg", "E-HDR.jpg").mapIndexed { i, name -> OutputFile(10L + i, name, 80, 10_000L * (i + 1)) }
        val entries = OriginalsHiding.matchDone(listOf(hdr, plain, kept, raw, keptRaw), outputs, "x/")
        assertEquals(5, entries.size)
        assertEquals(listOf("A.jpg", "D.dng"), entries.filter { it.losesHdr }.map { it.name })
        // De bewaarde regel houdt zijn vorm.
        assertEquals("1|5000000|10|80|0|A.jpg", entries.first().encode())
    }
}
