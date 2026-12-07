package com.drivertruth.engine

/**
 * Per-vehicle running cost. Energy is expressed as units per km so petrol (litres),
 * CNG (kg) and EV (kWh) all use the same maths. All values are driver-confirmed inputs.
 */
data class VehicleCost(
    val unitsPerKm: Double,      // litres/km, kg/km or kWh/km
    val unitPrice: Double,       // INR per litre / kg / kWh
    val wearPerKm: Double = 0.0, // INR per km: tyres, service, battery share (user setting)
) {
    init {
        require(unitsPerKm >= 0 && unitPrice >= 0 && wearPerKm >= 0) { "costs must be >= 0" }
    }

    companion object {
        /** Petrol/CNG: mileage given as km per litre (or per kg). */
        fun fromMileage(kmPerUnit: Double, unitPrice: Double, wearPerKm: Double = 0.0): VehicleCost {
            require(kmPerUnit > 0) { "mileage must be > 0" }
            return VehicleCost(1.0 / kmPerUnit, unitPrice, wearPerKm)
        }
    }
}

/** Platform deductions. Both default to 0: never assume a universal commission. */
data class FeeConfig(
    val perRide: Double = 0.0,
    val percent: Double = 0.0, // 0..100, applied to fare + bonus
) {
    init {
        require(perRide >= 0 && percent in 0.0..100.0) { "invalid fee config" }
    }
}

/** What the driver sees on an offer. Anything unknown must be estimated by the caller and flagged. */
data class Offer(
    val fare: Double,
    val pickupKm: Double,
    val tripKm: Double,
    val pickupMin: Double,
    val tripMin: Double,
    val bonus: Double = 0.0,
    val waitMin: Double = 0.0,
    val extraCost: Double = 0.0, // tolls, parking
) {
    init {
        require(fare >= 0 && bonus >= 0 && extraCost >= 0) { "money must be >= 0" }
        require(pickupKm >= 0 && tripKm >= 0) { "distances must be >= 0" }
        require(pickupMin >= 0 && tripMin >= 0 && waitMin >= 0) { "times must be >= 0" }
    }

    val totalKm get() = pickupKm + tripKm
    val totalMin get() = pickupMin + tripMin + waitMin
}

data class RideEconomics(
    val gross: Double,
    val totalKm: Double,
    val totalHours: Double,
    val energyCost: Double,
    val wearCost: Double,
    val platformCost: Double,
    val extraCost: Double,
    val net: Double,
    val netPerKm: Double,
    val netPerHour: Double,
    val deadhead: Double, // pickupKm / totalKm
    val margin: Double,   // net / gross
)
