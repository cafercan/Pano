package com.cafercan.pano

import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Ataşehir, the same point as the weather. */
const val HOME_LAT = 40.98
const val HOME_LON = 29.12

data class SunTimes(val rise: Long, val set: Long) {
    /** Midway between sunrise and sunset: in an east-facing home the sun has left by then. */
    val noon: Long get() = (rise + set) / 2
}

/**
 * Sunrise and sunset (NOAA's simplified solar position equations, within about a minute at
 * mid latitudes), or null when the sun does not rise or set that day.
 */
fun sunTimes(date: LocalDate, lat: Double = HOME_LAT, lon: Double = HOME_LON): SunTimes? {
    val g = 2 * PI / date.lengthOfYear() * (date.dayOfYear - 1)
    val eqTime = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) -
        0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
    val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) +
        0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
    val phi = Math.toRadians(lat)
    // 90.833°: refraction and the sun's radius.
    val c = cos(Math.toRadians(90.833)) / (cos(phi) * cos(decl)) - tan(phi) * tan(decl)
    if (c < -1 || c > 1) return null
    val ha = Math.toDegrees(acos(c))
    val midnight = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun at(minutes: Double) = midnight + (minutes * MINUTE).toLong()
    return SunTimes(
        rise = at(720 - 4 * (lon + ha) - eqTime),
        set = at(720 - 4 * (lon - ha) - eqTime),
    )
}

private const val NIGHT = 0.10f
private const val MORNING = 0.40f
private const val AFTERNOON = 0.25f
private const val RAMP = 30 * MINUTE

/**
 * Screen brightness for an east-facing room: 40 % while the morning sun is in, 25 % after
 * it has gone (from midway between sunrise and sunset), 10 % at night; each change eases in
 * over an hour centred on it.
 */
fun brightnessAt(t: Long, sun: SunTimes): Float {
    fun step(at: Long, from: Float, to: Float): Float = when {
        t <= at - RAMP -> from
        t >= at + RAMP -> to
        else -> from + (to - from) * (t - (at - RAMP)).toFloat() / (2 * RAMP)
    }
    return when {
        t < (sun.rise + sun.noon) / 2 -> step(sun.rise, NIGHT, MORNING)
        t < (sun.noon + sun.set) / 2 -> step(sun.noon, MORNING, AFTERNOON)
        else -> step(sun.set, AFTERNOON, NIGHT)
    }
}
