package com.drivertruth.engine

/**
 * Works out which offer the driver accepted, from what the screen reader sees. Read-only: it never taps anything.
 *
 * An offer counts as taken only when the screen then shows an on-trip step (arrived, OTP, start ride...). A tap on
 * "Accept" alone is not enough, because another driver may get the ride first. The tap only says WHICH offer it was,
 * so a swipe-to-accept (no tap event) still works when a single offer was on screen. With several offers and no tap,
 * nothing is logged: guessing would put wrong money into the day's total.
 *
 * The wording below was chosen WITHOUT seeing real Rapido screens and must be checked against them.
 */
class AcceptTracker(private val windowMs: Long = 45_000, private val cancelWindowMs: Long = 15 * 60_000) {
    private var offers: List<ParsedOffer> = emptyList()
    private var offersAt = 0L
    private var chosen: ParsedOffer? = null
    private var clickAt = 0L
    private var loggedAt = 0L
    private var open = false // a ride was logged and could still be cancelled

    /** Offers currently on screen. */
    fun onOffers(seen: List<ParsedOffer>, now: Long) {
        if (seen.isEmpty()) return
        offers = seen
        offersAt = now
    }

    /** A tap. [texts] are the tapped element's texts, [card] the offer around it when that could be worked out. */
    fun onClick(texts: List<String>, card: ParsedOffer?, now: Long) {
        if (texts.none { accept.containsMatchIn(it) }) return
        if (now - offersAt > windowMs) return
        chosen = card ?: offers.singleOrNull()
        clickAt = now
    }

    sealed class Event {
        data class Taken(val offer: ParsedOffer) : Event()
        object Cancelled : Event()
    }

    /** A screen with no offer on it. */
    fun onScreen(texts: List<String>, now: Long): Event? {
        if (open && now - loggedAt <= cancelWindowMs && texts.any { cancelled.containsMatchIn(it) }) {
            open = false
            return Event.Cancelled
        }
        if (offers.isEmpty() || now - offersAt > windowMs) return null
        val onTripScreen = texts.any { onTrip.containsMatchIn(it) }
        // Real Rapido screens after Accept were not captured yet, so besides the known on-trip words there is a fallback:
        // the driver tapped Accept, a couple of seconds passed, and the screen shows none of the known "lost it" messages.
        // Wrong guesses can be removed with "Undo last ride" in the Today tab.
        val quietAccept = chosen != null && now - clickAt >= SETTLE_MS && texts.isNotEmpty() && texts.none { lost.containsMatchIn(it) }
        if (!onTripScreen && !quietAccept) return null
        val taken = chosen ?: offers.singleOrNull() ?: return null
        offers = emptyList() // one log per offer, however often the trip screen redraws
        chosen = null
        loggedAt = now
        open = true
        return Event.Taken(taken)
    }

    private companion object {
        const val SETTLE_MS = 2_500L
        val lost = Regex("""missed|another captain|no longer|expired|timed out|sorry|unable|failed|try again|searching for orders|please wait|0 orders|reject|accept""", RegexOption.IGNORE_CASE)
        val accept = Regex("""\baccept\b|स्वीकार""", RegexOption.IGNORE_CASE)
        val onTrip = Regex(
            """\barrived\b|start (the )?(ride|trip)|end (the )?(ride|trip)|enter otp|reached pickup|(go|going|navigate) to pick ?up|collect cash""",
            RegexOption.IGNORE_CASE,
        )
        val cancelled = Regex("""\bcancell?ed\b""", RegexOption.IGNORE_CASE)
    }
}
