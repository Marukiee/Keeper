package nl.markmaaktmedia.keeper

import nl.markmaaktmedia.keeper.scan.Classifier
import nl.markmaaktmedia.keeper.scan.DoneLedger
import nl.markmaaktmedia.keeper.scan.MediaItem
import nl.markmaaktmedia.keeper.scan.Output
import nl.markmaaktmedia.keeper.scan.Photo
import nl.markmaaktmedia.keeper.scan.Probe
import nl.markmaaktmedia.keeper.scan.Snapshot
import nl.markmaaktmedia.keeper.scan.Status
import org.junit.Assert.assertEquals
import org.junit.Test

/** Wanneer is een foto klaar: zolang er een kopie van bestaat, en niet langer. */
class DoneLedgerTest {
    private val lr = "Pictures/AdobeLightroom/"
    private var next = 1L
    private fun item(name: String, taken: Long = 1_000_555, size: Long = 5_000_000, path: String = "DCIM/Camera/") =
        MediaItem(next++, name, path, size, 1_000, taken, 4000, 3000, if (name.endsWith(".dng")) "image/x-adobe-dng" else "image/jpeg")

    private fun snapshot(items: List<MediaItem>, vararg outputs: Output) = Snapshot(items, items.associate { it.id to Probe(true) }, outputs.toList(), lr, 0)

    /** Zoals de app het doet: de lijst, en daarna de indeling. Standaard is alles bewaard. */
    private fun photo(snapshot: Snapshot, lines: Set<String>, kept: Set<String> = snapshot.items.map { it.name }.toSet()): Photo = photos(snapshot, lines, kept).first()
    private fun photos(snapshot: Snapshot, lines: Set<String>, kept: Set<String> = snapshot.items.map { it.name }.toSet()) =
        Classifier.classify(snapshot.items, snapshot.probes, emptySet(), kept, snapshot.doneNames, lr, remembered = DoneLedger.stillThere(snapshot, lines))

    private val jpg = item("IMG20261217101010.jpg")
    private val made = Output(70, "IMG20261217101010-HDR.jpg", jpg.dateTakenMs)
    private val lines = setOf(DoneLedger.line(jpg, 70))

    @Test fun `staat de kopie er nog, dan is de foto klaar`() {
        val p = photo(snapshot(listOf(jpg), made), lines)
        assertEquals(Status.Done, p.status); assertEquals(false, p.outputElsewhere)
    }

    @Test fun `is de kopie verwijderd, dan gaat de foto weer mee`() {
        val p = photo(snapshot(listOf(jpg)), lines)
        assertEquals(Status.Convert, p.status); assertEquals(true, p.goesAlong)
        // Een RAW net zo, en die telt niet anders omdat er iets van is onthouden.
        val raw = item("IMG20261217101011.dng")
        assertEquals(Status.CameraVersion, photo(snapshot(listOf(raw)), setOf(DoneLedger.line(raw, 71))).status)
        assertEquals(Status.NeedsEdit, photo(snapshot(listOf(raw)), setOf(DoneLedger.line(raw, 71)), kept = emptySet()).status)
    }

    @Test fun `een regel van 0_2_0 houdt een foto niet klaar als de kopie weg is`() {
        val old = setOf(DoneLedger.key(jpg))
        assertEquals(Status.Convert, photo(snapshot(listOf(jpg)), old).status)
        assertEquals(Status.Done, photo(snapshot(listOf(jpg), made), old).status)
        // Wel als de Galerij de kopie verving door een bewerking.
        assertEquals(Status.Done, photo(snapshot(listOf(jpg), Output(80, "IMG_20261217_111111.jpg", jpg.dateTakenMs)), old).status)
    }

    @Test fun `bewerkt in de Galerij of verplaatst blijft klaar`() {
        val edited = photo(snapshot(listOf(jpg), Output(80, "IMG_20261217_111111.jpg", jpg.dateTakenMs)), lines)
        assertEquals(Status.Done, edited.status); assertEquals(true, edited.outputElsewhere)
        val moved = photo(snapshot(listOf(jpg), made.copy(inFolder = false)), lines)
        assertEquals(Status.Done, moved.status); assertEquals(true, moved.outputElsewhere)
    }

    @Test fun `een bewerking van een andere foto houdt deze niet klaar`() {
        assertEquals(Status.Convert, photo(snapshot(listOf(jpg), Output(80, "IMG_20261217_111111.jpg", jpg.dateTakenMs + 400)), lines).status)
        // Een foto die Keeper nooit omzette wordt er ook niet klaar van.
        assertEquals(Status.Convert, photo(snapshot(listOf(jpg), Output(80, "IMG_20261217_111111.jpg", jpg.dateTakenMs)), emptySet()).status)
    }

    @Test fun `een Galerij-bewerking die Keeper zelf in de map zette is geen vervanging van het origineel`() {
        // Origineel en bewerking gingen allebei mee; daarna is alleen de kopie van het origineel verwijderd.
        val edit = item("IMG_20261217_120000.jpg", taken = jpg.dateTakenMs)
        val copy = Output(81, edit.name, jpg.dateTakenMs)
        val both = photos(snapshot(listOf(jpg, edit), copy), lines + DoneLedger.line(edit, 81)).associate { it.item.name to it.status }
        assertEquals(Status.Convert, both[jpg.name]); assertEquals(Status.Done, both[edit.name])
        // Ook als de bewerking zelf al van de telefoon is, of als er nog geen regel met de kopie van is.
        assertEquals(Status.Convert, photo(snapshot(listOf(jpg), copy), lines + DoneLedger.line(edit, 81)).status)
        assertEquals(Status.Convert, photos(snapshot(listOf(jpg, edit), copy), lines).first { it.item.id == jpg.id }.status)
        assertEquals(Status.Convert, photo(snapshot(listOf(jpg), Output(82, "IMG_20261217_120000-HDR.jpg", jpg.dateTakenMs)), lines).status)
    }

    @Test fun `een tweede versie houdt de foto klaar als de eerste weg is`() {
        assertEquals(Status.Done, photo(snapshot(listOf(jpg), Output(90, "IMG20261217101010-2-HDR.jpg", jpg.dateTakenMs)), lines + DoneLedger.line(jpg, 90)).status)
    }

    @Test fun `een hergebruikt id van een andere foto telt niet`() {
        assertEquals(Status.Convert, photo(snapshot(listOf(jpg), Output(70, "vakantie.jpg", 9_999_000, inFolder = false)), lines).status)
    }

    @Test fun `een omgezette RAW blijft klaar, ook als hij niet meer bewaard is`() {
        val raw = item("IMG20261217101012.dng")
        val p = photo(snapshot(listOf(raw), Output(72, "IMG20261217101012-HDR.jpg", raw.dateTakenMs)), setOf(DoneLedger.line(raw, 72)), kept = emptySet())
        assertEquals(Status.Done, p.status); assertEquals(false, p.outputElsewhere)
    }

    @Test fun `de lijst gaat over een bestand en niet over elk bestand met die naam`() {
        val export = item(jpg.name, size = 2_000_000, path = lr); val again = item(jpg.name, size = 2_100_000, path = lr)
        val moved = Output(73, "IMG20261217101010-lr.jpg", jpg.dateTakenMs, inFolder = false)
        assertEquals(Status.Done, photo(snapshot(listOf(export), moved), setOf(DoneLedger.line(export, 73))).status)
        // Een nieuwe export onder de oude naam is nieuw werk.
        assertEquals(Status.LightroomExport, photo(snapshot(listOf(again), moved), setOf(DoneLedger.line(export, 73))).status)
    }

    @Test fun `wat nu in de map staat wordt met zijn kopie onthouden`() {
        val fresh = item("IMG2.jpg"); val keptRaw = item("IMG3.dng"); val otherRaw = item("IMG4.dng"); val export = item("IMG5.jpg", path = lr)
        val snapshot = snapshot(listOf(jpg, fresh, keptRaw, otherRaw, export), made, Output(71, "img3-hdr.JPG", 5), Output(72, "IMG4.jpg", 5), Output(73, "IMG5-lr.jpg", 5))
        assertEquals(setOf(DoneLedger.line(jpg, 70), DoneLedger.line(keptRaw, 71), DoneLedger.line(export, 73)), DoneLedger.fromFolder(snapshot, kept = setOf(keptRaw.name)))
    }
}
