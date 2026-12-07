package com.drivertruth.app

import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate

/** One day of riding. Fuel is an ESTIMATE from distance, speed and the vehicle's rated mileage, not a tank reading. */
data class TripDay(
    val date: String,
    val km: Double = 0.0,
    val fuelL: Double = 0.0,
    val moveSec: Double = 0.0,
    val maxKmh: Double = 0.0,
    /** km and litres in each speed band: under 20, 20-40, 40-60, 60-80, 80+ km/h. */
    val bandKm: List<Double> = List(BANDS) { 0.0 },
    val bandL: List<Double> = List(BANDS) { 0.0 },
) {
    val avgKmh get() = if (moveSec > 0) km / (moveSec / 3600.0) else 0.0
    val kmPerL get() = if (fuelL > 0) km / fuelL else 0.0

    companion object { const val BANDS = 5 }
}

/**
 * How much of the rated mileage a bike really gets at a steady speed. ASSUMPTION based on the typical shape of
 * commuter-bike fuel curves (best around 40-50 km/h, worse in crawling traffic and above ~60). This requires further
 * validation against the driver's own tank-to-tank readings.
 */
object Efficiency {
    fun factor(kmh: Double): Double = when {
        kmh < 10 -> 0.55
        kmh < 20 -> 0.72
        kmh < 30 -> 0.88
        kmh < 55 -> 1.00
        kmh < 70 -> 0.88
        kmh < 85 -> 0.74
        else -> 0.62
    }

    fun band(kmh: Double): Int = when { kmh < 20 -> 0; kmh < 40 -> 1; kmh < 60 -> 2; kmh < 80 -> 3; else -> 4 }
}

/**
 * Speedometer, odometer and daily fuel estimate, fed by the location service. Everything stays on this phone.
 * Only GPS fixes with good accuracy add distance, so a jumping network fix never inflates the odometer.
 */
object TripMeter {
    var speedKmh by mutableStateOf(0.0); private set
    var today by mutableStateOf(TripDay(LocalDate.now().toString())); private set
    var odoKm by mutableStateOf(0.0); private set

    private var last: Location? = null
    private var loaded = false
    private var mileage = 45.0
    private var mileageAt = 0L
    private var savedAt = 0L

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(ctx)
        odoKm = p.getFloat("odo", 0f).toDouble()
        val day = LocalDate.now().toString()
        today = if (p.getString("day", "") == day) parse(p.getString("rec", "") ?: "", day) else TripDay(day)
    }

    fun onFix(ctx: Context, loc: Location) {
        load(ctx)
        val now = System.currentTimeMillis()
        if (now - mileageAt > 30_000) { mileage = Store(ctx).settings().mileage.coerceAtLeast(5.0); mileageAt = now }
        val day = LocalDate.now().toString()
        if (today.date != day) today = TripDay(day)

        val speed = (if (loc.hasSpeed()) loc.speed * 3.6 else 0.0).let { if (it < 2.5) 0.0 else it }
        speedKmh = speed

        val good = loc.provider == LocationManager.GPS_PROVIDER && loc.accuracy <= 30f
        val prev = last
        if (good) {
            last = loc
            if (prev != null && speed >= 3.0) {
                val dt = (loc.time - prev.time) / 1000.0
                val dM = prev.distanceTo(loc).toDouble()
                // Reject teleports: more than twice what the speed allows, plus a 15 m allowance for fix error.
                if (dt in 0.5..30.0 && dM <= speed / 3.6 * dt * 2 + 15) {
                    val km = dM / 1000.0
                    val l = km / (mileage * Efficiency.factor(speed))
                    val b = Efficiency.band(speed)
                    today = today.copy(
                        km = today.km + km, fuelL = today.fuelL + l, moveSec = today.moveSec + dt,
                        maxKmh = maxOf(today.maxKmh, speed),
                        bandKm = today.bandKm.mapIndexed { i, v -> if (i == b) v + km else v },
                        bandL = today.bandL.mapIndexed { i, v -> if (i == b) v + l else v },
                    )
                    odoKm += km
                }
            }
        }
        if (now - savedAt > 5_000) { savedAt = now; save(ctx) }
    }

    fun idle() { speedKmh = 0.0; last = null }

    fun resetToday(ctx: Context) { today = TripDay(LocalDate.now().toString()); save(ctx) }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("farewise_trip", Context.MODE_PRIVATE)

    private fun save(ctx: Context) {
        val t = today
        val rec = listOf(t.km, t.fuelL, t.moveSec, t.maxKmh).plus(t.bandKm).plus(t.bandL).joinToString(",")
        prefs(ctx).edit().putString("day", t.date).putString("rec", rec).putFloat("odo", odoKm.toFloat()).apply()
    }

    private fun parse(rec: String, day: String): TripDay {
        val v = rec.split(',').mapNotNull { it.toDoubleOrNull() }
        if (v.size != 4 + 2 * TripDay.BANDS) return TripDay(day)
        return TripDay(day, v[0], v[1], v[2], v[3], v.subList(4, 4 + TripDay.BANDS), v.subList(4 + TripDay.BANDS, v.size))
    }
}
