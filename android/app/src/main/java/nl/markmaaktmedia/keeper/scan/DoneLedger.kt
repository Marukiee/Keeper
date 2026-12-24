package nl.markmaaktmedia.keeper.scan

/** Een kopie die er nu staat. [inFolder] is onwaar als hij naar een andere map is verplaatst (dan vonden we hem op zijn id); [addedMs] is wanneer hij erbij kwam. */
data class Output(val id: Long, val name: String, val takenMs: Long, val inFolder: Boolean = true, val addedMs: Long = 0)

/**
 * Welke kopie Keeper van welke foto maakte. Alleen naar de bestandsnaam kijken is niet genoeg: wie een kopie in de Oppo-bewerker opslaat krijgt er een
 * bestand met een andere naam voor terug, en een kopie kan naar een andere map verplaatst zijn. Het origineel telde dan weer als nieuw en ging een tweede
 * keer mee. Een foto blijft klaar zolang er nog een kopie van bestaat ([stillThere]); **is de kopie verwijderd, dan is de foto weer aan de beurt** (Mark,
 * 2026-12-17: zo hoort het, weggooien uit de map is hoe hij opnieuw begint).
 *
 * Een regel is `grootte|id van de kopie|naam` van het origineel. De grootte hoort erbij omdat een Lightroom-export dezelfde naam heeft als de foto waar
 * hij van komt, en een nieuwe export onder de oude naam een ander bestand is. Versie 0.2.0 schreef `grootte|naam`, zonder kopie: zo'n regel zegt alleen dat
 * de foto ooit is omgezet.
 */
object DoneLedger {
    private class Entry(val key: String, val outputId: Long?)

    /** Waar een foto aan te herkennen is: dit bestand, en niet elk bestand met dezelfde naam. */
    fun key(item: MediaItem): String = "${item.size}|${item.name}"

    fun line(item: MediaItem, outputId: Long): String = "${item.size}|$outputId|${item.name}"

    private fun parse(line: String): Entry {
        val p = line.split('|', limit = 3)
        val id = if (p.size == 3) p[1].toLongOrNull() else null
        return if (id == null) Entry(line, null) else Entry("${p[0]}|${p[2]}", id)
    }

    /** De kopieën uit de lijst, om op te zoeken of ze nog bestaan. */
    fun outputIds(lines: Set<String>): Set<Long> = lines.mapNotNull { parse(it).outputId }.toSet()

    /** Per foto (als [key]) die ooit is omgezet de kopieën die Keeper maakte, of ze er nog staan of niet. Leeg bij een regel van versie 0.2.0. */
    fun copies(lines: Set<String>): Map<String, List<Long>> = lines.map(::parse).groupBy({ it.key }, { it.outputId }).mapValues { (_, ids) -> ids.filterNotNull() }

    /** Is [output] van dit moment? De opnametijd erbij, want na het wissen van de mediadatabase begint Android opnieuw te nummeren. */
    fun sameMoment(item: MediaItem, output: Output): Boolean = output.takenMs / 1000 == item.takenMs() / 1000 || item.takenMs() == 0L

    /**
     * Van welke foto's (als [key]) staat er nog een kopie die Keeper maakte: onder welke naam of in welke map ook, of vervangen door een bewerking in de
     * Galerij? De Galerij geeft die een nieuwe naam (`IMG_<datum>_<tijd>.jpg`) en laat de opnametijd staan. Een Galerij-bewerking die Keeper zelf in de map
     * zette heeft óók de opnametijd van het origineel, maar is daar geen vervanging van en telt dus niet.
     */
    fun stillThere(snapshot: Snapshot, lines: Set<String>): Set<String> {
        val entries = lines.map(::parse).groupBy({ it.key }, { it.outputId })
        val byId = snapshot.outputs.associateBy { it.id }
        val ours = outputIds(lines)
        val sources = snapshot.items.map { it.name.lowercase() }.toSet()
        val edits = snapshot.outputs.filter {
            it.inFolder && it.takenMs > 0 && it.id !in ours && Classifier.isGalleryEdit(it.name) && !OutputName.isTagged(it.name) && it.name.lowercase() !in sources
        }.map { it.takenMs }.toSet()
        return snapshot.items.filter { item ->
            val ids = entries[key(item)] ?: return@filter false
            ids.any { id -> byId[id]?.let { sameMoment(item, it) } == true } || item.takenMs() in edits
        }.map(::key).toSet()
    }

    private fun MediaItem.takenMs() = dateTakenMs.coerceAtLeast(0)

    /**
     * De regels voor wat volgens de uitvoermap klaar is. Zo komt ook in de lijst wat een oudere versie van Keeper omzette, zolang de kopie er nog staat.
     * Een RAW telt hier alleen als hij bewaard is (zie [Classifier.classify]): de naam in de map kan ook van een JPG komen. Ook wat door zijn leeftijd uit beeld
     * is telt mee ([Snapshot.older]), anders zou het na het verwijderen van zijn kopie als nooit omgezet terugkomen.
     */
    fun fromFolder(snapshot: Snapshot, kept: Set<String>): Set<String> {
        val byName = snapshot.outputs.filter { it.inFolder }.groupBy { it.name.lowercase() }
        return Classifier.classify((snapshot.items + snapshot.older).distinctBy { it.id }, snapshot.probes, emptySet(), kept, snapshot.doneNames, snapshot.lightroomFolder)
            .filter { it.status == Status.Done }
            .flatMap { p -> OutputName.candidates(p.item, snapshot.lightroomFolder).flatMap { byName[it.lowercase()].orEmpty() }.map { line(p.item, it.id) } }
            .toSet()
    }
}
