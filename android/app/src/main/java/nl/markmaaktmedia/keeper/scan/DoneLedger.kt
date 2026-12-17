package nl.markmaaktmedia.keeper.scan

/**
 * Wat Keeper al eens heeft klaargemaakt, los van wat er nu nog in de uitvoermap staat. Alleen naar de map kijken is niet genoeg: wie een uitvoer in de
 * Oppo-bewerker opslaat krijgt een bestand met een andere naam ervoor terug, en wat na de back-up van de telefoon is gehaald of verplaatst staat er ook
 * niet meer. Het origineel telde dan weer als nieuw en ging een tweede keer mee.
 *
 * Een regel is `grootte|naam` van het origineel. De grootte hoort erbij omdat een Lightroom-export dezelfde naam heeft als de foto waar hij van komt, en
 * een nieuwe export onder de oude naam een ander bestand is. De naam staat achteraan, want alleen die kan een `|` bevatten.
 */
object DoneLedger {
    fun key(item: MediaItem): String = "${item.size}|${item.name}"

    /**
     * De regels voor wat volgens de uitvoermap klaar is. Zo komt ook in de lijst wat een oudere versie van Keeper omzette, zolang de uitvoer er nog staat.
     * Een RAW telt hier alleen als hij bewaard is (zie [Classifier.classify]): de naam in de map kan ook van een JPG komen.
     */
    fun fromFolder(snapshot: Snapshot, kept: Set<String>): Set<String> =
        Classifier.classify(snapshot.items, snapshot.probes, emptySet(), kept, snapshot.doneNames, snapshot.lightroomFolder)
            .filter { it.status == Status.Done }.map { key(it.item) }.toSet()
}
