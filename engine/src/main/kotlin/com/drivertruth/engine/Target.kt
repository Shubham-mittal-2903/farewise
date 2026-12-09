package com.drivertruth.engine

/**
 * Daily net target state. Hours are working hours (breaks excluded).
 * No completion probability here on purpose: that needs at least 15 past shifts (see report section 17).
 */
data class TargetState(
    val target: Double,
    val earned: Double,
    val hoursWorked: Double,
    val hoursRemaining: Double,
) {
    init {
        require(target >= 0 && hoursWorked >= 0 && hoursRemaining >= 0) { "invalid target state" }
    }

    val remaining get() = (target - earned).coerceAtLeast(0.0)
    val reached get() = earned >= target

    /** INR per hour still needed. Infinite if money is left but no time. */
    val requiredRate
        get() = when {
            remaining == 0.0 -> 0.0
            hoursRemaining > 0 -> remaining / hoursRemaining
            else -> Double.POSITIVE_INFINITY
        }

    /** INR per hour so far. Zero in the first quarter hour: money typed in at the start would otherwise look like a huge rate. */
    val currentRate get() = if (hoursWorked >= MIN_HOURS_FOR_RATE) earned / hoursWorked else 0.0

    /** >1 ahead of pace, <1 behind. Null until there is data on both sides. */
    val pace: Double?
        get() = if (hoursWorked >= MIN_HOURS_FOR_RATE && requiredRate > 0 && requiredRate.isFinite()) currentRate / requiredRate else null

    val projected get() = earned + currentRate * hoursRemaining


    companion object { const val MIN_HOURS_FOR_RATE = 0.25 }

    /** Hours to finish at the current rate, null with no rate yet. */
    val etaHours: Double? get() = if (currentRate > 0) remaining / currentRate else null
}

data class RideImpact(
    val newRemaining: Double,
    val newRequiredRate: Double,
    val improvesTrajectory: Boolean,
)

object TargetMode {

    /** Does taking this ride lower the rate the driver still needs per hour? */
    fun impact(state: TargetState, rideNet: Double, rideHours: Double, idleHoursAfter: Double = 0.0): RideImpact {
        val after = state.copy(
            earned = state.earned + rideNet,
            hoursRemaining = (state.hoursRemaining - rideHours - idleHoursAfter).coerceAtLeast(0.0),
        )
        return RideImpact(after.remaining, after.requiredRate, after.requiredRate < state.requiredRate)
    }
}

/** Safety rails. These only ever produce rest prompts, never urgency. */
object Fatigue {
    const val MAX_CONTINUOUS_HOURS = 4.0
    const val DEFAULT_SHIFT_CAP_HOURS = 10.0

    fun breakDue(continuousHours: Double, limit: Double = MAX_CONTINUOUS_HOURS) = continuousHours >= limit

    fun overCap(plannedHours: Double, cap: Double = DEFAULT_SHIFT_CAP_HOURS) = plannedHours > cap
}
