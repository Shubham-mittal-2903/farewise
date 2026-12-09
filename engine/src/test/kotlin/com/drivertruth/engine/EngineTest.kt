package com.drivertruth.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Expected numbers come from the worked examples in the research report (sections 16-18). */
class EngineTest {
    // Report ASSUMPTIONS: bike 40 km/l, petrol INR 100/l, wear INR 1/km, flat-fee (no per-ride deduction).
    private val bike = VehicleCost.fromMileage(40.0, 100.0, 1.0)

    private val rideA = Offer(fare = 112.0, pickupKm = 1.8, tripKm = 7.2, pickupMin = 6.0, tripMin = 22.0)
    private val rideB = Offer(fare = 58.0, pickupKm = 3.5, tripKm = 3.0, pickupMin = 12.0, tripMin = 12.0)
    private val rideC = Offer(fare = 190.0, pickupKm = 5.0, tripKm = 12.0, pickupMin = 18.0, tripMin = 40.0)

    private fun near(expected: Double, actual: Double, tol: Double = 0.01) =
        assertTrue(kotlin.math.abs(expected - actual) <= tol, "expected $expected but was $actual")

    // ---------- economics ----------

    @Test fun rideA_matchesReport() {
        val e = Economics.compute(rideA, bike)
        near(9.0, e.totalKm)
        near(22.5, e.energyCost)
        near(9.0, e.wearCost)
        near(80.5, e.net)
        near(8.944, e.netPerKm, 0.001)
        near(172.5, e.netPerHour, 0.1)
        near(0.2, e.deadhead)
    }

    @Test fun rideB_matchesReport() {
        val e = Economics.compute(rideB, bike)
        near(35.25, e.net)
        near(88.1, e.netPerHour, 0.1)
    }

    @Test fun rideC_matchesReport() {
        val e = Economics.compute(rideC, bike)
        near(130.5, e.net)
        near(135.0, e.netPerHour, 0.1)
    }

    @Test fun percentCommissionReducesNet() {
        // Report: 20% commission on ride A gives platform INR 22.4, net 58.1, about INR 124.5/hr.
        val e = Economics.compute(rideA, bike, FeeConfig(percent = 20.0))
        near(22.4, e.platformCost)
        near(58.1, e.net)
        near(124.5, e.netPerHour, 0.1)
    }

    @Test fun perRideFeeAndExtraCostAreSubtracted() {
        val o = rideA.copy(extraCost = 10.0)
        val e = Economics.compute(o, bike, FeeConfig(perRide = 5.0))
        near(65.5, e.net)
    }

    @Test fun bonusCountsAsGross() {
        val e = Economics.compute(rideA.copy(bonus = 20.0), bike)
        near(100.5, e.net)
    }

    @Test fun zeroDistanceAndTimeDoNotDivideByZero() {
        val e = Economics.compute(Offer(fare = 50.0, pickupKm = 0.0, tripKm = 0.0, pickupMin = 0.0, tripMin = 0.0), bike)
        assertEquals(0.0, e.netPerKm)
        assertEquals(0.0, e.netPerHour)
        assertEquals(0.0, e.deadhead)
        near(50.0, e.net)
    }

    @Test fun zeroFareGivesZeroMargin() {
        val e = Economics.compute(rideA.copy(fare = 0.0), bike)
        assertEquals(0.0, e.margin)
        assertTrue(e.net < 0)
    }

    @Test fun cngAndEvUseSameMaths() {
        val cng = VehicleCost.fromMileage(25.0, 83.0, 1.2)
        near(9.0 / 25.0 * 83.0, Economics.compute(rideA, cng).energyCost)
        val ev = VehicleCost(unitsPerKm = 0.067, unitPrice = 12.0, wearPerKm = 0.5)
        near(9.0 * 0.067 * 12.0, Economics.compute(rideA, ev).energyCost)
    }

    @Test fun dayNetSubtractsFixedCosts() {
        near(300.0 - 25.0 - 100.0, Economics.dayNet(listOf(100.0, 200.0), dailyPlatformFee = 25.0, fixedCostPerDay = 100.0))
    }

    @Test fun invalidInputsRejected() {
        assertFailsWith<IllegalArgumentException> { VehicleCost.fromMileage(0.0, 100.0) }
        assertFailsWith<IllegalArgumentException> { Offer(-1.0, 1.0, 1.0, 1.0, 1.0) }
        assertFailsWith<IllegalArgumentException> { FeeConfig(percent = 120.0) }
        assertFailsWith<IllegalArgumentException> { Weights(0.5, 0.5, 0.5, 0.5) }
    }

    // ---------- scoring ----------

    @Test fun scoresMatchReport() {
        val sa = Score.verdict(rideA, Economics.compute(rideA, bike))
        val sb = Score.verdict(rideB, Economics.compute(rideB, bike))
        val sc = Score.verdict(rideC, Economics.compute(rideC, bike))
        assertEquals(87, sa.score)
        assertEquals(RideClass.EXCELLENT, sa.rideClass)
        assertEquals(67, sc.score)
        assertEquals(RideClass.GOOD, sc.rideClass)
        assertEquals(31, sb.score)
        assertEquals(RideClass.POOR, sb.rideClass)
    }

    @Test fun scoreStaysWithin0to100() {
        for (o in OfferGenerator.generate(500)) {
            val v = Score.verdict(o, Economics.compute(o, bike))
            assertTrue(v.score in 0..100)
        }
    }

    @Test fun scoreAtDriversMedianIsFifty() {
        val b = Benchmarks()
        val e = RideEconomics(
            gross = 100.0, totalKm = 10.0, totalHours = 1.0, energyCost = 0.0, wearCost = 0.0, platformCost = 0.0,
            extraCost = 0.0, net = 70.0, netPerKm = b.netPerKm, netPerHour = b.netPerHour, deadhead = b.deadhead, margin = b.margin,
        )
        near(50.0, Score.base(e, b), 1e-9)
    }

    @Test fun negativeNetIsLossRegardlessOfScore() {
        val o = Offer(fare = 20.0, pickupKm = 0.5, tripKm = 1.0, pickupMin = 2.0, tripMin = 4.0)
        val e = Economics.compute(o, VehicleCost.fromMileage(40.0, 100.0, 15.0))
        assertTrue(e.net < 0)
        val v = Score.verdict(o, e)
        assertEquals(RideClass.LOSS, v.rideClass)
        assertTrue(Flag.NEGATIVE_NET in v.flags)
    }

    @Test fun hourlyFloorCapsClassAtLow() {
        // Great per km and margin but very slow, so below the INR 60/h floor.
        val o = Offer(fare = 200.0, pickupKm = 0.3, tripKm = 20.0, pickupMin = 1.0, tripMin = 240.0)
        val e = Economics.compute(o, bike)
        assertTrue(e.netPerHour < 60.0)
        val v = Score.verdict(o, e)
        assertTrue(Flag.BELOW_HOURLY_FLOOR in v.flags)
        assertTrue(v.rideClass <= RideClass.LOW)
    }

    @Test fun longPickupIsFlaggedButNotRelabelled() {
        val v = Score.verdict(rideC, Economics.compute(rideC, bike)) // pickup 5 km > 3 km max
        assertTrue(Flag.PICKUP_TOO_LONG in v.flags)
        assertEquals(RideClass.GOOD, v.rideClass)
    }

    @Test fun lowConfidenceAsksForCheck() {
        val v = Score.verdict(rideA, Economics.compute(rideA, bike), confidence = 0.4)
        assertEquals(RideClass.CHECK_VALUES, v.rideClass)
    }

    @Test fun confidenceIsProductAndClamped() {
        near(0.6 * 0.9, Score.confidence(1.0, 0.6, 0.9))
        near(0.0, Score.confidence(1.0, -3.0))
        near(1.0, Score.confidence())
    }

    // ---------- target mode ----------

    private val state = TargetState(target = 1000.0, earned = 620.0, hoursWorked = 5.5, hoursRemaining = 3.5)

    @Test fun noPaceInTheFirstQuarterHour() {
        val early = TargetState(target = 1400.0, earned = 100.0, hoursWorked = 0.03, hoursRemaining = 9.97)
        near(0.0, early.currentRate)
        assertNull(early.pace)
        assertTrue(TargetState(1400.0, 100.0, 0.5, 9.5).pace != null)
    }

    @Test fun targetStateMatchesReport() {
        near(380.0, state.remaining)
        near(108.57, state.requiredRate)
        near(112.73, state.currentRate)
        assertTrue(state.pace!! > 1.0)
        assertFalse(state.reached)
    }

    @Test fun rideAImprovesTrajectory() {
        val e = Economics.compute(rideA, bike)
        val i = TargetMode.impact(state, e.net, e.totalHours)
        near(299.5, i.newRemaining)
        near(98.8, i.newRequiredRate, 0.1)
        assertTrue(i.improvesTrajectory)
    }

    @Test fun rideBWorsensTrajectory() {
        val e = Economics.compute(rideB, bike)
        val i = TargetMode.impact(state, e.net, e.totalHours)
        near(344.75, i.newRemaining)
        near(111.2, i.newRequiredRate, 0.1)
        assertFalse(i.improvesTrajectory)
    }

    @Test fun targetReachedGivesZeroRequiredRate() {
        val s = state.copy(earned = 1200.0)
        assertTrue(s.reached)
        assertEquals(0.0, s.requiredRate)
        assertNull(s.pace)
    }

    @Test fun noTimeLeftWithMoneyLeftIsInfinite() {
        val s = state.copy(hoursRemaining = 0.0)
        assertEquals(Double.POSITIVE_INFINITY, s.requiredRate)
        assertNull(s.pace)
    }

    @Test fun noWorkedHoursGivesNoPaceOrEta() {
        val s = TargetState(1000.0, 0.0, 0.0, 8.0)
        assertNull(s.pace)
        assertNull(s.etaHours)
        near(0.0, s.projected)
    }

    // ---------- benchmarks and simulator ----------

    @Test fun medianOddAndEven() {
        near(3.0, Benchmarks.median(listOf(5.0, 1.0, 3.0)))
        near(2.5, Benchmarks.median(listOf(4.0, 1.0, 3.0, 2.0)))
        assertFailsWith<IllegalArgumentException> { Benchmarks.median(emptyList()) }
    }

    @Test fun benchmarksFallBackBelowMinHistory() {
        val few = OfferGenerator.generate(19).map { Economics.compute(it, bike) }
        assertEquals(Benchmarks(), Benchmarks.fromHistory(few))
    }

    @Test fun benchmarksUseOwnMediansWithEnoughHistory() {
        val econ = OfferGenerator.generate(200).map { Economics.compute(it, bike) }
        val b = Benchmarks.fromHistory(econ)
        near(Benchmarks.median(econ.map { it.netPerHour }), b.netPerHour, 1e-9)
        near(Benchmarks.median(econ.map { it.deadhead }), b.deadhead, 1e-9)
    }

    @Test fun gatesFloorIsSixtyPercentOfOwnMedian() {
        val g = Gates.fromBenchmarks(Benchmarks(netPerHour = 120.0))
        near(72.0, g.floorNetPerHour)
    }

    @Test fun generatorIsDeterministicAndValid() {
        val a = OfferGenerator.generate(300, seed = 7)
        assertEquals(a, OfferGenerator.generate(300, seed = 7))
        assertTrue(a.all { it.fare >= 7.5 && it.tripKm in 1.0..25.0 && it.pickupKm >= 0.2 && it.totalMin > 0 })
    }

    @Test fun medianRideScoresAboutFiftyAgainstOwnMedians() {
        val s = Simulation.run(OfferGenerator.generate(3000), bike)
        assertTrue(s.scoreP.getValue(50) in 40..60, "p50 was ${s.scoreP.getValue(50)}")
        // Scores are rank-like, so both tails must be populated: a score that never says "poor" or "excellent" is useless.
        assertTrue((s.classCounts[RideClass.POOR] ?: 0) > 0)
        assertTrue((s.classCounts[RideClass.EXCELLENT] ?: 0) > 0)
    }

    @Test fun defaultFareModelGivesPlausibleHourlyNet() {
        // Guard against the first tuning pass (7/km gave about 40 INR per ride-hour, below every survey figure found).
        val s = Simulation.run(OfferGenerator.generate(3000), bike)
        assertTrue(s.medianNetPerHour in 70.0..140.0, "median net/ride-hour was ${s.medianNetPerHour}")
    }

    // ---------- fatigue ----------

    @Test fun fatigueRails() {
        assertFalse(Fatigue.breakDue(3.9))
        assertTrue(Fatigue.breakDue(4.0))
        assertFalse(Fatigue.overCap(10.0))
        assertTrue(Fatigue.overCap(10.5))
    }
}
