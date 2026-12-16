package com.settingfilm.meter

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pure exposure math. Times in seconds, compensation and errors in stops (+ = more light). */
object Exposure {
    val ISOS = listOf(50, 100, 125, 160, 200, 400, 800, 1600, 3200)
    val APERTURES = listOf(1.4, 2.0, 2.8, 4.0, 5.6, 8.0, 11.0, 16.0, 22.0)
    val SHUTTERS = listOf(
        1 / 4000.0, 1 / 2000.0, 1 / 1000.0, 1 / 500.0, 1 / 250.0, 1 / 125.0, 1 / 60.0,
        1 / 30.0, 1 / 15.0, 1 / 8.0, 1 / 4.0, 1 / 2.0, 1.0, 2.0, 4.0, 8.0, 15.0, 30.0,
    )

    /** Scene brightness at ISO 100 from what the phone camera used. */
    fun ev100(aperture: Double, seconds: Double, iso: Double, calibration: Double = 0.0) =
        log2(aperture * aperture / seconds) - log2(iso / 100) + calibration

    /** The EV the film camera must be set to. */
    fun evSet(ev100: Double, filmIso: Int, compensation: Double) =
        ev100 + log2(filmIso / 100.0) - compensation

    fun shutterFor(evSet: Double, aperture: Double) = aperture * aperture / 2.0.pow(evSet)

    fun apertureFor(evSet: Double, seconds: Double) = sqrt(seconds * 2.0.pow(evSet))

    /** Closest value on a log scale, i.e. closest in stops. */
    fun nearest(values: List<Double>, exact: Double) = values.minBy { abs(log2(it / exact)) }

    /** How much more light the snapped shutter gives than the exact one, in stops. */
    fun shutterError(chosen: Double, exact: Double) = log2(chosen / exact)

    /** How much more light the snapped aperture gives than the exact one, in stops. */
    fun apertureError(chosen: Double, exact: Double) = 2 * log2(exact / chosen)

    fun formatShutter(seconds: Double): String =
        if (seconds >= 1) "${seconds.roundToInt()}s" else "1/${(1 / seconds).roundToInt()}"

    fun formatAperture(n: Double): String =
        if (n < 10) "f/${String.format(Locale.ROOT, "%.1f", n).removeSuffix(".0")}" else "f/${n.roundToInt()}"

    /** Stops in thirds, e.g. 1.333 -> "+1⅓", -0.667 -> "−⅔", 0 -> "0". */
    fun formatStops(stops: Double): String {
        val thirds = (stops * 3).roundToInt()
        if (thirds == 0) return "0"
        val sign = if (thirds > 0) "+" else "−"
        val whole = abs(thirds) / 3
        val frac = when (abs(thirds) % 3) { 1 -> "⅓"; 2 -> "⅔"; else -> "" }
        return sign + (if (whole > 0) "$whole" else "") + frac
    }
}
