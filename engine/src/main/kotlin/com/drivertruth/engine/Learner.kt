package com.drivertruth.engine

import kotlin.math.max
import kotlin.math.min

/** One order the driver saw. [accepted] is true when they took it, false when it went by. */
data class Sample(val net: Double, val minutes: Double, val accepted: Boolean)

/** Bands learned from the driver's own choices: net profit and total minutes that count as good or bad. */
data class LearnedBands(
    val netGood: Double,
    val netBad: Double,
    val timeGood: Double,
    val timeBad: Double,
    val accepted: Int,
    val passed: Int,
)

/**
 * Learns what "worthy" means for THIS driver from what they actually accept and what they let pass.
 * It needs both kinds of samples, and it only moves the bands inside sane limits, so a few odd days cannot make
 * everything green or everything red. Assumption: orders the driver skips are on average worse for them than the ones
 * they take. A driver who skips orders because they are busy or tired would push the bands up; the minimum sample
 * sizes and the clamps are what limit that. This requires further validation with real use.
 */
object Learner {
    const val MIN_EACH = 6
    const val MAX_SAMPLES = 300

    fun bands(samples: List<Sample>, fallback: LightRules = LightRules()): LearnedBands? {
        val yes = samples.filter { it.accepted }
        val no = samples.filter { !it.accepted }
        if (yes.size < MIN_EACH || no.size < MIN_EACH) return null

        val yesNet = yes.map { it.net }.sorted()
        val noNet = no.map { it.net }.sorted()
        // Good: about what they usually take (upper-middle of accepted). Bad: where the skipped orders sit, but always below good.
        val good = pct(yesNet, 0.6).coerceIn(30.0, 500.0)
        val bad = min(pct(noNet, 0.5), good * 0.8).coerceIn(5.0, good - 1.0)

        val yesMin = yes.map { it.minutes }.sorted()
        val timeGood = pct(yesMin, 0.35).coerceIn(5.0, 90.0)
        val timeBad = max(pct(yesMin, 0.9), timeGood + 5.0).coerceIn(timeGood + 1.0, 180.0)
        return LearnedBands(round(good), round(bad), round(timeGood), round(timeBad), yes.size, no.size)
    }

    /** The driver's own rules when enough has been learned, else the fixed ones. */
    fun rules(samples: List<Sample>, fallback: LightRules): LightRules {
        val b = bands(samples, fallback) ?: return fallback
        return runCatching { LightRules(b.netGood, b.netBad, b.timeGood, b.timeBad) }.getOrDefault(fallback)
    }

    private fun pct(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val i = p * (sorted.size - 1)
        val lo = i.toInt()
        val hi = min(lo + 1, sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (i - lo)
    }

    private fun round(x: Double) = Math.round(x).toDouble()
}

/**
 * Learns how fast traffic really moves at each hour of the day. Rapido prints the pickup time next to the pickup
 * distance, so every order gives one real speed reading. Those readings are averaged per hour (recent ones count more),
 * and used to turn a distance into minutes when the screen does not print the minutes (the trip leg).
 */
class TrafficLearner(private val speeds: DoubleArray = DoubleArray(24), private val counts: IntArray = IntArray(24)) {
    /** Learn from one printed reading: [km] covered in [minutes] at [hour] (0-23). Readings outside 5-70 km/h are noise. */
    fun learn(hour: Int, km: Double, minutes: Double) {
        if (hour !in 0..23 || km < 0.3 || minutes < 1.0) return
        val v = km / minutes * 60.0
        if (v !in 5.0..70.0) return
        speeds[hour] = if (counts[hour] == 0) v else speeds[hour] * (1 - ALPHA) + v * ALPHA
        counts[hour]++
    }

    /** Learned speed for the hour, borrowing from neighbouring hours when this one has too few readings. Null if unknown. */
    fun speed(hour: Int): Double? {
        direct(hour)?.let { return it }
        val near = listOf((hour + 23) % 24, (hour + 1) % 24).mapNotNull { direct(it) }
        return if (near.isEmpty()) null else near.average()
    }

    /** Minutes for [km] at [hour]. The trip leg runs faster than the pickup leg (less stop-start), by an assumed factor. */
    fun tripMinutes(hour: Int, km: Double): Double? = speed(hour)?.let { km / (it * TRIP_FACTOR).coerceIn(10.0, 45.0) * 60.0 }

    fun pickupMinutes(hour: Int, km: Double): Double? = speed(hour)?.let { km / it.coerceIn(5.0, 45.0) * 60.0 }

    fun readings(): Int = counts.sum()

    private fun direct(hour: Int): Double? = if (counts[hour] >= MIN_READINGS) speeds[hour] else null

    fun encode(): String = (0 until 24).joinToString(";") { "${speeds[it]},${counts[it]}" }

    companion object {
        const val ALPHA = 0.15
        const val MIN_READINGS = 3
        const val TRIP_FACTOR = 1.15

        fun decode(s: String?): TrafficLearner {
            val sp = DoubleArray(24); val ct = IntArray(24)
            s?.split(';')?.forEachIndexed { i, part ->
                if (i < 24) {
                    val (a, b) = part.split(',').let { it.getOrNull(0) to it.getOrNull(1) }
                    sp[i] = a?.toDoubleOrNull() ?: 0.0
                    ct[i] = b?.toIntOrNull() ?: 0
                }
            }
            return TrafficLearner(sp, ct)
        }
    }
}
