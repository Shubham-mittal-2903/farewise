package com.drivertruth.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume

/** Generic client name only: no personal details go into requests. */
private const val UA = "DriverTruth/0.1 (Android; vehicle and route lookup)"

class HttpError(val code: Int, val body: String) : Exception("HTTP $code") {
    /** Short human-readable reason, taken from a JSON error message when the server sends one. */
    fun reason(): String = runCatching {
        JSONObject(body).getJSONObject("error").getString("message")
    }.getOrDefault(body.take(120).ifBlank { "HTTP $code" })
}

object Http {
    fun get(url: String): ByteArray = request(url, "GET", null, emptyMap())

    fun postJson(url: String, body: String, headers: Map<String, String>): ByteArray = request(url, "POST", body, headers)

    private fun request(url: String, method: String, body: String?, headers: Map<String, String>): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 8_000
            c.readTimeout = 12_000
            c.setRequestProperty("User-Agent", UA)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            if (code !in 200..299) throw HttpError(code, String(bytes))
            return bytes
        } finally {
            c.disconnect()
        }
    }
}

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

// ---------------------------------------------------------------- vehicle lookup

data class CatalogEntry(val name: String, val twoWheeler: Boolean, val mileage: Double, val wear: Double, val ev: Boolean)

data class ImageHit(val url: String, val credit: String)

data class WikiInfo(val title: String, val summary: String, val imageUrl: String?, val pageUrl: String)

object VehicleLookup {
    // Brand words alone must not count as a match: "Hero Glamour" must not match "Hero Splendor".
    private val brands = setOf("hero", "honda", "tvs", "bajaj", "maruti", "suzuki", "tata", "mahindra", "yamaha", "royal", "enfield", "ola", "ather")

    private val vehicleWords = listOf(
        "motorcycle", "scooter", "moped", "hatchback", "sedan", "suv", "rickshaw", "three-wheeler", "automobile",
        "vehicle", "pickup truck", "motorbike", "electric car", "compact car", "crossover",
    )

    fun catalog(context: Context): List<CatalogEntry> {
        val root = JSONObject(context.assets.open("vehicles.json").bufferedReader().use { it.readText() })
        val out = ArrayList<CatalogEntry>()
        root.optJSONArray("petrol_two_wheelers")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                out += CatalogEntry(it.getString("name"), true, it.getDouble("default_mileage"), it.optDouble("wear_per_km_assumed", 1.0), false)
            }
        }
        root.optJSONArray("cng")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                out += CatalogEntry(it.getString("name"), false, it.getDouble("default_mileage"), it.optDouble("wear_per_km_assumed", 1.2), false)
            }
        }
        root.optJSONArray("ev")?.let { a ->
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                // Stored as kWh per km; the engine takes km per unit, so invert.
                out += CatalogEntry(it.getString("name"), false, 1.0 / it.getDouble("kwh_per_km"), it.optDouble("wear_per_km_assumed", 0.5), true)
            }
        }
        return out
    }

    private fun tokens(s: String) = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }

    /** Best catalog entry sharing at least one non-brand word with the query, or null. */
    fun match(query: String, entries: List<CatalogEntry>): CatalogEntry? {
        val q = tokens(query)
        var best: CatalogEntry? = null
        var bestScore = 0
        for (e in entries) {
            val n = tokens(e.name)
            val shared = q.filter { it in n }
            if (shared.none { it !in brands }) continue
            if (shared.size > bestScore) { best = e; bestScore = shared.size }
        }
        return best
    }

    /**
     * A freely licensed photo from Wikimedia Commons, with the licence and author for the on-screen credit.
     * Only accepts a file whose name shares a non-brand word with the query, so "Hero Glamour" never returns a Splendor.
     */
    fun commonsImage(query: String): ImageHit? {
        // Plain query first; a vehicle-type hint is only added if that finds nothing relevant. Adding hints up front
        // pulled in unrelated rickshaw photos for motorcycle names.
        for (hint in listOf("", " motorcycle", " car")) {
            commonsSearch(query, query + hint)?.let { return it }
        }
        return null
    }

    private fun commonsSearch(query: String, search: String): ImageHit? {
        val url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search&gsrnamespace=6&gsrlimit=8" +
            "&gsrsearch=" + enc(search) + "&prop=imageinfo&iiprop=url%7Cextmetadata%7Cmime&iiurlwidth=900"
        val pages = JSONObject(String(Http.get(url))).optJSONObject("query")?.optJSONObject("pages") ?: return null
        val want = tokens(query).filter { it !in brands }
        val hits = pages.keys().asSequence().map { pages.getJSONObject(it) }.sortedBy { it.optInt("index", 99) }.toList()
        for (p in hits) {
            val title = p.optString("title").lowercase()
            if (want.none { it in title }) continue
            val info = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            if (info.optString("mime") !in setOf("image/jpeg", "image/png")) continue
            val thumb = info.optString("thumburl").ifBlank { info.optString("url") }
            if (thumb.isBlank()) continue
            val meta = info.optJSONObject("extmetadata")
            val licence = meta?.optJSONObject("LicenseShortName")?.optString("value").orEmpty()
            val artist = meta?.optJSONObject("Artist")?.optString("value").orEmpty()
                .replace(Regex("<[^>]*>"), "").replace("&amp;", "&").trim().take(60)
            val credit = listOf("Wikimedia Commons", licence, artist).filter { it.isNotBlank() }.joinToString(" · ")
            return ImageHit(thumb, credit)
        }
        return null
    }

    /** Wikipedia intro + thumbnail for the best search hit. Network call: run off the main thread. */
    fun wikipedia(query: String): WikiInfo? {
        val url = "https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=1" +
            "&gsrsearch=" + enc(query) + "&prop=pageimages%7Cextracts%7Cinfo&piprop=thumbnail&pithumbsize=900" +
            "&exintro=1&explaintext=1&exsentences=3&inprop=url"
        val pages = JSONObject(String(Http.get(url))).optJSONObject("query")?.optJSONObject("pages") ?: return null
        val key = pages.keys().asSequence().firstOrNull() ?: return null
        val p = pages.getJSONObject(key)
        // Search is fuzzy: "TVS Radeon" returned AMD's graphics software. Accept only pages that read like a vehicle
        // and mention a model word from the query.
        val text = (p.optString("title") + " " + p.optString("extract")).lowercase()
        val isVehicle = vehicleWords.any { it in text }
        val mentionsModel = tokens(query).filter { it !in brands }.any { it in text }
        if (!isVehicle || !mentionsModel) return null
        return WikiInfo(
            title = p.optString("title"),
            summary = p.optString("extract").trim(),
            imageUrl = p.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.isNotBlank() },
            pageUrl = p.optString("fullurl"),
        )
    }
}

// ---------------------------------------------------------------- location and routes

class NoLocationException : Exception("no location")

object Loc {
    /** Freshest known fix, or one new fix within 10 s. Caller must already hold a location permission. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 120_000) return last
        val provider = providers.firstOrNull() ?: return last
        val fresh = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                if (Build.VERSION.SDK_INT >= 30) {
                    lm.getCurrentLocation(provider, null, context.mainExecutor) { cont.resume(it) }
                } else {
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(provider, object : LocationListener {
                        override fun onLocationChanged(location: Location) { cont.resume(location) }
                        @Deprecated("old API") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                    }, Looper.getMainLooper())
                }
            }
        }
        return fresh ?: last
    }
}

data class Leg(val km: Double, val min: Double)

class PlaceNotFoundException(val text: String) : Exception("place not found: $text")

/**
 * Key-less route for demos: the phone's own Geocoder finds the places (biased to the driver's area) and the public
 * OSRM demo server gives the road distance and free-flow time. NO live traffic, and the demo server is not meant for
 * heavy or commercial use. The Google path (with traffic) is the real one; this only lets the feature be shown.
 */
object OsmRoutes {
    @Suppress("DEPRECATION")
    fun geocode(context: Context, text: String, near: Location?): Pair<Double, Double>? {
        if (!android.location.Geocoder.isPresent()) return null
        val g = android.location.Geocoder(context, java.util.Locale("en", "IN"))
        val list = if (near != null) {
            g.getFromLocationName(text, 1, near.latitude - 0.4, near.longitude - 0.4, near.latitude + 0.4, near.longitude + 0.4)
        } else {
            g.getFromLocationName(text, 1)
        }
        return list?.firstOrNull()?.let { it.latitude to it.longitude }
    }

    /** Street-level address for a fix, or empty if the phone's Geocoder has none. Network may be used by the Geocoder. */
    @Suppress("DEPRECATION")
    fun reverse(context: Context, lat: Double, lng: Double): String {
        if (!android.location.Geocoder.isPresent()) return ""
        val g = android.location.Geocoder(context, java.util.Locale("en", "IN"))
        val a = g.getFromLocation(lat, lng, 1)?.firstOrNull() ?: return ""
        return (a.getAddressLine(0) ?: "").take(120)
    }

    fun leg(from: Pair<Double, Double>, to: Pair<Double, Double>): Leg {
        val url = "https://router.project-osrm.org/route/v1/driving/${from.second},${from.first};${to.second},${to.first}?overview=false"
        val routes = JSONObject(String(Http.get(url))).optJSONArray("routes")
        if (routes == null || routes.length() == 0) throw IllegalStateException("No route found for these places")
        val r = routes.getJSONObject(0)
        return Leg(r.getDouble("distance") / 1000.0, r.getDouble("duration") / 60.0)
    }
}

object Routes {
    fun latLng(lat: Double, lng: Double): JSONObject =
        JSONObject().put("location", JSONObject().put("latLng", JSONObject().put("latitude", lat).put("longitude", lng)))

    fun address(text: String): JSONObject = JSONObject().put("address", text)

    /**
     * One leg through the Google Routes API with live traffic. Two-wheelers ask for TWO_WHEELER first and fall back to DRIVE
     * if the API rejects that mode for the area. Needs the driver's own API key. Pricing for traffic-aware requests applies.
     */
    fun leg(key: String, origin: JSONObject, destination: JSONObject, twoWheeler: Boolean): Leg {
        fun call(mode: String): Leg {
            val body = JSONObject()
                .put("origin", origin).put("destination", destination)
                .put("travelMode", mode).put("routingPreference", "TRAFFIC_AWARE")
                .put("regionCode", "IN").put("languageCode", "en").toString()
            val resp = Http.postJson(
                "https://routes.googleapis.com/directions/v2:computeRoutes", body,
                mapOf("X-Goog-Api-Key" to key, "X-Goog-FieldMask" to "routes.distanceMeters,routes.duration"),
            )
            val routes = JSONObject(String(resp)).optJSONArray("routes")
            if (routes == null || routes.length() == 0) throw IllegalStateException("No route found for these places")
            val r = routes.getJSONObject(0)
            return Leg(r.optInt("distanceMeters", 0) / 1000.0, r.getString("duration").removeSuffix("s").toDouble() / 60.0)
        }
        return if (twoWheeler) try { call("TWO_WHEELER") } catch (e: HttpError) { call("DRIVE") } else call("DRIVE")
    }
}
