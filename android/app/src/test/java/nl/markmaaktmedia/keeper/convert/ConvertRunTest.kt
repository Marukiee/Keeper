package nl.markmaaktmedia.keeper.convert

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
}
