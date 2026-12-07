package com.drivertruth.engine

/** Traffic-light colour for one number. NORMAL is shown in black. */
enum class Light { GREEN, NORMAL, RED }

/**
 * The driver's own bands. Defaults follow the request: net profit above 80 is green, 50 to 80 is normal, below 50 is red.
 * The time bands (25 and 40 minutes) are ASSUMPTIONS and should be tuned by the driver.
 */
data class LightRules(
    val netGood: Double = 80.0,
    val netBad: Double = 50.0,
    val timeGood: Double = 25.0,
    val timeBad: Double = 40.0,
) {
    init {
        require(netGood >= netBad) { "netGood must not be below netBad" }
        require(timeGood <= timeBad) { "timeGood must not be above timeBad" }
    }
}

/**
 * Colours an order by how well it fits the day's target. The driver sets a target and the hours they will work; what is
 * still needed per hour of the shift becomes the yardstick. Idle time between rides is an ASSUMPTION (40%): a shift hour
 * is only partly spent riding, so the rate needed while actually riding is higher than the rate needed per shift hour.
 */
object TargetLights {
    const val IDLE_SHARE = 0.4

    fun neededPerRideHour(state: TargetState, idleShare: Double = IDLE_SHARE): Double = state.requiredRate / (1.0 - idleShare)

    /**
     * Best (green) when the order earns at least 1.2x what is needed per riding hour, worst (red) below 0.8x,
     * normal (black) in between. A loss is always red. Call only when the target is not yet reached.
     */
    fun light(
        rideNet: Double,
        rideMinutes: Double,
        state: TargetState,
        good: Double = 1.2,
        bad: Double = 0.8,
        idleShare: Double = IDLE_SHARE,
    ): Light {
        if (rideNet <= 0.0) return Light.RED
        if (rideMinutes <= 0.0) return Light.NORMAL
        val needed = neededPerRideHour(state, idleShare)
        if (needed.isInfinite()) return Light.RED // money left but no time left
        val rate = rideNet / (rideMinutes / 60.0)
        val q = rate / needed
        return when {
            q >= good -> Light.GREEN
            q < bad -> Light.RED
            else -> Light.NORMAL
        }
    }

    /** How hard the target is: needed per shift hour divided by what the driver usually earns per shift hour. */
    fun difficulty(state: TargetState, usualPerRideHour: Double, idleShare: Double = IDLE_SHARE): Double {
        val usualPerShiftHour = usualPerRideHour * (1.0 - idleShare)
        return if (usualPerShiftHour <= 0.0) Double.POSITIVE_INFINITY else state.requiredRate / usualPerShiftHour
    }
}

data class Lighted(val net: Double, val minutes: Double, val netLight: Light, val timeLight: Light, val verdict: Light)

object Lights {
    fun net(net: Double, r: LightRules = LightRules()): Light = when {
        net > r.netGood -> Light.GREEN
        net < r.netBad -> Light.RED
        else -> Light.NORMAL
    }

    /** Shorter is better: up to timeGood is green, past timeBad is red. */
    fun time(minutes: Double, r: LightRules = LightRules()): Light = when {
        minutes <= r.timeGood -> Light.GREEN
        minutes > r.timeBad -> Light.RED
        else -> Light.NORMAL
    }

    /** Any red makes the ride not worthy. Worthy only when both are green. Everything else is normal. */
    fun verdict(net: Light, time: Light): Light = when {
        net == Light.RED || time == Light.RED -> Light.RED
        net == Light.GREEN && time == Light.GREEN -> Light.GREEN
        else -> Light.NORMAL
    }

    fun evaluate(net: Double, minutes: Double, r: LightRules = LightRules()): Lighted {
        val n = net(net, r)
        val t = time(minutes, r)
        return Lighted(net, minutes, n, t, verdict(n, t))
    }
}
