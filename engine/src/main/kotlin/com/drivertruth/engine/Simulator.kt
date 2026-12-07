package com.drivertruth.engine

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Fare model for simulated bike-taxi offers. Every number is an ASSUMPTION to be replaced by real driver data.
 * Shape follows the structure reported for Maharashtra bike taxis (minimum fare for the first 1.5 km, then a per-km rate)
 * and the Motor Vehicle Aggregator Guidelines 2025 dynamic-fare band (down to 50% of base, up to 2x).
 * Defaults use the regulated Maharashtra rate (10.27/km). Other cities and app discounts may differ and were not measured:
 * run the sensitivity table in main() before trusting any absolute number. First tuning pass used 7.0/km and gave
 * only about 40 INR net per ride-hour, below every survey figure found, so that default was dropped.
 */
data class FareModel(
    val minFare: Double = 15.0,
    val includedKm: Double = 1.5,
    val perKm: Double = 10.27,
    val multiplierMean: Double = 1.0,
    val multiplierSd: Double = 0.20,
    val multiplierMin: Double = 0.5,
    val multiplierMax: Double = 2.0,
)

/** City speed ASSUMPTIONS (km/h, door-to-door average including stops). Pickup legs are slower: unknown streets, searching. */
data class SpeedModel(
    val tripMin: Double = 18.0,
    val tripMax: Double = 32.0,
    val pickupMin: Double = 12.0,
    val pickupMax: Double = 24.0,
)

object OfferGenerator {
    fun generate(n: Int, seed: Long = 42, fare: FareModel = FareModel(), speed: SpeedModel = SpeedModel()): List<Offer> {
        val rnd = Random(seed)
        return List(n) {
            // Trip length skews short: log-normal around ~5 km, clamped 1..25.
            val trip = exp(1.6 + 0.6 * gauss(rnd)).coerceIn(1.0, 25.0)
            // Pickup distance skews short, long tail to ~6 km.
            val pickup = (rnd.nextDouble() * rnd.nextDouble() * 6.0).coerceAtLeast(0.2)
            val base = fare.minFare + (trip - fare.includedKm).coerceAtLeast(0.0) * fare.perKm
            val mult = (fare.multiplierMean + fare.multiplierSd * gauss(rnd)).coerceIn(fare.multiplierMin, fare.multiplierMax)
            val tripSpeed = speed.tripMin + rnd.nextDouble() * (speed.tripMax - speed.tripMin)
            val pickupSpeed = speed.pickupMin + rnd.nextDouble() * (speed.pickupMax - speed.pickupMin)
            Offer(
                fare = (base * mult).coerceAtLeast(fare.minFare * fare.multiplierMin),
                pickupKm = pickup,
                tripKm = trip,
                pickupMin = pickup / pickupSpeed * 60,
                tripMin = trip / tripSpeed * 60,
            )
        }
    }

    private fun gauss(r: Random): Double {
        val u1 = r.nextDouble().coerceAtLeast(1e-12)
        val u2 = r.nextDouble()
        return sqrt(-2 * ln(u1)) * cos(2 * Math.PI * u2)
    }
}

/** Summary of one simulation run. */
data class SimSummary(
    val n: Int,
    val scoreP: Map<Int, Int>,
    val classCounts: Map<RideClass, Int>,
    val flagCounts: Map<Flag, Int>,
    val medianNetPerHour: Double,
    val medianNetPerKm: Double,
    val medianNet: Double,
    val benchmarks: Benchmarks,
)

object Simulation {
    /**
     * Scores [offers] against [benchmarks]. With `useOwnMedians`, benchmarks come from the offers themselves,
     * which is how the app will behave after 20 rides of history: the median ride scores about 50 by construction.
     */
    fun run(offers: List<Offer>, vehicle: VehicleCost, fee: FeeConfig = FeeConfig(), useOwnMedians: Boolean = true): SimSummary {
        val econ = offers.map { Economics.compute(it, vehicle, fee) }
        val b = if (useOwnMedians) Benchmarks.fromHistory(econ) else Benchmarks()
        val gates = Gates.fromBenchmarks(b)
        val verdicts = offers.indices.map { Score.verdict(offers[it], econ[it], 1.0, b, Weights(), gates) }
        val scores = verdicts.map { it.score }.sorted()
        fun pct(p: Int) = scores[((scores.size - 1) * p / 100.0).toInt()]
        return SimSummary(
            n = offers.size,
            scoreP = listOf(10, 25, 50, 75, 90).associateWith { pct(it) },
            classCounts = verdicts.groupingBy { it.rideClass }.eachCount(),
            flagCounts = verdicts.flatMap { it.flags }.groupingBy { it }.eachCount(),
            medianNetPerHour = Benchmarks.median(econ.map { it.netPerHour }),
            medianNetPerKm = Benchmarks.median(econ.map { it.netPerKm }),
            medianNet = Benchmarks.median(econ.map { it.net }),
            benchmarks = b,
        )
    }

    fun print(title: String, s: SimSummary) {
        println("== $title (n=${s.n})")
        println("score percentiles: " + s.scoreP.entries.joinToString(" ") { "p${it.key}=${it.value}" })
        RideClass.entries.forEach {
            val c = s.classCounts[it] ?: 0
            println("  %-13s %5d  %5.1f%%".format(it, c, 100.0 * c / s.n))
        }
        println("  flags: ${s.flagCounts}")
        println("  median net/ride=%.1f  net/km=%.2f  net/ride-hour=%.0f".format(s.medianNet, s.medianNetPerKm, s.medianNetPerHour))
        println("  benchmarks used: net/hr=%.0f net/km=%.2f deadhead=%.2f margin=%.2f".format(
            s.benchmarks.netPerHour, s.benchmarks.netPerKm, s.benchmarks.deadhead, s.benchmarks.margin))
    }
}

fun main() {
    // ASSUMPTIONS: bike 40 km/l, petrol INR 100/l, wear INR 1/km, flat-fee platform (no per-ride deduction).
    val vehicle = VehicleCost.fromMileage(40.0, 100.0, 1.0)
    val offers = OfferGenerator.generate(5000)

    Simulation.print("generic benchmarks (INR100/h, INR6/km)", Simulation.run(offers, vehicle, useOwnMedians = false))
    println()
    val own = Simulation.run(offers, vehicle, useOwnMedians = true)
    Simulation.print("driver's own medians (what the app does after 20 rides)", own)

    // Sanity check against survey figures: IDinsight (delivery workers, 2025) reports about INR 75 net per working hour.
    // Offers cover ride time only. With an assumed 40% idle share between rides, shift-hour net is 0.6 x ride-hour net.
    println()
    println("shift-hour net at 40%% idle (assumption): %.0f INR/h  (survey reference: about 75, delivery workers)".format(own.medianNetPerHour * 0.6))

    println()
    println("Sensitivity: median net per ride-hour vs per-km fare")
    for (perKm in listOf(6.0, 8.0, 10.27, 12.0)) {
        val s = Simulation.run(OfferGenerator.generate(5000, fare = FareModel(perKm = perKm)), vehicle)
        println("  perKm=%-5.2f -> net/ride-hour=%.0f  shift-hour(40%% idle)=%.0f".format(perKm, s.medianNetPerHour, s.medianNetPerHour * 0.6))
    }
}
