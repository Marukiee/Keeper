package nl.markmaaktmedia.markupdate

/**
 * Of GitHub nee zei omdat er te vaak gevraagd is. Zonder token mag een telefoon 60 keer per uur; daarboven komt 403 met
 * `x-ratelimit-remaining: 0`, en bij de tweede grens 403 of 429 met `retry-after`. Een gewone 403 is iets anders.
 */
internal fun isRateLimited(code: Int, remaining: String?, retryAfter: String?): Boolean =
    code == 429 || (code == 403 && (remaining?.trim() == "0" || retryAfter != null))

/** Wanneer het weer mag, in milliseconden sinds 1970, of null als GitHub het niet zegt. */
internal fun retryAt(now: Long, reset: String?, retryAfter: String?): Long? =
    retryAfter?.trim()?.toLongOrNull()?.let { now + it * 1000 } ?: reset?.trim()?.toLongOrNull()?.let { it * 1000 }

/**
 * De som uit een `.sha256`-bestand zoals `sha256sum` het schrijft (som, spaties, naam), in kleine letters. Null als er
 * geen som staat: een foutpagina of een leeg antwoord is geen som die niet klopt, maar een som die er niet is.
 */
internal fun parseSha256(text: String): String? =
    text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
