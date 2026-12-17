package nl.markmaaktmedia.markupdate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wanneer de app vanzelf naar een nieuwe versie kijkt. */
class CheckDueTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour
    private fun due(hoursAgo: Long, known: String? = null, freshStart: Boolean = true) =
        isCheckDue(now, now - hoursAgo * hour, 6 * hour, known, "0.2.1", freshStart)

    @Test fun `hooguit elke zes uur`() {
        assertFalse(due(0)); assertFalse(due(5)); assertTrue(due(6)); assertTrue(due(30, freshStart = false))
        assertTrue(isCheckDue(now, 0, 6 * hour, null, "0.2.1", true))
    }

    @Test fun `een gevonden versie staat er weer na opnieuw openen`() {
        assertTrue(due(1, known = "0.2.2"))
        // De kaart staat er al, of de app is intussen bijgewerkt.
        assertFalse(due(1, known = "0.2.2", freshStart = false)); assertFalse(due(1, known = "0.2.1")); assertFalse(due(1, known = "0.2.0"))
    }

    @Test fun `een teruggezette klok houdt de controle niet tegen`() = assertTrue(due(-5))
}
