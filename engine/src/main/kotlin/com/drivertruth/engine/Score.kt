package com.drivertruth.engine

import kotlin.math.abs
import kotlin.math.roundToInt

/** The driver's own recent medians. Scores compare a ride with the driver's normal, not a universal ideal. */
data class Benchmarks(
    val netPerHour: Double = 100.0,
    val netPerKm: Double = 6.0,
    val deadhead: Double = 0.25,
    val margin: Double = 0.70,
) {
    companion object {
        /** Own medians from the driver's recent rides. Needs at least [minRides], otherwise falls back to [fallback]. */
        fun fromHistory(rides: List<RideEconomics>, minRides: Int = 20, fallback: Benchmarks = Benchmarks()): Benchmarks {
            if (rides.size < minRides) return fallback
            return Benchmarks(
                netPerHour = median(rides.map { it.netPerHour }),
                netPerKm = median(rides.map { it.netPerKm }),
                deadhead = median(rides.map { it.deadhead }),
                margin = median(rides.map { it.margin }),
            )
        }

        fun median(xs: List<Double>): Double {
            require(xs.isNotEmpty()) { "median of empty list" }
            val s = xs.sorted()
            val m = s.size / 2
            return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2.0
        }
    }
}

/** Weights are starting priors, to be calibrated from driver rankings (see report section 18). */
data class Weights(
    val netPerHour: Double = 0.40,
    val netPerKm: Double = 0.25,
    val deadhead: Double = 0.20,
    val margin: Double = 0.15,
) {
    init {
        require(abs(netPerHour + netPerKm + deadhead + margin - 1.0) < 1e-9) { "weights must sum to 1" }
    }
}

/** Hard gates a weighted sum would average away. */
data class Gates(
    val floorNetPerHour: Double = 60.0,
    val maxPickupKm: Double = 3.0,
    val minConfidence: Double = 0.6,
) {
    companion object {
        /** Report default: hourly floor is 60% of the driver's own median net per hour. */
        fun fromBenchmarks(b: Benchmarks, floorFraction: Double = 0.6, maxPickupKm: Double = 3.0): Gates =
            Gates(floorNetPerHour = b.netPerHour * floorFraction, maxPickupKm = maxPickupKm)
    }
}

/** Ordered worst to best so comparisons like `c > RideClass.LOW` work. */
enum class RideClass { LOSS, CHECK_VALUES, POOR, LOW, ACCEPTABLE, GOOD, EXCELLENT }

enum class Flag { NEGATIVE_NET, BELOW_HOURLY_FLOOR, PICKUP_TOO_LONG, LOW_CONFIDENCE }

data class Verdict(val score: Int, val rideClass: RideClass, val flags: List<Flag>)

object Score {

    /** 0 at half the median, 0.5 at the median, 1 at 1.5x the median. Higher is better. */
    fun up(x: Double, median: Double): Double = ((x - 0.5 * median) / median).coerceIn(0.0, 1.0)

    /** 1 at 0.5x the median, 0.5 at the median, 0 at 1.5x. Lower is better. */
    fun down(x: Double, median: Double): Double = ((1.5 * median - x) / median).coerceIn(0.0, 1.0)

    fun base(e: RideEconomics, b: Benchmarks = Benchmarks(), w: Weights = Weights()): Double =
        100.0 * (
            w.netPerHour * up(e.netPerHour, b.netPerHour) +
                w.netPerKm * up(e.netPerKm, b.netPerKm) +
                w.deadhead * down(e.deadhead, b.deadhead) +
                w.margin * up(e.margin, b.margin)
            )

    fun classify(score: Double): RideClass = when {
        score >= 80 -> RideClass.EXCELLENT
        score >= 65 -> RideClass.GOOD
        score >= 50 -> RideClass.ACCEPTABLE
        score >= 35 -> RideClass.LOW
        else -> RideClass.POOR
    }

    /**
     * Final verdict: weighted score, then hard gates override it.
     * Order: negative net, low confidence, then a cap at LOW for the hourly floor.
     * PICKUP_TOO_LONG is a flag only: it informs the driver but does not change the class.
     */
    fun verdict(
        offer: Offer,
        e: RideEconomics,
        confidence: Double = 1.0,
        b: Benchmarks = Benchmarks(),
        w: Weights = Weights(),
        g: Gates = Gates(),
    ): Verdict {
        val flags = mutableListOf<Flag>()
        val s = base(e, b, w)
        if (e.net < 0) flags += Flag.NEGATIVE_NET
        if (confidence < g.minConfidence) flags += Flag.LOW_CONFIDENCE
        if (e.net >= 0 && e.netPerHour < g.floorNetPerHour) flags += Flag.BELOW_HOURLY_FLOOR
        if (offer.pickupKm > g.maxPickupKm) flags += Flag.PICKUP_TOO_LONG

        val cls = when {
            Flag.NEGATIVE_NET in flags -> RideClass.LOSS
            Flag.LOW_CONFIDENCE in flags -> RideClass.CHECK_VALUES
            else -> {
                var c = classify(s)
                if (Flag.BELOW_HOURLY_FLOOR in flags && c > RideClass.LOW) c = RideClass.LOW
                c
            }
        }
        return Verdict(s.roundToInt(), cls, flags)
    }

    /** Confidence is the product of per-field confidences: typed = 1.0, OCR = token conf, estimated = about 0.6. */
    fun confidence(vararg fieldConfidence: Double): Double =
        fieldConfidence.fold(1.0) { acc, c -> acc * c.coerceIn(0.0, 1.0) }
}
