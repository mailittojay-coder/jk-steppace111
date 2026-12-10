package com.steppace.core

import java.util.Locale
import kotlin.math.roundToInt

/** Display formatting for distance, pace, speed and durations in either unit system. */
object Format {
    private const val KM_PER_MILE = Calc.METERS_PER_MILE / 1000.0

    fun distance(meters: Double, units: UnitSystem): String {
        val v = if (units == UnitSystem.METRIC) meters / 1000.0 else meters / Calc.METERS_PER_MILE
        return String.format(Locale.getDefault(), "%.2f", v)
    }

    fun distanceUnit(units: UnitSystem) = if (units == UnitSystem.METRIC) "km" else "mi"

    fun paceUnit(units: UnitSystem) = if (units == UnitSystem.METRIC) "/km" else "/mi"

    fun speedUnit(units: UnitSystem) = if (units == UnitSystem.METRIC) "km/h" else "mph"

    /** Pace as m:ss per km (or per mile). Null or absurd values show as "--:--". */
    fun pace(secPerKm: Double?, units: UnitSystem): String {
        if (secPerKm == null || !secPerKm.isFinite()) return "--:--"
        val seconds = if (units == UnitSystem.METRIC) secPerKm else secPerKm * KM_PER_MILE
        val total = seconds.roundToInt()
        if (total <= 0 || total >= 100 * 60) return "--:--"
        return String.format(Locale.getDefault(), "%d:%02d", total / 60, total % 60)
    }

    fun speed(mps: Double?, units: UnitSystem): String {
        if (mps == null) return "--"
        val v = if (units == UnitSystem.METRIC) mps * 3.6 else mps * 3.6 / KM_PER_MILE
        return String.format(Locale.getDefault(), "%.1f", v)
    }

    /** Clock-style duration: 05:09 or 1:02:05. */
    fun duration(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0L)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, sec)
        } else {
            String.format(Locale.getDefault(), "%02d:%02d", m, sec)
        }
    }

    /** Short human duration: "1h 23m" or "23m". */
    fun activeTime(totalSeconds: Long): String {
        val minutes = totalSeconds / 60
        return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
    }

    fun cadence(spm: Double?): String = if (spm == null) "--" else spm.roundToInt().toString()
}
