package nl.markmaaktmedia.keeper.convert

import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wat een run is en hoe zijn toestand verandert, los van de service en het scherm. */
class ConvertRunTest {
    @Test fun `alleen een run over de hele selectie is een hele run`() {
        assertTrue(ConvertOptions().wholeRun)
        // De knop in de galerij gaat over de hele selectie: hierna mag hij niet anders gaan heten.
        assertFalse(ConvertOptions(only = setOf(5), newVersion = true).wholeRun)
        assertFalse(ConvertOptions(only = setOf(5)).wholeRun)
        assertFalse(ConvertOptions(newVersion = true).wholeRun)
        assertFalse(ConvertOptions(folder = "Pictures/KeeperTest/").wholeRun)
    }

    @Test fun `pauzeren en het verslag sluiten doen alleen iets in hun eigen toestand`() {
        val finished = ConvertState.Finished(ConvertReport())
        val state = MutableStateFlow<ConvertState>(ConvertState.Running(index = 2, total = 5))
        state.clearReport(); assertEquals(ConvertState.Running(index = 2, total = 5), state.value)
        state.markPausing(); assertEquals(ConvertState.Running(index = 2, total = 5, pausing = true), state.value)
        state.value = finished
        state.markPausing(); assertEquals(finished, state.value)
        state.clearReport(); assertEquals(ConvertState.Idle, state.value)
        state.markPausing(); state.clearReport(); assertEquals(ConvertState.Idle, state.value)
    }

    /** Laat [action] en [other] steeds tegelijk beginnen en geeft hoe vaak er daarna iets anders stond dan [expected]. */
    private fun races(start: ConvertState, expected: ConvertState, action: MutableStateFlow<ConvertState>.() -> Unit, other: ConvertState): Int {
        val rounds = 100_000
        val state = MutableStateFlow(start)
        val gate = CyclicBarrier(2)
        var wrong = 0
        val second = thread { repeat(rounds) { gate.await(); state.value = other; gate.await() } }
        repeat(rounds) {
            state.value = start
            gate.await(); state.action(); gate.await()
            if (state.value != expected) wrong++
        }
        second.join()
        return wrong
    }

    @Test fun `pauzeren op het moment dat de run klaar is laat het verslag staan`() {
        // Zette Pauzeren de toestand daarna terug op bezig, dan kon er nooit meer een run starten.
        val finished = ConvertState.Finished(ConvertReport())
        assertEquals(0, races(ConvertState.Running(), finished, { markPausing() }, finished))
    }

    @Test fun `het verslag sluiten op het moment dat er een run start laat de run staan`() {
        assertEquals(0, races(ConvertState.Finished(ConvertReport()), ConvertState.Running(), { clearReport() }, ConvertState.Running()))
    }
}
