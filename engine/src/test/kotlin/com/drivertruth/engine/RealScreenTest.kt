package com.drivertruth.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Layout of a real Rapido Captain order screen. Addresses are made up. */
class RealScreenTest {
    private val real = listOf(
        "₹47", "+₹13", "Go To", "Stay In", "Bike", "₹47 + ₹13", "2.3 km (7 mins)",
        "Sector 1 - 12, Example Market Road, New Delhi, Delhi, 110000", "3.4 km",
        "Sector 9 - 45, Sample Colony, New Delhi, Delhi, 110000", "Accept", "Reject", "1 Order", "OFF", "Home", "Orders",
    )

    @Test fun realOrderScreenParses() {
        val o = OfferParser.parse(real)
        println("PARSED: $o")
        assertNotNull(o)
        assertEquals(60.0, o.fare)
        assertEquals(2.3, o.pickupKm)
        assertEquals(3.4, o.tripKm)
        assertEquals(7.0, o.pickupMin)
        assertEquals(null, o.tripMin)
    }
}
