package com.drivertruth.engine

import java.time.DayOfWeek
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Where ride demand was high, by weekday and hour, around one reference point.
 *
 * The numbers are typed in from the ride app's own "Demand Planner" screen (a map of hexagons shaded when demand was
 * high on the last four same weekdays). The planner only shows today's weekday, so a weekday has data only after it
 * has been read on that day. The area around the reference point is split into the hexagon underneath it plus eight
 * compass sectors, and each hour records which of them were shaded.
 */
enum class Sector(val label: String) {
    HERE("your own area"),
    N("north (Vikaspuri side)"),
    NE("north-east (Janakpuri side)"),
    E("east"),
    SE("south-east (Palam road side)"),
    S("south (Dwarka side)"),
    SW("south-west"),
    W("west"),
    NW("north-west");

    val isRing get() = this != HERE
}

sealed interface DemandAdvice {
    /** No reading for this weekday or hour. */
    data object NoData : DemandAdvice

    /** The driver is not near enough to the mapped area for the sectors to mean anything. */
    data object OutOfArea : DemandAdvice

    /** The driver's own sector is shaded: stay. */
    data class Stay(val sector: Sector) : DemandAdvice

    /** Own sector is quiet; these shaded sectors are around, nearest first. */
    data class Move(val from: Sector, val to: List<Sector>) : DemandAdvice

    /** Nothing nearby was shaded in that hour. */
    data object Quiet : DemandAdvice
}

class DemandMap(
    /** weekday -> hour of day (0-23) -> nine characters in [Sector] order, '1' where shaded. */
    private val table: Map<DayOfWeek, Map<Int, String>>,
    val refLat: Double,
    val refLon: Double,
) {
    init {
        table.values.forEach { hours -> hours.values.forEach { require(it.length == Sector.entries.size && it.all { c -> c == '0' || c == '1' }) { "bad row $it" } } }
    }

    fun hasDay(day: DayOfWeek) = table[day].orEmpty().isNotEmpty()

    fun hours(day: DayOfWeek): List<Int> = table[day].orEmpty().keys.sorted()

    fun hot(day: DayOfWeek, hour: Int): Set<Sector>? =
        table[day]?.get(hour)?.let { row -> Sector.entries.filterIndexed { i, _ -> row[i] == '1' }.toSet() }

    /** How many of the eight surrounding sectors were shaded, 0-8. Null without data. */
    fun level(day: DayOfWeek, hour: Int): Int? = hot(day, hour)?.count { it.isRing }

    /** The [n] busiest hours of the day, best first; ties go to the earlier hour. */
    fun bestHours(day: DayOfWeek, n: Int = 3): List<Int> =
        hours(day).sortedWith(compareByDescending<Int> { level(day, it) ?: 0 }.thenBy { it }).take(n).sorted()

    /** Which sector a point falls in, or null when it is further than [maxKm] from the reference point. */
    fun sectorOf(lat: Double, lon: Double, maxKm: Double = 5.0): Sector? {
        val dy = (lat - refLat) * 111.0
        val dx = (lon - refLon) * 111.0 * cos(Math.toRadians(refLat))
        val km = hypot(dx, dy)
        if (km > maxKm) return null
        if (km < HERE_KM) return Sector.HERE
        var bearing = Math.toDegrees(atan2(dx, dy)) // 0 = north, clockwise
        if (bearing < 0) bearing += 360.0
        val i = ((bearing + 22.5) / 45.0).toInt() % 8
        return RING[i]
    }

    fun advice(day: DayOfWeek, hour: Int, here: Sector?): DemandAdvice {
        val hot = hot(day, hour) ?: return DemandAdvice.NoData
        if (here == null) return DemandAdvice.OutOfArea
        if (here in hot) return DemandAdvice.Stay(here)
        val ring = hot.filter { it.isRing }
        if (ring.isEmpty()) return DemandAdvice.Quiet
        return DemandAdvice.Move(here, ring.sortedBy { ringDistance(here, it) })
    }

    companion object {
        const val HERE_KM = 1.0
        private val RING = listOf(Sector.N, Sector.NE, Sector.E, Sector.SE, Sector.S, Sector.SW, Sector.W, Sector.NW)

        /** Steps around the ring between two sectors; HERE is one step from everything. */
        fun ringDistance(a: Sector, b: Sector): Int {
            if (a == b) return 0
            if (a == Sector.HERE || b == Sector.HERE) return 1
            val d = kotlin.math.abs(RING.indexOf(a) - RING.indexOf(b))
            return minOf(d, 8 - d) + 1
        }

        // Read from the planner on Wednesday 9 Dec 2026, 14:55, standing in Uttam Nagar, Delhi.
        // Sector order: HERE N NE E SE S SW W NW.
        private val WED = mapOf(
            6 to "000110000", 7 to "000110000", 8 to "000111101",
            9 to "010111111", 10 to "010111111", 11 to "010111111", 12 to "010111111",
            13 to "010111101", 14 to "010111101", 15 to "010111101",
            16 to "000111101", 17 to "010111101",
            18 to "011111101", 19 to "011111101",
            20 to "001111101", 21 to "001111101",
            22 to "000111101",
        )

        /** Uttam Nagar, Delhi (locality centre, not an exact address). */
        val BUNDLED = DemandMap(mapOf(DayOfWeek.WEDNESDAY to WED), 28.6195, 77.0550)

    }
}
