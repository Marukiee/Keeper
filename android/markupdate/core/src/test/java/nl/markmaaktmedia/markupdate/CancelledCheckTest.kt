package nl.markmaaktmedia.markupdate

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Een controle die wordt afgebroken (het scherm gaat dicht) laat de toestand niet op "bezig met controleren" staan. */
class CancelledCheckTest {
    private val release = ReleaseInfo("v0.2.4", "0.2.4", "", "", null, 0, null, "", "")

    /** Breekt een lopende controle af, nadat [meanwhile] iets aan de toestand deed, en geeft wat er dan staat. */
    private fun cancelled(before: UpdateState, meanwhile: (MutableStateFlow<UpdateState>) -> Unit = {}): UpdateState = runBlocking {
        val state = MutableStateFlow(before)
        val job = launch { state.whileChecking(before) { awaitCancellation() } }
        yield()
        assertEquals(UpdateState.Checking, state.value)
        meanwhile(state)
        job.cancelAndJoin()
        // De annulering zelf gaat gewoon door naar wie de controle startte.
        assertTrue(job.isCancelled)
        state.value
    }

    @Test fun `de toestand van ervoor komt terug`() {
        assertEquals(UpdateState.Available(release), cancelled(UpdateState.Available(release)))
        // Na Idle kijkt de app bij het openen weer vanzelf.
        assertEquals(UpdateState.Idle, cancelled(UpdateState.Idle))
    }

    @Test fun `wat er intussen is neergezet blijft staan`() =
        assertEquals(UpdateState.Downloading(release, 0.5f), cancelled(UpdateState.Available(release)) { it.value = UpdateState.Downloading(release, 0.5f) })

    @Test fun `zonder afbreken geeft hij gewoon de uitkomst`() = runBlocking {
        val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
        assertEquals(7, state.whileChecking(UpdateState.Idle) { 7 })
        assertEquals(UpdateState.Checking, state.value)
    }
}
