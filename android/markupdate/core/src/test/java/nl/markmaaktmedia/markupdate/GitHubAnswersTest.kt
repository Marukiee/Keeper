package nl.markmaaktmedia.markupdate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wat de updater uit de antwoorden van GitHub haalt: te vaak gevraagd, en de som bij een download. */
class GitHubAnswersTest {
    @Test fun `te vaak gevraagd`() {
        assertTrue(isRateLimited(403, "0", null))
        assertTrue(isRateLimited(403, null, "60"))
        assertTrue(isRateLimited(429, null, null))
        // Een gewone 403 (geen toegang) en een 403 met nog ruimte zijn iets anders.
        assertFalse(isRateLimited(403, null, null))
        assertFalse(isRateLimited(403, "12", null))
        assertFalse(isRateLimited(500, "0", null))
    }

    @Test fun `wanneer het weer mag`() {
        assertEquals(1_700_000_000_000L, retryAt(0, "1700000000", null))
        assertEquals(61_000L, retryAt(1_000, "1700000000", "60"))
        assertNull(retryAt(0, null, null))
        assertNull(retryAt(0, "straks", null))
    }

    @Test fun `de som uit een sha256-bestand`() {
        val sum = "b1ba55d0c4783840ab6fd883145a6c72877afcb27f12e979f06a867fcbcd4f6a"
        assertEquals(sum, parseSha256("$sum  Keeper.apk\n"))
        assertEquals(sum, parseSha256(sum.uppercase()))
        // Een foutpagina of niets is geen som.
        assertNull(parseSha256("Not Found"))
        assertNull(parseSha256(""))
        assertNull(parseSha256("<!DOCTYPE html><html>"))
    }
}
