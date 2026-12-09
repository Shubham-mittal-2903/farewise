package com.drivertruth.engine

import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DemandTest {
    private val m = DemandMap.BUNDLED
    private val wed = DayOfWeek.WEDNESDAY

    @Test fun onlyWednesdayHasData() {
        assertTrue(m.hasDay(wed))
        assertTrue(!m.hasDay(DayOfWeek.MONDAY))
        assertEquals((6..22).toList(), m.hours(wed))
        assertEquals(DemandAdvice.NoData, m.advice(DayOfWeek.MONDAY, 10, Sector.HERE))
        assertEquals(DemandAdvice.NoData, m.advice(wed, 3, Sector.HERE))
    }

    @Test fun levelCountsRingSectorsOnly() {
        assertEquals(2, m.level(wed, 6))
        assertEquals(7, m.level(wed, 18))
        assertNull(m.level(wed, 2))
    }

    @Test fun bestHoursAreTheBusiestAndSorted() {
        val best = m.bestHours(wed, 2)
        assertEquals(listOf(9, 10), best) // 7 of 8 sectors also at 9-12 and 18-19; earliest hours win ties
        assertEquals(7, m.level(wed, 19))
    }

    @Test fun sectorFromPosition() {
        assertEquals(Sector.HERE, m.sectorOf(m.refLat, m.refLon))
        assertEquals(Sector.N, m.sectorOf(m.refLat + 0.02, m.refLon))   // ~2.2 km north
        assertEquals(Sector.S, m.sectorOf(m.refLat - 0.02, m.refLon))
        assertEquals(Sector.E, m.sectorOf(m.refLat, m.refLon + 0.02))
        assertEquals(Sector.W, m.sectorOf(m.refLat, m.refLon - 0.02))
        assertEquals(Sector.NE, m.sectorOf(m.refLat + 0.015, m.refLon + 0.015))
        assertNull(m.sectorOf(m.refLat + 0.2, m.refLon)) // 22 km away
    }

    @Test fun stayWhenOwnSectorIsHot() {
        assertEquals(DemandAdvice.Stay(Sector.E), m.advice(wed, 6, Sector.E))
    }

    @Test fun moveListsNearestHotSectorFirst() {
        // 6 AM: only E and SE are hot. From the north-west, E is 3 steps away and SE is 4.
        val a = m.advice(wed, 6, Sector.NW) as DemandAdvice.Move
        assertEquals(listOf(Sector.E, Sector.SE), a.to)
        // From the south, SE is next door.
        val b = m.advice(wed, 6, Sector.S) as DemandAdvice.Move
        assertEquals(Sector.SE, b.to.first())
    }

    @Test fun hereIsEquallyCloseToEverything() {
        assertEquals(1, DemandMap.ringDistance(Sector.HERE, Sector.W))
        assertEquals(0, DemandMap.ringDistance(Sector.N, Sector.N))
        assertEquals(2, DemandMap.ringDistance(Sector.N, Sector.NE))
        assertEquals(2, DemandMap.ringDistance(Sector.N, Sector.NW)) // wraps round
    }

    @Test fun outOfAreaAndQuiet() {
        assertEquals(DemandAdvice.OutOfArea, m.advice(wed, 10, null))
        val quiet = DemandMap(mapOf(wed to mapOf(5 to "000000000")), 0.0, 0.0)
        assertEquals(DemandAdvice.Quiet, quiet.advice(wed, 5, Sector.HERE))
    }

    @Test fun badRowIsRejected() {
        assertFailsWith<IllegalArgumentException> { DemandMap(mapOf(wed to mapOf(5 to "01")), 0.0, 0.0) }
    }
}
