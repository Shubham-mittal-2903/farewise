package com.drivertruth.app

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import com.drivertruth.engine.Benchmarks
import com.drivertruth.engine.Economics
import com.drivertruth.engine.FeeConfig
import com.drivertruth.engine.Gates
import com.drivertruth.engine.Offer
import com.drivertruth.engine.RideEconomics
import com.drivertruth.engine.RideImpact
import com.drivertruth.engine.Score
import com.drivertruth.engine.TargetMode
import com.drivertruth.engine.TargetState
import com.drivertruth.engine.Verdict
import com.drivertruth.engine.VehicleCost
import com.drivertruth.engine.Weights
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything the verdict card needs. [timeEstimated] is true when minutes were guessed from distance instead of measured. */
data class Analysis(
    val offer: Offer,
    val econ: RideEconomics,
    val verdict: Verdict,
    val ownMedians: Boolean,
    val state: TargetState?,
    val impact: RideImpact?,
    val timeEstimated: Boolean,
)

data class RouteResult(val toPickup: Leg, val trip: Leg, val source: String)

data class FindResult(val found: Boolean, val catalog: CatalogEntry?, val wiki: WikiInfo?)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    var settings by mutableStateOf(store.settings()); private set
    var rides by mutableStateOf(store.rides()); private set
    var shiftStart by mutableStateOf(store.shiftStart()); private set
    var nowMs by mutableStateOf(System.currentTimeMillis()); private set
    var language by mutableStateOf(store.language()); private set
    var vehicle by mutableStateOf(store.vehicle()); private set
    var vehicleImage by mutableStateOf(decode(store.vehicleImage())); private set

    val strings: Strings get() = stringsFor(language ?: Lang.HINGLISH, getApplication())

    private fun decode(bytes: ByteArray?): ImageBitmap? =
        bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }

    fun chooseLanguage(l: Lang) { language = l; store.setLanguage(l) }

    fun tick() { nowMs = System.currentTimeMillis() }

    fun updateSettings(s: Settings) { settings = s; store.save(s) }

    fun startShift() { shiftStart = System.currentTimeMillis().also { store.setShiftStart(it) } }

    fun endShift() { shiftStart = null; store.setShiftStart(null); store.setEarnedBase(0.0); store.setManualRides(0); manualRides = 0 }

    /** Starts the day's target: how many hours the driver will work and what they already earned. */
    fun beginShift(target: Double, hours: Double, alreadyEarned: Double) {
        updateSettings(settings.copy(targetNet = target, plannedHours = hours))
        store.setEarnedBase(alreadyEarned)
        store.setManualRides(0); manualRides = 0
        startShift()
    }

    /** Rides and money the driver typed in, for what the reader cannot see. */
    var manualRides by mutableStateOf(store.manualRides()); private set
    private var manualTick by mutableStateOf(0)

    fun typedEarned(): Double = store.earnedBase().also { if (manualTick < 0) return 0.0 }

    fun addEarned(delta: Double) {
        store.setEarnedBase((store.earnedBase() + delta).coerceAtLeast(0.0))
        manualTick++
    }

    fun addManualRides(d: Int) {
        manualRides = (manualRides + d).coerceAtLeast(0)
        store.setManualRides(manualRides)
    }

    /** True once the driver chose "Skip target" in this run of the app, so they are not asked again until it restarts. */
    var targetSkipped by mutableStateOf(false); private set

    fun skipTarget() { targetSkipped = true }

    /** Whether FareWise should ask for target and hours now: no shift running and not skipped. */
    fun needsShiftSetup(): Boolean = shiftStart == null && !targetSkipped

    /** What the driver usually nets per riding hour (own median, or a placeholder until 20 rides are logged). */
    fun usualPerRideHour(): Double = TargetCalc.usualPerRideHour(store)

    fun logRide(offer: Offer) {
        rides = (rides + LoggedRide(System.currentTimeMillis(), offer)).takeLast(Store.MAX_RIDES)
        store.saveRides(rides)
    }

    /** The reader service logs accepted rides straight to storage, so the screens re-read it. */
    fun refreshRides() {
        val stored = store.rides()
        if (stored.size != rides.size || stored.lastOrNull()?.ts != rides.lastOrNull()?.ts) rides = stored
    }

    fun removeLastRide() { refreshRides(); rides = rides.dropLast(1); store.saveRides(rides) }

    fun clearRides() { rides = emptyList(); store.saveRides(rides) }

    // ------------------------------------------------------------ vehicle

    fun updatePlate(plate: String) {
        vehicle = vehicle.copy(plate = plate.uppercase().take(14))
        store.saveVehicle(vehicle)
    }

    /** Looks the name up in the bundled catalog and on Wikipedia, saves what it finds. Network: runs on the IO dispatcher. */
    suspend fun findVehicle(name: String): FindResult = withContext(Dispatchers.IO) {
        val catalog = runCatching { VehicleLookup.match(name, VehicleLookup.catalog(getApplication())) }.getOrNull()
        val wiki = runCatching { VehicleLookup.wikipedia(name) }.getOrNull()
        if (catalog == null && wiki == null) return@withContext FindResult(false, null, null)
        // Commons first: it carries licence and author for the credit. Wikipedia's page image is the fallback.
        val hit = runCatching { VehicleLookup.commonsImage(name) }
            .onFailure { android.util.Log.w("DriverTruth", "commons lookup failed", it) }.getOrNull()
        val imageUrl = hit?.url ?: wiki?.imageUrl
        val credit = hit?.credit ?: if (wiki?.imageUrl != null) "Wikipedia" else ""
        val bytes = imageUrl?.let {
            runCatching { Http.get(it) }.onFailure { e -> android.util.Log.w("DriverTruth", "image download failed", e) }.getOrNull()
        }
        android.util.Log.i("DriverTruth", "find '$name': commons=${hit?.url} wiki=${wiki?.imageUrl} bytes=${bytes?.size}")
        store.saveVehicleImage(bytes)
        val v = VehicleProfile(
            name = name.trim(),
            plate = vehicle.plate,
            summary = wiki?.summary.orEmpty(),
            pageUrl = wiki?.pageUrl.orEmpty(),
            twoWheeler = catalog?.twoWheeler ?: true,
            mileageHint = catalog?.mileage,
            wearHint = catalog?.wear ?: 1.0,
            ev = catalog?.ev ?: false,
            imageCredit = if (bytes != null) credit else "",
        )
        store.saveVehicle(v)
        withContext(Dispatchers.Main) { vehicle = v; vehicleImage = decode(bytes) }
        FindResult(true, catalog, wiki)
    }

    /** Copies the catalog's mileage and wear cost into Settings. The driver still confirms them there. */
    fun applyVehicleMileage() {
        val m = vehicle.mileageHint ?: return
        updateSettings(settings.copy(mileage = m, wearPerKm = vehicle.wearHint))
    }

    // ------------------------------------------------------------ route

    /**
     * Phone location to pickup, then pickup to drop, both through Google Routes with traffic.
     * The caller must already hold a location permission.
     */
    suspend fun routeLegs(pickup: String, drop: String): RouteResult {
        val loc = LiveLocation.fix ?: Loc.current(getApplication()) ?: throw NoLocationException()
        val key = settings.mapsKey
        val two = vehicle.twoWheeler
        val app = getApplication<Application>()
        return withContext(Dispatchers.IO) {
            if (key.isNotBlank()) {
                val toPickup = Routes.leg(key, Routes.latLng(loc.latitude, loc.longitude), Routes.address(pickup), two)
                val trip = Routes.leg(key, Routes.address(pickup), Routes.address(drop), two)
                RouteResult(toPickup, trip, "Google Maps (live traffic)")
            } else {
                val p = OsmRoutes.geocode(app, pickup, loc) ?: throw PlaceNotFoundException(pickup)
                val d = OsmRoutes.geocode(app, drop, loc) ?: throw PlaceNotFoundException(drop)
                RouteResult(OsmRoutes.leg(loc.latitude to loc.longitude, p), OsmRoutes.leg(p, d), "OpenStreetMap demo (no traffic)")
            }
        }
    }

    /** Resolves the live fix to a street address for display. A separate, visible step: only runs while the UI shows it. */
    suspend fun reverseAddress(lat: Double, lng: Double): String =
        withContext(Dispatchers.IO) { runCatching { OsmRoutes.reverse(getApplication(), lat, lng) }.getOrDefault("") }

    // Shared with the voice trigger, which can arm reading while the app is in the background.
    val reading: Boolean get() = ReadingFlag.on

    init { ReadingFlag.on = store.armed() }

    fun switchReading(on: Boolean) { ReadingFlag.on = on; store.setArmed(on) }

    var voice by mutableStateOf(store.voice()); private set

    fun switchVoice(on: Boolean) { voice = on; store.setVoice(on) }

    var active by mutableStateOf(store.active()); private set

    fun switchActive(on: Boolean) { active = on; store.setActive(on) }

    /** Rough starting mileage when a vehicle is not in the list. Clearly generic: the driver should replace it. */
    fun applyGeneric(name: String, mileage: Double, wear: Double, twoWheeler: Boolean, ev: Boolean = false) {
        vehicle = vehicle.copy(
            name = name.ifBlank { vehicle.name }, twoWheeler = twoWheeler, mileageHint = mileage, wearHint = wear, ev = ev,
        )
        store.saveVehicle(vehicle)
        applyVehicleMileage()
    }

    // ------------------------------------------------------------ economics

    private fun vehicleCost() = VehicleCost.fromMileage(settings.mileage, settings.unitPrice, settings.wearPerKm)
    private fun fee() = FeeConfig(settings.feePerRide, settings.feePercent)

    fun economicsOf(o: Offer) = Economics.compute(o, vehicleCost(), fee())

    /** Net of rides taken since the shift started, minus the flat daily fee. Null when no shift is running. */
    fun todayEarned(): Double? = targetState()?.earned

    fun targetState(): TargetState? {
        if (shiftStart == null) return null
        if ((rides.isEmpty() && nowMs < 0) || manualTick < 0) return null // reads `rides` and the typed amount so the UI refreshes
        return TargetCalc.state(store, nowMs)
    }

    /**
     * Instant verdict. If [pickupMin] and [tripMin] are given (from Google Maps) they are used and confidence is higher.
     * Otherwise minutes are ESTIMATED from distance with fixed city speeds (assumption), confidence is capped lower
     * and the UI says "estimate".
     */
    fun analyse(fare: Double, pickupKm: Double, tripKm: Double, pickupMin: Double? = null, tripMin: Double? = null): Analysis? {
        if (fare <= 0 || tripKm <= 0 || pickupKm < 0) return null
        val measured = pickupMin != null && tripMin != null
        val offer = Offer(
            fare = fare,
            pickupKm = pickupKm,
            tripKm = tripKm,
            pickupMin = pickupMin ?: (pickupKm / PICKUP_KMH * 60),
            tripMin = tripMin ?: (tripKm / TRIP_KMH * 60),
        )
        val econ = economicsOf(offer)
        val history = rides.map { economicsOf(it.offer) }
        val own = history.size >= MIN_HISTORY
        val bench = Benchmarks.fromHistory(history, MIN_HISTORY)
        val gates = Gates.fromBenchmarks(bench, maxPickupKm = settings.maxPickupKm)
        val confidence = if (measured) MEASURED_TIME_CONFIDENCE else TIME_ESTIMATE_CONFIDENCE
        val verdict = Score.verdict(offer, econ, Score.confidence(confidence), bench, Weights(), gates)
        val state = targetState()
        val impact = state?.let { TargetMode.impact(it, econ.net, econ.totalHours) }
        return Analysis(offer, econ, verdict, own, state, impact, timeEstimated = !measured)
    }

    companion object {
        const val MIN_HISTORY = 20
        const val PICKUP_KMH = 18.0
        const val TRIP_KMH = 25.0
        const val TIME_ESTIMATE_CONFIDENCE = 0.85
        const val MEASURED_TIME_CONFIDENCE = 0.95
    }
}
