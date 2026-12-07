package com.drivertruth.engine

object Economics {

    /**
     * Net = fare + bonus - platform - energy - wear - extra.
     * Day-level fixed costs (daily platform fee, EMI, insurance) are NOT here; see [dayNet].
     * A ride with zero distance or zero time yields 0 for the per-km / per-hour ratios instead of dividing by zero.
     */
    fun compute(offer: Offer, vehicle: VehicleCost, fee: FeeConfig = FeeConfig()): RideEconomics {
        val gross = offer.fare + offer.bonus
        val km = offer.totalKm
        val hours = offer.totalMin / 60.0
        val energy = km * vehicle.unitsPerKm * vehicle.unitPrice
        val wear = km * vehicle.wearPerKm
        val platform = fee.perRide + gross * fee.percent / 100.0
        val net = gross - platform - energy - wear - offer.extraCost
        return RideEconomics(
            gross = gross,
            totalKm = km,
            totalHours = hours,
            energyCost = energy,
            wearCost = wear,
            platformCost = platform,
            extraCost = offer.extraCost,
            net = net,
            netPerKm = if (km > 0) net / km else 0.0,
            netPerHour = if (hours > 0) net / hours else 0.0,
            deadhead = if (km > 0) offer.pickupKm / km else 0.0,
            margin = if (gross > 0) net / gross else 0.0,
        )
    }

    /** Day net = sum of ride nets - daily platform fee - fixed costs allocated to the day. */
    fun dayNet(rideNets: List<Double>, dailyPlatformFee: Double = 0.0, fixedCostPerDay: Double = 0.0): Double =
        rideNets.sum() - dailyPlatformFee - fixedCostPerDay
}
