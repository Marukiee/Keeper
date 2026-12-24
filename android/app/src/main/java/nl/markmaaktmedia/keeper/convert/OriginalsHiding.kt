package nl.markmaaktmedia.keeper.convert

import nl.markmaaktmedia.keeper.scan.Classifier
import nl.markmaaktmedia.keeper.scan.OutputName
import nl.markmaaktmedia.keeper.scan.Photo
import nl.markmaaktmedia.keeper.scan.Status
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Een origineel dat naar de prullenbak mag zodra de uitvoer klopt (zie [OriginalsHider]): wat er van het origineel en van de uitvoer bekend was toen
 * de uitvoer klaar was. De controle vlak voor het verbergen vergelijkt hiermee wat er dan in MediaStore staat.
 *
 * @param hdr de uitvoer is een Ultra HDR-bestand (HDR behouden): de gain map moet er dan nog in zitten.
 * @param originalHdr het origineel heeft HDR. Alleen voor de vraag bij "Originelen opruimen" en niet in de bewaarde regel; na teruglezen is het dus onwaar.
 */
data class HideEntry(
    val originalId: Long, val name: String, val originalSize: Long, val outputId: Long, val outputSize: Long, val hdr: Boolean, val originalHdr: Boolean = false,
) {
    /** Met het origineel verdwijnt ook de HDR. Een foto die nooit HDR had en zo is gekopieerd, raakt niets kwijt. */
    val losesHdr: Boolean get() = originalHdr && !hdr

    /** Een RAW: die gaat alleen mee als Mark dat in de vraag zelf aanzet. */
    val isRaw: Boolean get() = name.endsWith(".dng", ignoreCase = true)

    /** Een regel voor de instellingen (een stringset in DataStore). De naam staat achteraan, want alleen die kan een `|` bevatten. */
    fun encode(): String = "$originalId|$originalSize|$outputId|$outputSize|${if (hdr) 1 else 0}|$name"

    companion object {
        fun decode(line: String): HideEntry? {
            val p = line.split('|', limit = 6)
            if (p.size != 6) return null
            return HideEntry(
                p[0].toLongOrNull() ?: return null, p[5], p[1].toLongOrNull() ?: return null,
                p[2].toLongOrNull() ?: return null, p[3].toLongOrNull() ?: return null, p[4] == "1",
            )
        }
    }
}

/** Een bestand in de uitvoermap. [takenMs] is 0 als MediaStore er geen opnametijd van heeft. */
data class OutputFile(val id: Long, val name: String, val size: Long, val takenMs: Long)

/** De regels voor welke originelen verborgen mogen worden. Zuiver, dus op de JVM te testen. */
object OriginalsHiding {
    /**
     * Mag het origineel van [photo], dat in een run met [how] is weggeschreven, na controle naar de prullenbak?
     *
     * Alleen camera-JPG's uit DCIM die Keeper in deze run zelf schreef (omgezet of byte voor byte gekopieerd) en die geen favoriet zijn. Nooit een RAW
     * (de camera-versie in de uitvoer vervangt de RAW niet), nooit een Lightroom-export of Galerij-bewerking (dat zijn Mark's eigen resultaten, ze
     * staan buiten DCIM en worden ook door Opruimen met rust gelaten), nooit een live foto (het filmpje zit niet in de uitvoer), en alleen als het een hele run was: bij "alleen deze foto" en "nieuwe versie" is
     * Mark nog aan het uitproberen en heeft hij het origineel nog nodig.
     */
    fun eligible(photo: Photo, how: How, wholeRun: Boolean): Boolean =
        wholeRun &&
            (how == How.Convert || how == How.Copy) &&
            (photo.status == Status.Convert || photo.status == Status.AsIs) &&
            photo.item.isJpeg && !photo.item.isDng &&
            photo.item.relativePath.startsWith("DCIM/") &&
            !photo.item.isFavorite && !photo.hasVideo

    /**
     * Mag het origineel van een foto die al klaar is op verzoek naar de prullenbak ("Originelen opruimen")? Dezelfde smalle regels als [eligible], zonder dat het
     * een hele run hoeft te zijn: alleen camera-JPG's uit DCIM die geen favoriet zijn, nooit een RAW, Lightroom-export, Galerij-bewerking of live foto, en niet als de uitvoer
     * niet meer onder zijn eigen naam in de map staat. Of die er echt is en klopt, controleert [OriginalsHider.verify] vlak voor het verbergen.
     */
    fun eligibleDone(photo: Photo): Boolean = isDone(photo) && photo.item.isJpeg && !photo.item.isDng && !photo.hasVideo && !Classifier.isGalleryEdit(photo.item.name)

    /**
     * Mag deze RAW op verzoek mee met "Originelen opruimen"? Alleen als Mark de schakelaar in de vraag zelf aanzet (2026-12-17, zijn keuze): de kopie is de
     * camera-versie als JPG, dus na het legen van de prullenbak is bewerken vanuit de RAW voorbij. Nooit vanzelf na een run ([eligible]).
     */
    fun eligibleDoneRaw(photo: Photo): Boolean = isDone(photo) && photo.item.isDng

    /**
     * Voor "Originelen opruimen": van elk klaar origineel uit [photos] dat weg mag de uitvoer uit [outputs], de nieuwste als er meer zijn. "Klaar" gaat op de
     * bestandsnaam, en twee verschillende foto's kunnen hetzelfde heten (een uit DCIM/Camera en een uit Cshot): dan is er maar een van omgezet en zou de
     * andere zonder kopie in de prullenbak komen. Daarom telt een uitvoer met een andere opnametijd niet, en blijft een origineel staan als zijn uitvoer ook
     * van een andere foto kan zijn, tenzij de opnametijd er precies een aanwijst. Een JPG en een RAW van hetzelfde moment blijven zo allebei staan.
     */
    fun matchDone(photos: List<Photo>, outputs: List<OutputFile>, lightroomFolder: String): List<HideEntry> {
        val byName = outputs.groupBy { it.name.lowercase() }
        // Van alle foto's, ook wat zelf niet weg mag (een favoriet, een RAW die nog niet klaar is): daar kan de uitvoer net zo goed van zijn.
        val possible = photos.associate { p ->
            p.item.id to OutputName.candidates(p.item, lightroomFolder).flatMap { byName[it.lowercase()].orEmpty() }.filter { sameMoment(p, it) != false }
        }
        return photos.filter { eligibleDone(it) || eligibleDoneRaw(it) }.mapNotNull { p ->
            val out = possible.getValue(p.item.id).maxByOrNull { it.id } ?: return@mapNotNull null
            val claims = photos.filter { out in possible.getValue(it.item.id) }
            if (claims.size > 1 && claims.filter { sameMoment(it, out) == true }.singleOrNull() != p) return@mapNotNull null
            val hdr = out.name.substringBeforeLast('.').endsWith(OutputName.Tag.Hdr.suffix, ignoreCase = true)
            // Van een RAW wordt niet gelezen of hij HDR heeft; zijn camera-versie heeft dat, dus die telt mee.
            HideEntry(p.item.id, p.item.name, p.item.size, out.id, out.size, hdr, originalHdr = p.hdr || p.item.isDng)
        }
    }

    /** Zijn de foto en de uitvoer in dezelfde seconde genomen? Null als een van de twee tijden onbekend is. */
    private fun sameMoment(photo: Photo, output: OutputFile): Boolean? =
        if (photo.item.dateTakenMs <= 0 || output.takenMs <= 0) null else photo.item.dateTakenMs / 1000 == output.takenMs / 1000

    private fun isDone(photo: Photo) = photo.status == Status.Done && !photo.outputElsewhere && photo.item.relativePath.startsWith("DCIM/") && !photo.item.isFavorite

    /**
     * Kan de uitvoer (met [outW] x [outH]) dezelfde foto zijn als het origineel ([origW] x [origH])? Dezelfde verhouding (ook gedraaid: MediaStore telt breedte en
     * hoogte soms vóór de Exif-draaiing) en niet kleiner dan 40% van de pixels: Resolutie Automatisch bewaart een foto op de helft van de pixels, een miniatuur
     * of een andere foto telt niet.
     */
    fun outputMatches(outW: Int, outH: Int, origW: Int, origH: Int): Boolean {
        if (outW <= 0 || outH <= 0 || origW <= 0 || origH <= 0) return false
        val outAspect = max(outW, outH).toDouble() / min(outW, outH)
        val origAspect = max(origW, origH).toDouble() / min(origW, origH)
        val pixels = outW.toDouble() * outH / (origW.toDouble() * origH)
        return abs(outAspect / origAspect - 1) <= 0.01 && pixels in MIN_PIXEL_SHARE..1.05
    }

    private const val MIN_PIXEL_SHARE = 0.4
}
