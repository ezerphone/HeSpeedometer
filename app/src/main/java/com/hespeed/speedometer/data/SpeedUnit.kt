package com.hespeed.speedometer.data

/** Speed unit. Internally everything is tracked in meters/second, converted for display. */
enum class SpeedUnit(val labelRes: Int) {
    KMH(com.hespeed.speedometer.R.string.speed_unit_kmh),
    MPH(com.hespeed.speedometer.R.string.speed_unit_mph),
    KNOT(com.hespeed.speedometer.R.string.speed_unit_knot);

    /** Convert a speed in meters/second to this unit. */
    fun fromMetersPerSecond(mps: Float): Float = when (this) {
        KMH -> mps * 3.6f
        MPH -> mps * 2.2369363f
        KNOT -> mps * 1.9438445f
    }

    /** Convert a distance in meters to the matching distance unit (km, miles, nautical miles). */
    fun distanceFromMeters(meters: Double): Double = when (this) {
        KMH -> meters / 1000.0
        MPH -> meters / 1609.344
        KNOT -> meters / 1852.0
    }

    val distanceUnitLabel: String
        get() = when (this) {
            KMH -> "ק״מ"
            MPH -> "mi"
            KNOT -> "nm"
        }

    /** Typical maximum value used to scale the analog gauge, in this unit. */
    val gaugeMax: Int
        get() = when (this) {
            KMH -> 220
            MPH -> 140
            KNOT -> 120
        }

    companion object {
        fun fromOrdinalSafe(i: Int): SpeedUnit = values().getOrElse(i) { KMH }
    }
}
