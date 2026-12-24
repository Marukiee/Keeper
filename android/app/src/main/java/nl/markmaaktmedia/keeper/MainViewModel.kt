package nl.markmaaktmedia.keeper

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.keeper.convert.Resolution
import nl.markmaaktmedia.keeper.scan.Classifier
import nl.markmaaktmedia.keeper.scan.DoneLedger
import nl.markmaaktmedia.keeper.scan.JpegQuality
import nl.markmaaktmedia.keeper.scan.Photo
import nl.markmaaktmedia.keeper.scan.Snapshot
import nl.markmaaktmedia.keeper.scan.StillToDo
import nl.markmaaktmedia.keeper.scan.Summary

data class UiState(
    val loading: Boolean = true,
    val photos: List<Photo> = emptyList(),
    val summary: Summary = Summary(emptyMap(), 0, 0, 0),
    val sinceMs: Long = 0,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val snapshot = MutableStateFlow<Snapshot?>(null)

    /**
     * De keuzes van Mark liggen los van de scan: een veeg of een knop rekent alleen opnieuw, scant niet opnieuw. Dat rekenen gebeurt
     * buiten de hoofdthread, zodat een tik niet wacht op het doorlopen van alle foto's.
     */
    val state: StateFlow<UiState> = combine(snapshot, choices(), sizeEstimate()) { snap, choices, estimate ->
        if (snap == null) UiState() else {
            val photos = Classifier.classify(snap.items, snap.probes, choices.skipped, choices.kept, snap.doneNames, snap.lightroomFolder, choices.rejected, DoneLedger.stillThere(snap, choices.done))
            UiState(false, photos, Classifier.summarize(photos, estimate.bitsPerPixel, estimate.autoResolution, estimate.keepsHdr), snap.sinceMs)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, UiState())

    init {
        // Welke bewerkingen nog mee moeten, na elke scan en elke keuze: die vallen dan na zeven dagen niet uit beeld.
        viewModelScope.launch {
            state.collect { now ->
                try {
                    if (!now.loading) graph.prefs.setWaiting(StillToDo.waiting(graph.prefs.waiting.first(), now.photos))
                } catch (e: java.io.IOException) {
                    android.util.Log.w("KeeperConvert", "kon niet onthouden wat nog mee moet", e)
                }
            }
        }
    }

    private class Choices(val skipped: Set<String>, val kept: Set<String>, val rejected: Set<String>, val done: Set<String>)

    private fun choices() = combine(graph.prefs.skipped, graph.prefs.cameraVersion, graph.prefs.rejected, graph.prefs.done, ::Choices)

    private class SizeEstimate(val bitsPerPixel: Double, val keepsHdr: (Photo) -> Boolean, val autoResolution: Boolean = false)

    /** Wat de schatting van "straks ongeveer" nodig heeft: de kwaliteit, en per foto of de uitvoer HDR blijft (de instelling of Marks keuze, en sterkte 0 is SDR). */
    private fun sizeEstimate() = combine(
        combine(graph.prefs.quality, graph.prefs.keepHdr, graph.prefs.keepHdrByName, graph.prefs.hdrStrength, graph.prefs.hdrStrengthByName) { quality, keep, keepByName, strength, strengthByName ->
            SizeEstimate(JpegQuality.bitsPerPixel(quality), { p -> (keepByName[p.item.name] ?: keep) && (strengthByName[p.item.name] ?: strength) > 0 })
        },
        graph.prefs.resolution,
    ) { estimate, resolution -> SizeEstimate(estimate.bitsPerPixel, estimate.keepsHdr, Resolution.of(resolution) == Resolution.Auto) }

    fun refresh() {
        viewModelScope.launch {
            val snap = graph.scanner.scan()
            snapshot.value = snap
            // Onthouden welke kopieën er nu staan, zodat een foto klaar blijft als zijn kopie later bewerkt of verplaatst wordt.
            val kept = graph.prefs.cameraVersion.first()
            // Lukt het opslaan niet (de opslag is vol), dan werkt de app gewoon door; de volgende keer komt het alsnog in de lijst.
            try {
                graph.prefs.rememberDone(withContext(Dispatchers.Default) { DoneLedger.fromFolder(snap, kept) })
            } catch (e: java.io.IOException) {
                android.util.Log.w("KeeperConvert", "kon niet onthouden wat al klaar is", e)
            }
        }
    }

    /** Zet foto's aan (gaan mee) of uit. Wat niet te kiezen is, blijft zoals het is. */
    fun select(photos: List<Photo>, on: Boolean) {
        val targets = photos.filter { it.selectable }
        if (targets.isEmpty()) return
        viewModelScope.launch { graph.prefs.decide { it.select(targets, on) } }
    }

    /** Opnieuw beginnen: niets gaat meer mee. Foto's die al omgezet zijn blijven omgezet, en de kruisjes blijven staan. */
    fun clearSelection() {
        val exclude = state.value.photos.filter { it.goesAlong && it.defaultsOn }.map { it.item.name }
        viewModelScope.launch { graph.prefs.clearSelection(exclude) }
    }

    /** Bewust niet bewaren: uit de selectie en met een kruisje. */
    fun reject(photos: List<Photo>) {
        val targets = photos.filter { it.selectable }
        if (targets.isEmpty()) return
        viewModelScope.launch { graph.prefs.decide { it.reject(targets) } }
    }

    /** Het kruisje van "niet bewaren" weer weghalen. */
    fun undoReject(photos: List<Photo>) {
        val targets = photos.filter { it.selectable }
        if (targets.isEmpty()) return
        viewModelScope.launch { graph.prefs.decide { it.undoReject(targets) } }
    }

    fun toggle(photo: Photo) = select(listOf(photo), !photo.selected)

    fun useCameraVersion(photo: Photo, use: Boolean) {
        viewModelScope.launch { graph.prefs.setCameraVersion(photo.item.name, use) }
    }
}
