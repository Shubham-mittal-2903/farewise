package com.drivertruth.engine

/** What could be read off an offer screen. Minutes are null when the screen does not show them. */
data class ParsedOffer(
    val fare: Double,
    val pickupKm: Double,
    val tripKm: Double,
    val pickupMin: Double?,
    val tripMin: Double?,
)

/** A screen element and its children, reduced to just the texts. Lets several offers on one screen be told apart. */
class TextNode(val texts: List<String>, val children: List<TextNode> = emptyList()) {
    fun allTexts(): List<String> = texts + children.flatMap { it.allTexts() }
}

/**
 * Pulls fare, distances and minutes out of the visible texts of a ride-offer screen (in reading order).
 * This is a HEURISTIC written before any real Rapido offer screen was seen: it is deliberately strict and returns null
 * when it is not sure, so the overlay stays quiet instead of showing a wrong number.
 */
object OfferParser {
    private val rupee = Regex("""(?:₹|Rs\.?|INR)\s*([0-9][0-9,]*(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
    // "39+19", "₹39 + ₹19": a base fare plus an add-on. The driver gets both, so they are added.
    private val sumExpr = Regex("""((?:₹\s*)?\d[\d,]*(?:\.\d+)?(?:\s*\+\s*(?:₹\s*)?\d[\d,]*(?:\.\d+)?)+)""")
    private val number = Regex("""\d[\d,]*(?:\.\d+)?""")
    private val addOn = Regex("""^\+\s*(?:₹|Rs\.?)?\s*([0-9][0-9,]*(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
    private val km = Regex("""([0-9]+(?:\.[0-9]+)?)\s*(?:km|kms|kilomet(?:er|re)s?)\b""", RegexOption.IGNORE_CASE)
    private val metres = Regex("""\b([0-9]{2,4})\s*(?:m|mtr|meters?|metres?)\b""", RegexOption.IGNORE_CASE)
    private val minutes = Regex("""([0-9]+)\s*(?:min|mins|minutes?)\b""", RegexOption.IGNORE_CASE)
    private val pickLabel = Regex("""pick|away|reach""", RegexOption.IGNORE_CASE)
    private val dropLabel = Regex("""drop|dest|trip|ride""", RegexOption.IGNORE_CASE)

    private enum class Label { NONE, PICKUP, DROP }

    private data class Dist(val km: Double, val label: Label, var min: Double? = null)

    /**
     * Every offer on the screen, top to bottom, at most [max]. Each offer is the DEEPEST element that still holds a whole
     * offer (fare plus two distances), so two or three order cards side by side come out as separate offers instead of
     * one mixed-up one. Written before any real multi-order Rapido screen was seen: verify against one.
     */
    fun parseAll(root: TextNode, max: Int = 3): List<ParsedOffer> = deepest(root).distinct().take(max)

    private fun deepest(node: TextNode): List<ParsedOffer> {
        val whole = parse(node.allTexts()) ?: return emptyList() // children hold a subset of the texts, so they cannot parse either
        val inner = node.children.flatMap { deepest(it) }
        return inner.ifEmpty { listOf(whole) }
    }

    fun parse(texts: List<String>): ParsedOffer? {
        var fare: Double? = null
        var lastRupee: Double? = null
        val dists = ArrayList<Dist>()
        val mins = ArrayList<Double>()
        var label = Label.NONE

        for (raw in texts) {
            val t = raw.trim()
            if (t.isEmpty()) continue
            // A label seen in this text applies to a distance in the same text or the next one.
            val hasPick = pickLabel.containsMatchIn(t)
            val hasDrop = dropLabel.containsMatchIn(t)
            if (hasPick && !hasDrop) label = Label.PICKUP else if (hasDrop && !hasPick) label = Label.DROP

            val prevRupee = lastRupee // the rupee amount of the PREVIOUS text, for an add-on shown on its own line
            for (m in rupee.findAll(t)) {
                val v = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
                if (v in 1.0..20000.0 && (fare == null || v > fare)) fare = v
                lastRupee = v
            }
            // Sum written in one text. Without a rupee sign it only counts when the whole text is the sum ("39+19").
            for (m in sumExpr.findAll(t)) {
                if ("₹" !in t && "rs" !in t.lowercase() && m.value.trim() != t) continue
                val sum = number.findAll(m.value).sumOf { it.value.replace(",", "").toDoubleOrNull() ?: 0.0 }
                if (sum in 1.0..20000.0 && (fare == null || sum > fare)) fare = sum
            }
            // Add-on shown as its own text right after the fare: "₹39", then "+₹19".
            addOn.find(t)?.let { m ->
                val extra = m.groupValues[1].replace(",", "").toDoubleOrNull()
                val base = prevRupee
                if (extra != null && base != null) {
                    val sum = base + extra
                    if (sum in 1.0..20000.0 && (fare == null || sum > fare)) fare = sum
                }
            }
            val kmHits = km.findAll(t).toList()
            val before = dists.size
            for (m in kmHits) {
                val v = m.groupValues[1].toDoubleOrNull() ?: continue
                if (v in 0.0..300.0) dists += Dist(v, label)
            }
            if (kmHits.isEmpty()) {
                for (m in metres.findAll(t)) {
                    val v = (m.groupValues[1].toDoubleOrNull() ?: continue) / 1000.0
                    dists += Dist(v, label)
                }
            }
            for (m in minutes.findAll(t)) {
                val v = m.groupValues[1].toDoubleOrNull() ?: continue
                if (v !in 0.0..300.0) continue
                // Real Rapido prints "2.3 km (7 mins)": the minutes belong to the distance in the same text.
                if (dists.size > before && dists.last().min == null) dists.last().min = v else mins += v
            }
        }

        val f = fare ?: return null
        if (dists.size < 2) return null
        // Prefer labels; fall back to reading order (pickup first).
        val pick = dists.firstOrNull { it.label == Label.PICKUP }
        val drop = dists.firstOrNull { it.label == Label.DROP && it !== pick }
        val (p, d) = if (pick != null && drop != null) pick to drop else dists[0] to dists[1]
        // Minutes printed next to a distance win. Loose minutes elsewhere on the screen fill the gaps in reading order.
        val loose = mins.iterator()
        val pm = p.min ?: if (mins.size >= 2 && loose.hasNext()) loose.next() else null
        val tm = d.min ?: if (loose.hasNext() && (mins.size >= 2 || (p.min == null && mins.size == 1))) loose.next() else null
        return ParsedOffer(fare = f, pickupKm = p.km, tripKm = d.km, pickupMin = pm, tripMin = tm)
    }
}
