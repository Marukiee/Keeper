package nl.markmaaktmedia.keeper.scan

/**
 * Wat Mark per foto koos, als de drie lijsten met namen die bewaard worden. Zuiver: elke keuze geeft nieuwe lijsten terug.
 *
 * @param kept camera-foto's (JPG en RAW) die bewaard zijn; die staan standaard uit. Ook het vinkje van een bewerking die al klaar is, onder [editKey].
 * @param skipped Lightroom-exports en Galerij-bewerkingen die uitgezet zijn; die staan standaard aan ([Photo.defaultsOn]).
 * @param rejected wat een kruisje heeft.
 */
data class Decisions(val kept: Set<String> = emptySet(), val skipped: Set<String> = emptySet(), val rejected: Set<String> = emptySet()) {
    /** Zet foto's aan of uit. Wie weer bewaard wordt, is niet langer weggedaan. */
    fun select(photos: List<Photo>, on: Boolean): Decisions {
        val exclude = photos.filter { it.defaultsOn }
        return if (on) Decisions(
            // Een bewerking die nog meegaat heeft geen vinkje nodig: die gaat uit zichzelf al mee.
            kept = kept + photos.filter { !it.defaultsOn || it.status == Status.Done }.map { it.keptKeys.first() },
            skipped = skipped - exclude.names(),
            rejected = rejected - photos.names(),
        )
        // Het vinkje weghalen bij een bewerking die al klaar is draait alleen die keuze terug. Op de uitzetlijst zou hij niet meer meegaan als zijn kopie weg is.
        else copy(kept = kept - photos.keys(), skipped = skipped + exclude.filter { it.status != Status.Done }.names())
    }

    /**
     * Bewust niet bewaren (de kruisknop in Bekijken): gaat niet mee en krijgt een kruisje, om te zien dat je er al naar gekeken hebt.
     * Het verschil met gewoon uitgezet is alleen het kruisje; Opruimen verandert er niet van.
     */
    fun reject(photos: List<Photo>) =
        Decisions(kept - photos.keys(), skipped + photos.filter { it.defaultsOn }.names(), rejected + photos.names())

    /**
     * Het kruisje weer weghalen (nog een keer op "niet bewaren" tikken). Wat standaard aanstaat (Lightroom-export, Galerij-bewerking) gaat
     * dan ook weer aan; de rest blijft niet bewaard, maar zonder kruisje.
     */
    fun undoReject(photos: List<Photo>) = copy(skipped = skipped - photos.filter { it.defaultsOn }.names(), rejected = rejected - photos.names())

    private fun List<Photo>.names() = map { it.item.name }.toSet()
    private fun List<Photo>.keys() = flatMap { it.keptKeys }.toSet()

    companion object {
        /**
         * Onder welke naam het vinkje van een klare Lightroom-export of Galerij-bewerking op de bewaarlijst staat. Een export heet hetzelfde als de
         * camera-JPG waar hij van komt, dus onder de gewone naam zou de keuze ook voor die foto gelden. Een bestandsnaam heeft nooit een schuine streep.
         */
        fun editKey(name: String) = EDIT + name

        fun isEditKey(key: String) = key.startsWith(EDIT)

        private const val EDIT = "edit/"
    }
}

/**
 * Welke bewerkingen van deze originelen nu uitstaan, uit [all]. Kiest Mark in de vraag bij een origineel voor de bewerkte versie (of allebei), dan gaan die
 * weer aan, anders ging er niets mee. Een bewerking die al klaar is, blijft zoals hij is.
 */
fun List<Photo>.editsSwitchedOff(all: List<Photo>): List<Photo> {
    val ids = flatMap { it.editIds }.toSet()
    return all.filter { it.item.id in ids && it.status == Status.Skipped }
}
