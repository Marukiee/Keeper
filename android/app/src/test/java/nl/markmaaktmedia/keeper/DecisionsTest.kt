package nl.markmaaktmedia.keeper

import nl.markmaaktmedia.keeper.scan.Classifier
import nl.markmaaktmedia.keeper.scan.Decisions
import nl.markmaaktmedia.keeper.scan.MediaItem
import nl.markmaaktmedia.keeper.scan.Photo
import nl.markmaaktmedia.keeper.scan.Status
import nl.markmaaktmedia.keeper.scan.editsSwitchedOff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bewaren en niet bewaren: van de tik op de foto tot wat er de volgende keer meegaat. */
class DecisionsTest {
    private val lr = "Pictures/AdobeLightroom/"
    private fun item(id: Long, name: String, path: String = "DCIM/Camera/", taken: Long = 0) =
        MediaItem(id, name, path, 5_000_000, 1_000, taken, 4000, 3000, if (name.endsWith(".dng")) "image/x-adobe-dng" else "image/jpeg")

    // Een export heet hetzelfde als de camera-JPG waar hij van komt.
    private val jpg = item(1, "IMG20261217101010.jpg")
    private val export = item(2, jpg.name, lr)
    private val raw = item(3, "IMG20261217101020.dng")
    private val rawExport = item(4, "IMG20261217101020.jpg", lr)
    private val edit = item(5, "IMG_20261217_111111.jpg", taken = 555)
    private val all = listOf(jpg, export, raw, rawExport, edit)
    /** De kopieën van alles wat een bewerking is: die zijn dus klaar. */
    private val copies = setOf("IMG20261217101010-lr.jpg", "IMG20261217101020-lr.jpg", edit.name)

    private fun photos(d: Decisions, done: Set<String> = copies, items: List<MediaItem> = all) =
        Classifier.classify(items, emptyMap(), d.skipped, d.kept, done, lr, d.rejected)
    private fun photo(d: Decisions, item: MediaItem, done: Set<String> = copies, items: List<MediaItem> = all): Photo = photos(d, done, items).first { it.item.id == item.id }
    private fun Decisions.keep(item: MediaItem, done: Set<String> = copies) = select(listOf(photo(this, item, done)), true)
    private fun Decisions.unkeep(item: MediaItem, done: Set<String> = copies) = select(listOf(photo(this, item, done)), false)
    private fun Decisions.reject(item: MediaItem, done: Set<String> = copies) = reject(listOf(photo(this, item, done)))
    private fun Decisions.undo(item: MediaItem, done: Set<String> = copies) = undoReject(listOf(photo(this, item, done)))

    @Test fun `alleen het origineel bewaren houdt het origineel bewaard als de export al klaar is`() {
        // Wat de keuze "Origineel" doet: het origineel aan, de bewerking weg.
        val d = Decisions().keep(jpg).reject(export)
        assertTrue(photo(d, jpg).goesAlong)
        assertTrue(photo(d, export).discarded); assertFalse(photo(d, export).kept)
    }

    @Test fun `een klare export bewaren neemt het origineel niet mee`() {
        val d = Decisions().keep(export)
        assertFalse(photo(d, jpg).goesAlong)
        assertTrue(photo(d, export).kept); assertFalse(photo(d, export).discarded)
        // En weer uitzetten laat een bewaard origineel met rust.
        val both = Decisions().keep(jpg).keep(export).unkeep(export)
        assertTrue(photo(both, jpg).goesAlong); assertFalse(photo(both, export).kept)
    }

    @Test fun `een klare bewerking die niet bewaard is gaat ook niet mee als zijn kopie weg is`() {
        for (item in listOf(export, rawExport, edit)) {
            val d = Decisions().reject(item)
            assertEquals(Status.Done, photo(d, item).status); assertTrue(photo(d, item).discarded)
            val gone = photo(d, item, done = emptySet())
            assertEquals(Status.Skipped, gone.status); assertFalse(gone.goesAlong); assertTrue(gone.discarded)
        }
    }

    @Test fun `bewaren en terugdraaien halen een klare bewerking weer van de uitzetlijst`() {
        for (item in listOf(export, rawExport, edit)) {
            val kept = Decisions().reject(item).keep(item)
            assertTrue(photo(kept, item).kept); assertFalse(photo(kept, item).discarded)
            assertTrue(photo(kept, item, done = emptySet()).goesAlong)
            // Het kruisje of het vinkje weer weghalen: geen keuze meer, dus ook weer zoals het begon.
            for (d in listOf(Decisions().reject(item).undo(item), kept.unkeep(item))) {
                assertFalse(photo(d, item).kept); assertFalse(photo(d, item).discarded)
                assertTrue(photo(d, item, done = emptySet()).goesAlong)
            }
            // Na bewaren alsnog niet bewaren: het kruisje wint.
            assertTrue(photo(kept.reject(item), item).discarded)
        }
    }

    @Test fun `een bewerking die nog niet klaar is werkt zoals altijd`() {
        val none = emptySet<String>()
        val off = Decisions().unkeep(export, none)
        assertEquals(Status.Skipped, photo(off, export, none).status); assertFalse(photo(off, export, none).discarded)
        assertEquals(emptySet<String>(), off.kept)
        assertTrue(photo(Decisions().reject(export, none), export, none).discarded)
        assertTrue(photo(off.keep(export, none), export, none).goesAlong)
        // Aanzetten is hier geen vinkje voor later: is hij straks klaar, dan staat er niets op de tegel.
        assertFalse(photo(off.keep(export, none), export).kept)
    }

    @Test fun `keuzes van voor deze versie blijven zichtbaar en terug te draaien`() {
        // Het vinkje van een klare bewerking stond tot v0.2.3 onder de gewone naam.
        for (item in listOf(rawExport, edit)) {
            val old = Decisions(kept = setOf(item.name))
            assertTrue(photo(old, item).kept)
            assertFalse(photo(old.unkeep(item), item).kept)
            assertTrue(photo(old.reject(item), item).discarded)
            assertTrue(photo(Decisions(rejected = setOf(item.name)), item).discarded)
        }
        // Heet er ook een camera-foto zo, dan is de naam van die foto: een keuze op de export haalt hem niet weg.
        val old = Decisions(kept = setOf(jpg.name))
        assertTrue(photo(old, jpg).goesAlong)
        assertEquals(setOf(jpg.name), old.reject(export).kept)
    }

    @Test fun `de kop van de galerij telt een klare bewerking alleen met een kruisje`() {
        fun notKept(d: Decisions) = photos(d).filter { it.reviewable }.count { it.discarded }
        fun toReview(d: Decisions) = photos(d).filter { it.reviewable }.count { !it.kept && !it.discarded }
        assertEquals(0, notKept(Decisions())); assertEquals(2, toReview(Decisions()))
        val d = Decisions().reject(rawExport)
        assertEquals(1, notKept(d)); assertEquals(2, toReview(d))
        assertEquals(0, notKept(Decisions().keep(rawExport))); assertEquals(2, toReview(Decisions().keep(rawExport)))
        // Een uitgezette bewerking die nog niet klaar is telde nooit mee.
        assertEquals(0, photos(Decisions().reject(rawExport, emptySet()), done = emptySet()).filter { it.reviewable }.count { it.discarded })
    }

    @Test fun `de bewerkte versie kiezen zet een uitgezette bewerking weer aan`() {
        val none = emptySet<String>()
        // Selectie wissen zet wat uit zichzelf meegaat op de uitzetlijst.
        val cleared = Decisions(skipped = setOf(export.name, rawExport.name))
        for ((original, itsExport) in listOf(jpg to export, raw to rawExport)) {
            val asked = listOf(photo(cleared, original, none))
            assertTrue(asked.single().askBeforeKeeping)
            val edits = asked.editsSwitchedOff(photos(cleared, none))
            // Eerst de bewerking aan, dan het origineel weg: andersom zou een export het kruisje van zijn JPG weghalen, want ze heten hetzelfde.
            val edited = cleared.select(edits, true).reject(asked)
            assertTrue(photo(edited, itsExport, none).goesAlong)
            assertFalse(photo(edited, original, none).goesAlong); assertTrue(photo(edited, original, none).discarded)
            val both = cleared.select(asked + edits, true)
            assertTrue(photo(both, itsExport, none).goesAlong); assertTrue(photo(both, original, none).goesAlong)
        }
    }

    @Test fun `alleen een uitgezette bewerking van die foto gaat weer aan`() {
        val cleared = Decisions(skipped = setOf(export.name, rawExport.name))
        // Klaar, of nog gewoon aan: daar verandert niets aan.
        assertEquals(emptyList<Photo>(), listOf(photo(cleared, jpg)).editsSwitchedOff(photos(cleared)))
        assertEquals(emptyList<Photo>(), listOf(photo(Decisions(), jpg, emptySet())).editsSwitchedOff(photos(Decisions(), emptySet())))
        assertEquals(listOf(export.id), listOf(photo(cleared, jpg, emptySet())).editsSwitchedOff(photos(cleared, emptySet())).map { it.item.id })
    }
}
