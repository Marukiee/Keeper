package nl.markmaaktmedia.keeper.scan

/**
 * Wat in beeld blijft terwijl het ouder is dan de zeven dagen waar de scanner naar kijkt. Een bewaarde foto die nog niet was omgezet verdween na een week
 * uit de galerij en werd dan ook stil overgeslagen (Mark, 2026-12-24: "in beeld houden" tot hij is omgezet).
 *
 * Er zijn twee ingangen. Een camera-foto staat op de bewaarlijst, want bewaren is een keuze. Een Lightroom-export of Galerij-bewerking gaat uit zichzelf mee en
 * staat op geen lijst; die telt alleen als hij binnen de week in beeld was en toen meeging ([waiting]). Zonder die lijst kwam met deze regel ineens de hele
 * Lightroom-map terug.
 */
object StillToDo {
    /**
     * Welke van [older] (bewaard of wachtend, van vóór [sinceMs]) in beeld horen: wat Keeper nog nooit heeft omgezet, en wat pas is omgezet, zodat Originelen
     * opruimen er nog een week bij kan.
     *
     * Hier telt of er ooit een kopie is gemaakt, en niet zoals bij [DoneLedger.stillThere] of die er nog staat. De bewaarlijst wordt nooit opgeschoond, dus
     * anders kwam na het leegmaken van de Keeper-map (door Mark, of door Immich dat ruimte vrijmaakt) alles van de afgelopen maanden terug en ging het
     * nog een keer mee. Binnen de zeven dagen blijft een foto met een verwijderde kopie gewoon weer aan de beurt.
     *
     * @param shown wat sinds het openen van de app al in beeld was; dat blijft, zodat een foto niet onder je handen verdwijnt als je hem omzet of uitzet.
     */
    fun inView(older: List<MediaItem>, outputs: List<Output>, doneLines: Set<String>, lightroomFolder: String, sinceMs: Long, shown: Set<Long> = emptySet()): List<MediaItem> {
        val made = DoneLedger.copies(doneLines)
        val byId = outputs.associateBy { it.id }
        val byName = outputs.filter { it.inFolder }.groupBy { it.name.lowercase() }
        return older.filter { item ->
            if (item.id in shown) return@filter true
            val remembered = made[DoneLedger.key(item)]
            val copies = remembered.orEmpty().mapNotNull(byId::get).filter { DoneLedger.sameMoment(item, it) } +
                OutputName.candidates(item, lightroomFolder).flatMap { byName[it.lowercase()].orEmpty() }
            if (remembered == null && copies.isEmpty()) true else copies.any { it.addedMs >= sinceMs }
        }
    }

    /**
     * De bewerkingen die nog mee moeten, als regels `id|naam`, bijgewerkt met wat er nu in beeld is. Wat er niet bij staat (een mislukte lezing) blijft zoals
     * het was. De naam hoort erbij omdat Android na het wissen van de mediadatabase opnieuw begint te nummeren.
     */
    fun waiting(before: Set<String>, photos: List<Photo>): Set<String> =
        before - photos.map { line(it.item) }.toSet() + photos.filter { it.defaultsOn && it.goesAlong }.map { line(it.item) }

    fun line(item: MediaItem): String = "${item.id}|${item.name}"

    fun waitingIds(lines: Set<String>): Set<Long> = lines.mapNotNull { it.substringBefore('|').toLongOrNull() }.toSet()
}
