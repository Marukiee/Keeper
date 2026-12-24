package nl.markmaaktmedia.keeper

import nl.markmaaktmedia.keeper.scan.Classifier
import nl.markmaaktmedia.keeper.scan.DoneLedger
import nl.markmaaktmedia.keeper.scan.MediaItem
import nl.markmaaktmedia.keeper.scan.Output
import nl.markmaaktmedia.keeper.scan.Photo
import nl.markmaaktmedia.keeper.scan.Snapshot
import nl.markmaaktmedia.keeper.scan.Status
import nl.markmaaktmedia.keeper.scan.StillToDo
import org.junit.Assert.assertEquals
import org.junit.Test

/** Bewaarde foto's die nog niet zijn omgezet blijven in beeld, ook na de zeven dagen. */
class StillToDoTest {
    private val lr = "Pictures/AdobeLightroom/"
    private val since = 9_000_000L
    private val jpg = MediaItem(1, "IMG20261210101010.jpg", "DCIM/Camera/", 5_000_000, 1_000_000, 1_000_555, 4000, 3000, "image/jpeg")
    private val raw = MediaItem(2, "IMG20261210101011.dng", "DCIM/Camera/", 60_000_000, 1_000_000, 1_001_555, 4000, 3000, "image/x-adobe-dng")

    private fun inView(vararg older: MediaItem, outputs: List<Output> = emptyList(), lines: Set<String> = emptySet(), shown: Set<Long> = emptySet()) =
        StillToDo.inView(older.toList(), outputs, lines, lr, since, shown)

    private fun copy(id: Long, name: String, item: MediaItem, added: Long, inFolder: Boolean = true) = Output(id, name, item.dateTakenMs, inFolder, added)

    @Test fun `bewaard en nooit omgezet blijft in beeld`() {
        assertEquals(listOf(jpg, raw), inView(jpg, raw))
    }

    @Test fun `lang geleden omgezet is uit beeld`() {
        val old = copy(70, "IMG20261210101010-HDR.jpg", jpg, added = 2_000_000)
        assertEquals(emptyList<MediaItem>(), inView(jpg, outputs = listOf(old), lines = setOf(DoneLedger.line(jpg, 70))))
        // Ook als alleen de naam in de map het zegt (omgezet vóór versie 0.2.0).
        assertEquals(emptyList<MediaItem>(), inView(jpg, outputs = listOf(old)))
    }

    @Test fun `is de kopie later verwijderd, dan komt een oude foto niet terug`() {
        assertEquals(emptyList<MediaItem>(), inView(jpg, lines = setOf(DoneLedger.line(jpg, 70))))
        assertEquals(emptyList<MediaItem>(), inView(raw, lines = setOf(DoneLedger.line(raw, 71))))
        // Een regel van 0.2.0 noemt geen kopie, maar zegt wel dat de foto ooit is omgezet.
        assertEquals(emptyList<MediaItem>(), inView(jpg, lines = setOf(DoneLedger.key(jpg))))
    }

    @Test fun `pas omgezet blijft nog een week staan, voor Originelen opruimen`() {
        val fresh = copy(70, "IMG20261210101010-HDR.jpg", jpg, added = since + 1)
        assertEquals(listOf(jpg), inView(jpg, outputs = listOf(fresh)))
        val moved = copy(70, "anders.jpg", jpg, added = since + 1, inFolder = false)
        assertEquals(listOf(jpg), inView(jpg, outputs = listOf(moved), lines = setOf(DoneLedger.line(jpg, 70))))
        // Een ander bestand dat na het wissen van de mediadatabase hetzelfde nummer kreeg, telt niet.
        val other = Output(70, "anders.jpg", 5_000_000, false, since + 1)
        assertEquals(emptyList<MediaItem>(), inView(jpg, outputs = listOf(other), lines = setOf(DoneLedger.line(jpg, 70))))
    }

    @Test fun `wat al in beeld was blijft tot de app opnieuw opent`() {
        assertEquals(listOf(jpg), inView(jpg, lines = setOf(DoneLedger.line(jpg, 70)), shown = setOf(1)))
    }

    @Test fun `wat uit beeld is door zijn leeftijd wordt alsnog onthouden`() {
        // Omgezet door een oude versie: de kopie staat er nog, maar er is geen regel. Zonder regel kwam de foto terug zodra de kopie weg is.
        val old = copy(70, "IMG20261210101010.jpg", jpg, added = 2_000_000)
        val snapshot = Snapshot(emptyList(), emptyMap(), listOf(old), lr, since, older = listOf(jpg))
        assertEquals(setOf(DoneLedger.line(jpg, 70)), DoneLedger.fromFolder(snapshot, setOf(jpg.name)))
    }

    private fun photos(items: List<MediaItem>, skipped: Set<String> = emptySet(), done: Set<String> = emptySet()): List<Photo> =
        Classifier.classify(items, emptyMap(), skipped, setOf(jpg.name), done, lr)

    private val export = MediaItem(3, "IMG20261210101010.jpg", lr, 4_000_000, 1_000_000, 1_000_555, 4000, 3000, "image/jpeg")
    private val edit = MediaItem(4, "IMG_20261210_111111.jpg", "DCIM/Camera/", 4_000_000, 1_000_000, 1_200_555, 4000, 3000, "image/jpeg")

    @Test fun `bewerkingen die meegaan worden onthouden, een camera-foto staat al op de bewaarlijst`() {
        assertEquals(setOf(StillToDo.line(export), StillToDo.line(edit)), StillToDo.waiting(emptySet(), photos(listOf(jpg, export, edit))))
    }

    @Test fun `omgezet of uitgezet hoeft een bewerking niet meer te blijven`() {
        val before = setOf(StillToDo.line(export), StillToDo.line(edit))
        val now = photos(listOf(jpg, export, edit), skipped = setOf(edit.name), done = setOf("IMG20261210101010-lr.jpg"))
        assertEquals(Status.Done, now.first { it.item.id == 3L }.status)
        assertEquals(emptySet<String>(), StillToDo.waiting(before, now))
    }

    @Test fun `een mislukte lezing vergeet geen bewerking die nog mee moet`() {
        val before = setOf(StillToDo.line(export))
        assertEquals(before, StillToDo.waiting(before, emptyList()))
        assertEquals(setOf(3L), StillToDo.waitingIds(before + "kapot"))
    }
}
