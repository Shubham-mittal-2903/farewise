package com.drivertruth.app

import android.content.Context
import com.drivertruth.engine.Offer

/** Driver-entered configuration. Defaults are placeholders: the driver must confirm every one. */
data class Settings(
    val mileage: Double = 40.0,       // km per litre / kg
    val unitPrice: Double = 100.0,    // INR per litre / kg: enter today's price
    val wearPerKm: Double = 1.0,      // INR per km (assumption until the driver sets it)
    val feePercent: Double = 0.0,     // per-ride % commission (0 for flat-fee platforms)
    val feePerRide: Double = 0.0,
    val dailyFee: Double = 0.0,       // flat daily platform fee, subtracted at day level
    val targetNet: Double = 1000.0,
    val plannedHours: Double = 8.0,
    val maxPickupKm: Double = 3.0,
    val mapsKey: String = "",         // the driver's own Google Maps API key, kept only on this phone
    // Traffic-light bands for the on-screen card. Net: above netGood green, below netBad red. Time: up to timeGood green, past timeBad red.
    val netGood: Double = 80.0,
    val netBad: Double = 50.0,
    val timeGood: Double = 25.0,      // minutes (assumption: tune it)
    val timeBad: Double = 40.0,
)

/** The driver's vehicle. The plate is drawn on the photo for looks only and is never used in any calculation. */
data class VehicleProfile(
    val name: String = "",
    val plate: String = "",
    val summary: String = "",
    val pageUrl: String = "",
    val twoWheeler: Boolean = true,
    val mileageHint: Double? = null,
    val wearHint: Double = 1.0,
    val ev: Boolean = false,
    val imageCredit: String = "",
)

data class LoggedRide(val ts: Long, val offer: Offer)

/** Local-only storage. Nothing leaves the phone. Room can replace this once the data model settles. */
class Store(private val context: Context) {
    private val p = context.getSharedPreferences("driver_truth", Context.MODE_PRIVATE)

    fun settings(): Settings {
        val d = Settings()
        return Settings(
            mileage = p.getFloat("mileage", d.mileage.toFloat()).toDouble(),
            unitPrice = p.getFloat("unitPrice", d.unitPrice.toFloat()).toDouble(),
            wearPerKm = p.getFloat("wearPerKm", d.wearPerKm.toFloat()).toDouble(),
            feePercent = p.getFloat("feePercent", d.feePercent.toFloat()).toDouble(),
            feePerRide = p.getFloat("feePerRide", d.feePerRide.toFloat()).toDouble(),
            dailyFee = p.getFloat("dailyFee", d.dailyFee.toFloat()).toDouble(),
            targetNet = p.getFloat("targetNet", d.targetNet.toFloat()).toDouble(),
            plannedHours = p.getFloat("plannedHours", d.plannedHours.toFloat()).toDouble(),
            maxPickupKm = p.getFloat("maxPickupKm", d.maxPickupKm.toFloat()).toDouble(),
            mapsKey = p.getString("mapsKey", "") ?: "",
            netGood = p.getFloat("netGood", d.netGood.toFloat()).toDouble(),
            netBad = p.getFloat("netBad", d.netBad.toFloat()).toDouble(),
            timeGood = p.getFloat("timeGood", d.timeGood.toFloat()).toDouble(),
            timeBad = p.getFloat("timeBad", d.timeBad.toFloat()).toDouble(),
        )
    }

    fun save(s: Settings) {
        p.edit()
            .putFloat("mileage", s.mileage.toFloat())
            .putFloat("unitPrice", s.unitPrice.toFloat())
            .putFloat("wearPerKm", s.wearPerKm.toFloat())
            .putFloat("feePercent", s.feePercent.toFloat())
            .putFloat("feePerRide", s.feePerRide.toFloat())
            .putFloat("dailyFee", s.dailyFee.toFloat())
            .putFloat("targetNet", s.targetNet.toFloat())
            .putFloat("plannedHours", s.plannedHours.toFloat())
            .putFloat("maxPickupKm", s.maxPickupKm.toFloat())
            .putString("mapsKey", s.mapsKey)
            .putFloat("netGood", s.netGood.toFloat()).putFloat("netBad", s.netBad.toFloat())
            .putFloat("timeGood", s.timeGood.toFloat()).putFloat("timeBad", s.timeBad.toFloat())
            .apply()
    }

    /** Money the driver says they had already earned today when the shift was started. */
    fun earnedBase(): Double = p.getFloat("earnedBase", 0f).toDouble()

    fun setEarnedBase(v: Double) {
        p.edit().putFloat("earnedBase", v.toFloat()).apply()
    }

    /** Rides the driver typed in by hand for this shift. */
    fun manualRides(): Int = p.getInt("manualRides", 0)

    fun setManualRides(n: Int) {
        p.edit().putInt("manualRides", n.coerceAtLeast(0)).apply()
    }

    /** Opt-in: keep the text of order screens in a small file on this phone so the parser can be fixed. Off by default. */
    // --- self-learning
    fun learnOn(): Boolean = p.getBoolean("learn", true)
    fun setLearnOn(on: Boolean) { p.edit().putBoolean("learn", on).apply() }

    fun samples(): List<com.drivertruth.engine.Sample> =
        (p.getString("samples", "") ?: "").split(';').mapNotNull {
            val v = it.split(',')
            if (v.size != 3) null else com.drivertruth.engine.Sample(v[0].toDoubleOrNull() ?: return@mapNotNull null, v[1].toDoubleOrNull() ?: return@mapNotNull null, v[2] == "1")
        }

    fun saveSamples(list: List<com.drivertruth.engine.Sample>) {
        val kept = list.takeLast(com.drivertruth.engine.Learner.MAX_SAMPLES)
        p.edit().putString("samples", kept.joinToString(";") { "%.1f,%.1f,%d".format(java.util.Locale.US, it.net, it.minutes, if (it.accepted) 1 else 0) }).apply()
    }

    fun traffic(): com.drivertruth.engine.TrafficLearner = com.drivertruth.engine.TrafficLearner.decode(p.getString("traffic", null))
    fun saveTraffic(t: com.drivertruth.engine.TrafficLearner) { p.edit().putString("traffic", t.encode()).apply() }
    fun resetLearning() { p.edit().remove("samples").remove("traffic").apply() }

    // --- phone control by voice
    fun control(): Boolean = p.getBoolean("control", false)
    fun setControl(on: Boolean) { p.edit().putBoolean("control", on).apply() }

    fun diagnostics(): Boolean = p.getBoolean("diag", false)

    fun setDiagnostics(on: Boolean) {
        p.edit().putBoolean("diag", on).apply()
        if (!on) diagnosticsFile().delete()
    }

    fun diagnosticsFile(): java.io.File = java.io.File(context.filesDir, "order-screens.txt")

    fun addDiagnostic(line: String) {
        val f = diagnosticsFile()
        if (f.length() > 200_000) f.delete()
        f.appendText(line + "\n")
    }

    /** Whether the voice trigger was switched on. */
    fun voice(): Boolean = p.getBoolean("voice", false)

    fun setVoice(on: Boolean) {
        p.edit().putBoolean("voice", on).apply()
    }

    /** True while the driver has switched screen reading on. The accessibility service only acts when this is true. */
    fun armed(): Boolean = p.getBoolean("armed", false)

    fun setArmed(on: Boolean) {
        p.edit().putBoolean("armed", on).apply()
    }

    fun vehicle(): VehicleProfile {
        val hint = p.getFloat("v_mileage", -1f).toDouble()
        return VehicleProfile(
            name = p.getString("v_name", "") ?: "",
            plate = p.getString("v_plate", "") ?: "",
            summary = p.getString("v_summary", "") ?: "",
            pageUrl = p.getString("v_page", "") ?: "",
            twoWheeler = p.getBoolean("v_two", true),
            mileageHint = hint.takeIf { it > 0 },
            wearHint = p.getFloat("v_wear", 1f).toDouble(),
            ev = p.getBoolean("v_ev", false),
            imageCredit = p.getString("v_credit", "") ?: "",
        )
    }

    fun saveVehicle(v: VehicleProfile) {
        p.edit()
            .putString("v_name", v.name).putString("v_plate", v.plate).putString("v_summary", v.summary)
            .putString("v_page", v.pageUrl).putBoolean("v_two", v.twoWheeler)
            .putFloat("v_mileage", (v.mileageHint ?: -1.0).toFloat()).putFloat("v_wear", v.wearHint.toFloat())
            .putBoolean("v_ev", v.ev).putString("v_credit", v.imageCredit)
            .apply()
    }

    private val imageFile = java.io.File(context.filesDir, "vehicle.img")

    fun vehicleImage(): ByteArray? = if (imageFile.exists()) imageFile.readBytes() else null

    fun saveVehicleImage(bytes: ByteArray?) {
        if (bytes == null) imageFile.delete() else imageFile.writeBytes(bytes)
    }

    /** One ride per line: ts,fare,pickupKm,tripKm,pickupMin,tripMin. Economics is recomputed with current settings. */
    fun rides(): List<LoggedRide> =
        (p.getString("rides", "") ?: "").lineSequence().mapNotNull { line ->
            val f = line.split(',')
            if (f.size != 6) return@mapNotNull null
            val ts = f[0].toLongOrNull() ?: return@mapNotNull null
            val n = f.drop(1).map { it.toDoubleOrNull() ?: return@mapNotNull null }
            runCatching { LoggedRide(ts, Offer(n[0], n[1], n[2], n[3], n[4])) }.getOrNull()
        }.toList()

    fun saveRides(rides: List<LoggedRide>) {
        val text = rides.takeLast(MAX_RIDES).joinToString("\n") {
            "${it.ts},${it.offer.fare},${it.offer.pickupKm},${it.offer.tripKm},${it.offer.pickupMin},${it.offer.tripMin}"
        }
        p.edit().putString("rides", text).apply()
    }

    /** Null until the driver picks a language on first launch. */
    fun language(): Lang? = Lang.fromCode(p.getString("lang", null))

    fun setLanguage(l: Lang) {
        p.edit().putString("lang", l.code).apply()
    }

    /** Whether FareWise was switched on. Restored at launch so live location resumes. */
    fun active(): Boolean = p.getBoolean("active", false)

    fun setActive(on: Boolean) {
        p.edit().putBoolean("active", on).apply()
    }

    fun shiftStart(): Long? = p.getLong("shiftStart", 0L).takeIf { it > 0 }

    fun setShiftStart(ts: Long?) {
        p.edit().putLong("shiftStart", ts ?: 0L).apply()
    }

    companion object { const val MAX_RIDES = 300 }
}
