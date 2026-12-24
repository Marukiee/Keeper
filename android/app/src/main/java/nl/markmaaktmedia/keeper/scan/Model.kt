package nl.markmaaktmedia.keeper.scan

/** Eén bestand uit MediaStore, zonder Android-types zodat de logica op de JVM te testen is. */
data class MediaItem(
    val id: Long,
    val name: String,
    /** Zoals MediaStore het geeft: "DCIM/Camera/", met schuine streep erachter. */
    val relativePath: String,
    val size: Long,
    val dateAddedMs: Long,
    val dateTakenMs: Long,
    val width: Int,
    val height: Int,
    val mime: String,
    /** Hartje uit MediaStore. Alleen wat de Galerij daar zelf zet, zie IS_FAVORITE. */
    val isFavorite: Boolean = false,
) {
    val isDng get() = name.endsWith(".dng", ignoreCase = true) || mime == "image/x-adobe-dng"
    val isJpeg get() = mime == "image/jpeg"
    val baseName get() = name.substringBeforeLast('.').lowercase()
    val megapixels get() = width.toLong() * height / 1_000_000.0
}

/** Wat de kop van een JPEG zegt over HDR, en of er een filmpje achter de foto zit ([hasVideo], een live foto). Per bestand vastgesteld, nooit aangenomen. */
data class Probe(val hasGainMap: Boolean, val hasMpf: Boolean = false, val width: Int = 0, val height: Int = 0, val hasVideo: Boolean = false)

enum class Status {
    /** JPG met gain map: wordt omgezet naar SDR. */
    Convert,
    /** JPG zonder HDR: gaat mee zoals hij is. */
    AsIs,
    /** Export uit Lightroom: gaat mee zoals hij is, nooit opnieuw gecomprimeerd. */
    LightroomExport,
    /** Kopie bewerkt in de Galerij (IMG_YYYYMMDD_HHMMSS.jpg): gaat mee zoals hij is. */
    GalleryEdit,
    /** RAW zonder bewerking: wacht op Mark. */
    NeedsEdit,
    /** RAW waarvan de camera-versie (IFD0 van de DNG, filter erop, eigen gain map) wordt gebruikt. */
    CameraVersion,
    /** RAW met een Lightroom-export ernaast: de RAW zelf blijft liggen. */
    RawEdited,
    /** Origineel waarvan een Galerij-bewerking bestaat: het origineel blijft liggen. */
    OriginalReplaced,
    /** Camera-JPG waarvan een Lightroom-export bestaat: het origineel blijft liggen en Opruimen laat het staan. */
    OriginalExported,
    /** Camera-JPG die Mark niet bewaard heeft: gaat niet mee en kan met Opruimen naar de prullenbak. */
    NotKept,
    /** Lightroom-export of Galerij-bewerking die Mark zelf uitzet: gaat niet mee, blijft altijd staan. */
    Skipped,
    Done,
}

/**
 * Bestaat er een bewerking van dit bestand? Los van [Status]: ook een bewaarde foto (die dus meegaat) blijft "bewerkt" heten,
 * zodat de tegel laat zien dat er ook een Lightroom-export of Galerij-kopie van is.
 */
enum class Edit { None, Exported, Replaced }

data class Photo(
    val item: MediaItem,
    val status: Status,
    val hdr: Boolean,
    val rejected: Boolean = false,
    val edit: Edit = Edit.None,
    /** Welke bestanden de bewerking zijn (de Lightroom-export of Galerij-kopie), als [edit] niet [Edit.None] is. */
    val editIds: List<Long> = emptyList(),
    /**
     * Alleen bij [Status.Done]: Mark heeft deze foto bewaard (een van de [keptKeys] op de bewaarlijst). Een foto die klaar is gaat niet meer mee, maar je kunt hem wel
     * bewaren of niet bewaren: dat is alleen een keuze die zichtbaar blijft, er wordt niets opnieuw omgezet (dat is "nieuwe versie maken").
     */
    val markedKept: Boolean = false,
    /**
     * Alleen bij [Status.Done]: er is nog een kopie ([DoneLedger]), maar niet meer onder de eigen naam in de uitvoermap (bewerkt in de Galerij of
     * verplaatst). De foto gaat niet vanzelf nog een keer mee.
     */
    val outputElsewhere: Boolean = false,
    /** Gebruikt de uitzetlijst: een Lightroom-export of Galerij-bewerking staat standaard aan, en blijft dat ook als hij klaar is. De rest staat standaard uit. */
    val defaultsOn: Boolean = status == Status.LightroomExport || status == Status.GalleryEdit || status == Status.Skipped,
    /** Onder welke namen Bewaren van deze foto op de bewaarlijst kan staan; een nieuwe keuze komt onder de eerste. Zie [Decisions.editKey]. */
    val keptKeys: List<String> = listOf(item.name),
    /** Een live foto: de omzetting neemt het filmpje niet mee, dus het origineel blijft altijd staan (zie `OriginalsHiding`). */
    val hasVideo: Boolean = false,
) {
    /** Gaat mee naar de uitvoermap. */
    val goesAlong get() = status in ALONG
    /** Moet door de HDR-naar-SDR-conversie. */
    val needsConversion get() = status == Status.Convert || status == Status.CameraVersion || (status == Status.GalleryEdit && hdr)
    /** Kan Mark deze kiezen, bewaren of niet bewaren? Alles, ook wat al klaar is: de keuze blijft dan zichtbaar maar er wordt niets opnieuw omgezet. */
    val selectable get() = status in SELECTABLE
    /** Aan betekent: gaat mee. Dat is het vinkje in de galerij. */
    val selected get() = goesAlong
    /** Bewaard: gaat mee, of (bij een foto die al klaar is) door Mark bewaard. Dat is het groene vinkje rechtsonder op de tegel. */
    val kept get() = goesAlong || (status == Status.Done && markedKept)
    /**
     * Bestaat er al een bewerkte versie (die meegaat) terwijl dit origineel zelf niet bewaard is? Bewaren zou dan een tweede versie van dezelfde
     * foto geven (de camera-versie naast de Lightroom-export), dus daar vraagt de app eerst naar.
     */
    val askBeforeKeeping get() = edit != Edit.None && !goesAlong
    /** Bewust niet bewaard (kruisknop): krijgt een kruisje in de galerij. */
    val discarded get() = rejected && selectable && !kept
    /**
     * Mag Opruimen deze naar de prullenbak sturen? Alleen camera-JPG's die niet bewaard zijn en geen favoriet.
     * RAW's, Lightroom-exports, Galerij-bewerkingen en originelen daarvan blijven altijd staan.
     */
    val cleanable get() = status == Status.NotKept && !item.isFavorite
    /**
     * Telt mee bij "te bekijken" en "niet bewaard" in de kop van de galerij: alleen wat Mark zelf beoordeelt, dus camera-JPG's en RAW's en niet de
     * Lightroom-exports. Wat al klaar is hoeft niet meer bekeken te worden, ook al is het te kiezen; heeft Mark het toch bewaard of niet bewaard, dan telt
     * die keuze mee.
     */
    val reviewable get() = selectable && if (status == Status.Done) kept || discarded else !defaultsOn
    /** Wanneer genomen; zonder opnametijd de tijd dat het bestand erbij kwam. */
    val takenMs get() = item.dateTakenMs.takeIf { it > 0 } ?: item.dateAddedMs

    companion object {
        private val ALONG = setOf(Status.Convert, Status.AsIs, Status.LightroomExport, Status.GalleryEdit, Status.CameraVersion)
        /** Alles. Ook een RAW of JPG mét bewerking is te kiezen: bewaren (de camera-versie gaat dan ook mee), niet bewaren of weggooien; en wat klaar is ook. */
        private val SELECTABLE = ALONG + Status.NeedsEdit + Status.Skipped + Status.NotKept + Status.RawEdited + Status.OriginalReplaced + Status.OriginalExported + Status.Done
    }
}

/** Het getal bij "Vandaag". Groottes zijn schattingen: de echte komen na de conversie. */
data class Summary(
    val count: Map<Status, Int>,
    val goingCount: Int,
    val currentBytes: Long,
    val expectedBytes: Long,
) {
    val savedBytes get() = (currentBytes - expectedBytes).coerceAtLeast(0)
}

/**
 * Wat er van een dag blijft staan bij Opruimen, voor de vraag vooraf. Wat er weggaat bepaalt [Photo.cleanable], niet dit.
 *
 * @param nothingKept er is die dag nog niets bewaard of omgezet: dan waarschuwt de vraag. Een export die uit zichzelf meegaat is geen keuze van Mark.
 */
data class CleanupStays(val kept: Int, val favorites: Int, val exports: Int, val raws: Int, val nothingKept: Boolean) {
    companion object {
        fun of(day: List<Photo>): CleanupStays {
            // Wat al klaar is blijft ook staan en is bekeken, dus dat telt mee zoals het voor het omzetten meetelde.
            val (exports, rest) = day.partition { it.defaultsOn && it.status != Status.GalleryEdit }
            return CleanupStays(
                kept = rest.count { (it.goesAlong || it.status == Status.Done) && !it.item.isDng },
                favorites = day.count { it.status == Status.NotKept && it.item.isFavorite },
                exports = exports.size,
                raws = day.count { it.item.isDng },
                nothingKept = day.none { it.status == Status.Done || (it.goesAlong && it.status != Status.LightroomExport) },
            )
        }
    }
}

/**
 * De drie sterktes uit fase 0 (belichting, knie). Hier alleen als keuze met uitleg; de berekening zelf komt in fase 2.
 * Gemeten op de tuinfoto: pixels op wit 1,7% bij normaal, 1,1% bij lichten-behouden.
 */
enum class ToneMap(val id: String, val exposure: Double, val knee: Double) {
    Licht("licht", 1.00, 0.60),
    Normaal("normaal", 0.90, 0.45),
    LichtenBehouden("lichten-behouden", 0.80, 0.40);

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } ?: Normaal }
}

/** Bits per pixel van jpegli per kwaliteit, gemeten op de 50 MP-tuinfoto van fase 0. */
object JpegQuality {
    val options = listOf(90, 93, 94, 95)
    fun bitsPerPixel(q: Int): Double = when {
        q <= 85 -> 0.57
        q <= 90 -> 0.72
        q <= 93 -> 0.92
        q == 94 -> 1.0
        else -> 1.15
    }
}
