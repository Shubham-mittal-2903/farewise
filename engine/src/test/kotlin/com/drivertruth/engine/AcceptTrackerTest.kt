package com.drivertruth.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AcceptTrackerTest {
    private val a = ParsedOffer(60.0, 1.0, 4.0, null, null)
    private val b = ParsedOffer(95.0, 2.0, 7.0, null, null)
    private val trip = listOf("Go to pickup", "Cancel ride")

    private fun taken(o: ParsedOffer) = AcceptTracker.Event.Taken(o)

    @Test fun singleOfferThenTripScreenIsLoggedOnce() {
        val t = AcceptTracker()
        t.onOffers(listOf(a), 0)
        assertEquals(taken(a), t.onScreen(trip, 5_000))
        assertNull(t.onScreen(trip, 6_000))
    }

    @Test fun tapPicksTheRightOneOfSeveral() {
        val t = AcceptTracker()
        t.onOffers(listOf(a, b), 0)
        t.onClick(listOf("Accept"), b, 1_000)
        assertEquals(taken(b), t.onScreen(listOf("Arrived"), 3_000))
    }

    @Test fun severalOffersWithoutTapAreNotGuessed() {
        val t = AcceptTracker()
        t.onOffers(listOf(a, b), 0)
        assertNull(t.onScreen(trip, 3_000))
    }

    @Test fun tapThenQuietUnknownScreenIsLoggedAfterSettling() {
        val t = AcceptTracker()
        t.onOffers(listOf(a), 0)
        t.onClick(listOf("Accept"), a, 1_000)
        assertNull(t.onScreen(listOf("Customer", "Map"), 2_000))
        assertEquals(taken(a), t.onScreen(listOf("Customer", "Map"), 4_000))
    }

    @Test fun tapThenMissedScreenIsNotLogged() {
        val t = AcceptTracker()
        t.onOffers(listOf(a), 0)
        t.onClick(listOf("Accept"), a, 1_000)
        assertNull(t.onScreen(listOf("You missed the order", "Sorry, this order was accepted by another captain."), 5_000))
    }

    @Test fun acceptTapAloneLogsNothing() {
        val t = AcceptTracker()
        t.onOffers(listOf(a), 0)
        t.onClick(listOf("Accept"), a, 1_000)
        assertNull(t.onScreen(listOf("Ride no longer available", "Home"), 3_000))
    }

    @Test fun oldOfferIsForgotten() {
        val t = AcceptTracker()
        t.onOffers(listOf(a), 0)
        assertNull(t.onScreen(trip, 60_000))
    }

    @Test fun cancelAfterAcceptIsReported() {
        val t = AcceptTracker()
        t.onOffers(listOf(a), 0)
        t.onScreen(trip, 2_000)
        assertEquals(AcceptTracker.Event.Cancelled, t.onScreen(listOf("Ride cancelled by customer"), 60_000))
        assertNull(t.onScreen(listOf("Ride cancelled by customer"), 61_000))
    }

    @Test fun cancelButtonOnTripScreenIsNotACancellation() {
        val t = AcceptTracker()
        t.onOffers(listOf(a), 0)
        t.onScreen(trip, 2_000)
        assertNull(t.onScreen(trip, 3_000))
    }
}
