package com.drivertruth.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.view.View
import android.widget.TextView
import android.widget.Toast
import com.drivertruth.engine.AcceptTracker
import com.drivertruth.engine.Economics
import com.drivertruth.engine.FeeConfig
import com.drivertruth.engine.Light
import com.drivertruth.engine.LightRules
import com.drivertruth.engine.Lighted
import com.drivertruth.engine.Lights
import com.drivertruth.engine.Offer
import com.drivertruth.engine.OfferParser
import com.drivertruth.engine.ParsedOffer
import com.drivertruth.engine.TargetLights
import com.drivertruth.engine.TextNode
import com.drivertruth.engine.VehicleCost
import kotlin.math.roundToInt

const val RAPIDO_CAPTAIN = "com.rapido.rider"

/**
 * READ-ONLY. While the driver has switched reading on and Rapido Captain is in front, this reads the visible text,
 * works out net profit and total time for each order on screen (up to three), and draws a small card in the top-left corner.
 *
 * It never taps, swipes, accepts or declines anything, it only listens to Rapido Captain (see accessibility_service_config.xml),
 * it keeps no copy of what it reads (unless the driver switches on the diagnostics file), and the overlay lets touches pass through so it cannot block the Accept button.
 * Rapido's terms on third-party tools were NOT read: using this on a real account is the driver's own risk.
 */
class OfferReaderService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private var overlay: OfferOverlay? = null
    private var lastScan = 0L
    private var lastLog = ""
    private val tracker = AcceptTracker()
    private var autoLoggedTs: Long? = null
    private val hide = Runnable { overlay?.hide() }

    // Self-learning: orders seen on screen, waiting to be filed as "accepted" or "passed".
    private class Seen(val net: Double, val minutes: Double, val at: Long)
    private val seen = LinkedHashMap<String, Seen>()
    private val traffic by lazy { store.traffic() }
    private var trafficDirty = 0

    private fun key(p: ParsedOffer) = "%.0f-%.1f-%.1f".format(java.util.Locale.US, p.fare, p.pickupKm, p.tripKm)

    private fun fileSample(k: String, accepted: Boolean) {
        val x = seen.remove(k) ?: return
        if (!store.learnOn()) return
        store.saveSamples(store.samples() + com.drivertruth.engine.Sample(x.net, x.minutes, accepted))
    }

    /** Orders not taken within 45 s of first being seen count as passed. */
    private fun flushPassed(now: Long) {
        seen.filterValues { now - it.at > 45_000 }.keys.toList().forEach { fileSample(it, false) }
    }

    override fun onServiceConnected() {
        store = Store(this)
        overlay = OfferOverlay(this)
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !store.armed()) return
        if (event.packageName?.toString() != RAPIDO_CAPTAIN) return
        val now = SystemClock.uptimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            onTap(event, now) // never throttled: this says which offer the driver accepted
            return
        }
        if (now - lastScan < 250) return
        lastScan = now

        val root = rootInActiveWindow ?: return
        val tree = snapshot(root, 0, intArrayOf(MAX_NODES))
        debugLog(tree.allTexts())

        val offers = OfferParser.parseAll(tree, MAX_ORDERS)
        if (offers.isEmpty()) {
            // No offer on screen: did the one just seen turn into a trip, or did a trip get cancelled?
            when (val e = tracker.onScreen(tree.allTexts(), now)) {
                is AcceptTracker.Event.Taken -> logTaken(e.offer)
                AcceptTracker.Event.Cancelled -> removeAutoLogged()
                null -> Unit
            }
            return // not sure: stay quiet rather than show a wrong number
        }
        tracker.onOffers(offers, now)
        show(offers)
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, HIDE_AFTER_MS)
    }

    /** Reads what was tapped and the offer card around it. Observes the driver's own tap; performs none. */
    private fun onTap(event: AccessibilityEvent, now: Long) {
        val texts = ArrayList<String>()
        event.text.forEach { texts += it.toString() }
        event.contentDescription?.let { texts += it.toString() }
        var card: ParsedOffer? = null
        var node = event.source
        if (node != null) texts += snapshot(node, 0, intArrayOf(40)).allTexts()
        var steps = 0
        while (node != null && card == null && steps++ < 8) {
            // The first ancestor holding exactly one whole offer is the tapped card.
            val found = OfferParser.parseAll(snapshot(node, 0, intArrayOf(MAX_NODES)), MAX_ORDERS)
            if (found.size > 1) break
            card = found.singleOrNull()
            node = node.parent
        }
        if (store.diagnostics()) runCatching { store.addDiagnostic("TAP: " + texts.take(20).joinToString(" | ")) }
        tracker.onClick(texts, card, now)
    }

    private fun logTaken(p: ParsedOffer) {
        val pickupMin = pickupMinutes(p)
        val tripMin = tripMinutes(p)
        fileSample(key(p), true)
        val ride = LoggedRide(System.currentTimeMillis(), Offer(p.fare, p.pickupKm, p.tripKm, pickupMin, tripMin))
        store.saveRides(store.rides() + ride)
        autoLoggedTs = ride.ts
        Toast.makeText(this, "FareWise: ride logged ₹${p.fare.roundToInt()}", Toast.LENGTH_LONG).show()
    }

    private fun removeAutoLogged() {
        val ts = autoLoggedTs ?: return
        store.saveRides(store.rides().filterNot { it.ts == ts })
        autoLoggedTs = null
        Toast.makeText(this, "FareWise: cancelled ride removed", Toast.LENGTH_LONG).show()
    }

    override fun onInterrupt() { overlay?.hide() }

    override fun onDestroy() {
        overlay?.hide()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun hourNow() = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)

    /** Printed pickup time if there is one, else what this hour of the day has taught us, else a fixed city speed. */
    private fun pickupMinutes(p: ParsedOffer): Double =
        p.pickupMin ?: traffic.takeIf { store.learnOn() }?.pickupMinutes(hourNow(), p.pickupKm) ?: (p.pickupKm / AppViewModel.PICKUP_KMH * 60)

    private fun tripMinutes(p: ParsedOffer): Double =
        p.tripMin ?: traffic.takeIf { store.learnOn() }?.tripMinutes(hourNow(), p.tripKm) ?: (p.tripKm / AppViewModel.TRIP_KMH * 60)

    private fun show(offers: List<ParsedOffer>) {
        val s = store.settings()
        val vehicle = VehicleCost.fromMileage(s.mileage, s.unitPrice, s.wearPerKm)
        val fee = FeeConfig(s.feePerRide, s.feePercent)
        val fixed = runCatching { LightRules(s.netGood, s.netBad, s.timeGood, s.timeBad) }.getOrDefault(LightRules())
        // Once enough accepted and passed orders are on record, the driver's own choices set the bands.
        val rules = if (store.learnOn()) com.drivertruth.engine.Learner.rules(store.samples(), fixed) else fixed
        val t = stringsFor(store.language() ?: Lang.HINGLISH, this)
        // With a shift target running, orders are coloured by how well they fit it. Otherwise (or once the target is
        // reached) the fixed bands from Settings are used.
        val target = TargetCalc.state(store, System.currentTimeMillis())?.takeIf { !it.reached }
        val lighted = offers.map { p ->
            val pickupMin = pickupMinutes(p)
            val tripMin = tripMinutes(p)
            // Real printed pickup time = one real speed reading for this hour. Learn it.
            if (store.learnOn() && p.pickupMin != null && seen[key(p)] == null) {
                traffic.learn(hourNow(), p.pickupKm, p.pickupMin!!)
                if (++trafficDirty >= 3) { store.saveTraffic(traffic); trafficDirty = 0 }
            }
            val econ = Economics.compute(Offer(p.fare, p.pickupKm, p.tripKm, pickupMin, tripMin), vehicle, fee)
            val minutes = pickupMin + tripMin
            if (target == null) {
                Lights.evaluate(econ.net, minutes, rules)
            } else {
                val fit = TargetLights.light(econ.net, minutes, target)
                Lighted(econ.net, minutes, netLight = fit, timeLight = Lights.time(minutes, rules), verdict = fit)
            }
        }
        val header = when {
            target != null -> t.ovLeft.format(target.remaining.roundToInt().toString(), target.requiredRate.finiteText())
            store.shiftStart() != null -> t.ovDone
            else -> null
        }
        val nowMs = SystemClock.uptimeMillis()
        offers.forEachIndexed { i, p -> seen.getOrPut(key(p)) { Seen(lighted[i].net, lighted[i].minutes, nowMs) } }
        flushPassed(nowMs)
        // "~" marks a time guessed from distance (either leg), as opposed to one Rapido printed on the screen.
        overlay?.show(lighted, t, header, offers.map { it.pickupMin == null || it.tripMin == null })
    }

    private fun Double.finiteText(): String = if (isFinite()) roundToInt().toString() else "∞"

    /** One pass over the screen. Keeps the tree shape so separate order cards can be told apart. */
    private fun snapshot(node: AccessibilityNodeInfo, depth: Int, budget: IntArray): TextNode {
        val own = ArrayList<String>(2)
        val text = node.text?.toString()
        if (!text.isNullOrBlank()) own += text
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() && it != text }?.let { own += it }
        val kids = ArrayList<TextNode>()
        if (depth < MAX_DEPTH) {
            for (i in 0 until node.childCount) {
                if (budget[0] <= 0) break
                val child = node.getChild(i) ?: continue
                budget[0]--
                kids += snapshot(child, depth + 1, budget)
                @Suppress("DEPRECATION") child.recycle()
            }
        }
        return TextNode(own, kids)
    }

    /** Debug builds only, and only to this phone's logcat: lets the parser be checked against a real offer screen. */
    private fun debugLog(texts: List<String>) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        // With diagnostics on, trip screens are kept too: their wording decides whether auto-logging works.
        if (!store.diagnostics() && texts.none { "₹" in it || "km" in it.lowercase() }) return
        val line = texts.take(80).joinToString(" | ")
        if (line != lastLog) {
            lastLog = line
            Log.i("FareWiseRead", line)
            // logcat rolls over within hours; the file keeps it until the driver can be helped. Opt-in only.
            if (store.diagnostics()) runCatching { store.addDiagnostic(line) }
        }
    }

    companion object {
        private const val HIDE_AFTER_MS = 2_500L
        private const val MAX_ORDERS = 3
        private const val MAX_NODES = 600
        private const val MAX_DEPTH = 30

        @Volatile private var instance: OfferReaderService? = null

        /** True only while Android actually has the service bound, not merely switched on in Settings. */
        fun connected(): Boolean = instance != null

        /** Shows three sample orders for 7 seconds so the driver can see the overlay without waiting for a real order. */
        fun preview(): Boolean {
            val svc = instance ?: return false
            svc.handler.post {
                val t = stringsFor(svc.store.language() ?: Lang.HINGLISH, svc)
                val items = listOf(
                    Lighted(96.0, 24.0, Light.GREEN, Light.GREEN, Light.GREEN),
                    Lighted(62.0, 31.0, Light.NORMAL, Light.NORMAL, Light.NORMAL),
                    Lighted(23.0, 44.0, Light.RED, Light.RED, Light.RED),
                )
                svc.overlay?.show(items, t, "₹820 left · need ₹120/h", listOf(false, true, true))
                svc.handler.removeCallbacks(svc.hide)
                svc.handler.postDelayed(svc.hide, 7_000L)
            }
            return true
        }

        /** Starts an activity through the connected accessibility service. Returns false if the service is not running. */
        fun launch(intent: android.content.Intent): Boolean {
            val s = instance ?: return false
            return runCatching { s.startActivity(intent) }.isSuccess
        }
    }
}

/**
 * A small card in the top-left corner with one compact row per order (up to three): net profit, total time, verdict.
 * Small on purpose, so it does not cover the fare that Rapido shows. Plain views drawn as an accessibility overlay,
 * so no "display over other apps" permission is needed.
 */
class OfferOverlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val card = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(5), dp(4), dp(7), dp(4))
        background = frame(Color.GRAY)
    }

    /** Frosted white card with a thin neon edge in the colour of the best order on screen. */
    private fun frame(edge: Int) = GradientDrawable().apply {
        setColor(Color.argb(242, 250, 252, 255)); cornerRadius = dp(14).toFloat(); setStroke(dp(2), edge)
    }

    private var attached = false

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), service.resources.displayMetrics).toInt()

    private fun statusBarHeight(): Int {
        val id = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) service.resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun color(l: Light) = when (l) {
        Light.GREEN -> Color.parseColor("#0E9F4A")
        Light.RED -> Color.parseColor("#E5354B")
        Light.NORMAL -> Color.parseColor("#12151F")
    }

    private fun neon(l: Light) = when (l) {
        Light.GREEN -> Color.parseColor("#3DF08A")
        Light.RED -> Color.parseColor("#FF5C6C")
        Light.NORMAL -> Color.parseColor("#7C86A8")
    }

    private fun label(text: String, light: Light?, sp: Float = 15f) = TextView(service).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTypeface(typeface, Typeface.BOLD)
        this.text = text
        setTextColor(if (light == null) Color.GRAY else color(light))
        setPadding(0, 0, dp(6), 0)
    }

    /** One order: coloured edge bar, big net profit, time, and a filled verdict pill. */
    private fun row(n: Int, showIndex: Boolean, l: Lighted, t: Strings, estimated: Boolean) = LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(1), 0, dp(1))
        addView(View(service).apply {
            background = GradientDrawable().apply { setColor(neon(l.verdict)); cornerRadius = dp(3).toFloat() }
        }, LinearLayout.LayoutParams(dp(3), dp(24)).apply { rightMargin = dp(5) })
        if (showIndex) addView(label("$n", null, 10f).apply { setPadding(0, 0, dp(5), 0) })
        addView(label("₹${l.net.roundToInt()}", l.netLight, 16f))
        addView(label("${if (estimated) "~" else ""}${l.minutes.roundToInt()} ${t.ovMin}", l.timeLight, 12f))
        addView(TextView(service).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setTypeface(typeface, Typeface.BOLD)
            text = when (l.verdict) { Light.GREEN -> t.ovWorthy; Light.NORMAL -> t.ovNormal; Light.RED -> t.ovNot }.uppercase()
            setTextColor(Color.WHITE)
            letterSpacing = 0.05f
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply { setColor(color(l.verdict)); cornerRadius = dp(10).toFloat() }
        })
    }

    fun show(items: List<Lighted>, t: Strings, header: String? = null, estimated: List<Boolean> = emptyList()) {
        card.removeAllViews()
        val best = when {
            items.any { it.verdict == Light.GREEN } -> Light.GREEN
            items.all { it.verdict == Light.RED } -> Light.RED
            else -> Light.NORMAL
        }
        card.background = frame(neon(best))
        if (header != null) card.addView(label(header, null, 9.5f))
        items.forEachIndexed { i, l -> card.addView(row(i + 1, items.size > 1, l, t, estimated.getOrElse(i) { true })) }
        if (!attached) {
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                // Not focusable and not touchable: taps go straight through to Rapido, so Accept is never blocked.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(4); y = statusBarHeight() + dp(2) }
            runCatching { wm.addView(card, lp); attached = true }
        }
    }

    fun hide() {
        if (attached) { runCatching { wm.removeView(card) }; attached = false }
    }
}
