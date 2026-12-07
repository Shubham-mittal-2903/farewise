package com.drivertruth.app

import com.drivertruth.engine.Benchmarks
import com.drivertruth.engine.Economics
import com.drivertruth.engine.FeeConfig
import com.drivertruth.engine.TargetState
import com.drivertruth.engine.VehicleCost

/**
 * The day's target state, computed the same way for the app screens and for the screen reader service.
 * Earned money = what the driver said they already had + net of rides they logged since the shift started - the daily platform fee.
 * The reader cannot see which order the driver accepted, so only rides logged in the app count.
 */
object TargetCalc {
    fun state(store: Store, nowMs: Long): TargetState? {
        val start = store.shiftStart() ?: return null
        val s = store.settings()
        val vehicle = VehicleCost.fromMileage(s.mileage, s.unitPrice, s.wearPerKm)
        val fee = FeeConfig(s.feePerRide, s.feePercent)
        val nets = store.rides().filter { it.ts >= start }.map { Economics.compute(it.offer, vehicle, fee).net }
        val earned = Economics.dayNet(nets, dailyPlatformFee = s.dailyFee) + store.earnedBase()
        val worked = ((nowMs - start) / 3_600_000.0).coerceAtLeast(0.0)
        // A forgotten shift must not colour tomorrow's orders red: it expires an hour after its planned end (and after 16 h at most).
        if (worked > s.plannedHours + 1.0 || worked > 16.0) {
            store.setShiftStart(null)
            store.setEarnedBase(0.0)
            return null
        }
        return TargetState(
            target = s.targetNet,
            earned = earned,
            hoursWorked = worked,
            hoursRemaining = (s.plannedHours - worked).coerceAtLeast(0.0),
        )
    }

    /** What the driver usually nets per hour of riding: their own median once there are enough rides, else a placeholder. */
    fun usualPerRideHour(store: Store): Double {
        val s = store.settings()
        val vehicle = VehicleCost.fromMileage(s.mileage, s.unitPrice, s.wearPerKm)
        val fee = FeeConfig(s.feePerRide, s.feePercent)
        val history = store.rides().map { Economics.compute(it.offer, vehicle, fee) }
        return Benchmarks.fromHistory(history, AppViewModel.MIN_HISTORY).netPerHour
    }
}
