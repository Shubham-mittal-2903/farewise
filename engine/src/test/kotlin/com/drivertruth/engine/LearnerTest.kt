package com.drivertruth.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LearnerTest {
    private fun s(net: Double, min: Double, ok: Boolean) = Sample(net, min, ok)

    @Test fun needsBothKindsOfSamples() {
        assertNull(Learner.bands(List(20) { s(80.0, 25.0, true) }))
        assertNull(Learner.bands(List(5) { s(80.0, 25.0, true) } + List(20) { s(20.0, 40.0, false) }))
    }

    @Test fun bandsFollowTheDriversChoices() {
        val taken = listOf(70.0, 80.0, 90.0, 85.0, 95.0, 75.0, 100.0).map { s(it, 25.0, true) }
        val passed = listOf(15.0, 20.0, 25.0, 30.0, 22.0, 18.0, 28.0).map { s(it, 45.0, false) }
        val b = assertNotNull(Learner.bands(taken + passed))
        assertTrue(b.netGood in 80.0..95.0, "good=${b.netGood}")
        assertTrue(b.netBad in 15.0..35.0, "bad=${b.netBad}")
        assertTrue(b.netBad < b.netGood)
        assertTrue(b.timeGood < b.timeBad)
    }

    @Test fun skippedOrdersBetterThanTakenStillGiveSaneBands() {
        val taken = List(8) { s(40.0, 20.0, true) }
        val passed = List(8) { s(120.0, 20.0, false) } // busy driver skipped good orders
        val b = assertNotNull(Learner.bands(taken + passed))
        assertTrue(b.netBad < b.netGood)
    }

    @Test fun trafficLearnsPerHourAndUsesNeighboursOtherwise() {
        val t = TrafficLearner()
        repeat(4) { t.learn(18, 2.0, 8.0) } // 15 km/h at 6pm
        assertEquals(15.0, t.speed(18)!!, 0.01)
        assertNull(t.speed(3))
        assertEquals(15.0, t.speed(19)!!, 0.01) // neighbour
        assertEquals(2.0 / (15.0 * 1.15) * 60.0, t.tripMinutes(18, 2.0)!!, 0.01)
    }

    @Test fun noiseReadingsAreIgnored() {
        val t = TrafficLearner()
        repeat(5) { t.learn(10, 0.1, 10.0) }
        repeat(5) { t.learn(10, 5.0, 1.0) } // 300 km/h
        assertNull(t.speed(10))
    }

    @Test fun trafficRoundTripsThroughText() {
        val t = TrafficLearner()
        repeat(3) { t.learn(9, 3.0, 9.0) }
        val back = TrafficLearner.decode(t.encode())
        assertEquals(t.speed(9)!!, back.speed(9)!!, 0.001)
    }
}
