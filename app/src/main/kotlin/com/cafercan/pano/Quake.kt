package com.cafercan.pano

import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/*
 * Felt-shaking detector for a phone lying still on a desk. Not an early warning system.
 *
 * Arming: gravity direction steady (within 3°) and little vibration for 30 s.
 * Disarming: gravity direction moves by more than 8° (picked up; a quake shakes, it does not tilt).
 * Trigger: 1-s mean of the gravity-free acceleration ≥ max(4 × long-term mean, 0.1 m/s²)
 * for at least 2 s, dips shorter than 0.3 s forgiven. A knock lifts the 1-s window
 * for about a second only.
 */

enum class QuakeState { MOVING, ARMING, ARMED, ALARM }

data class QuakeEvent(val at: Long, val peakGal: Double)

class QuakeDetector {
    companion object {
        const val ARM_MS = 30_000L
        const val STILL_DEG = 3.0
        const val LIFT_DEG = 8.0
        const val STILL_ACC = 0.3      // m/s², 1-s mean
        const val FLOOR_ACC = 0.1      // m/s², ≈ 10 gal
        const val STA_LTA = 4.0
        const val STA_MS = 1_000L
        const val LTA_TAU_MS = 30_000.0
        const val GRAVITY_TAU_MS = 1_000.0
        const val SUSTAIN_MS = 2_000L
        const val DIP_MS = 300L
        const val TOUCH_MS = 3_000L
    }

    var state = QuakeState.MOVING
        private set

    private var last = -1L
    private val grav = DoubleArray(3)
    private val anchor = DoubleArray(3)
    private var stillSince = 0L

    private val window = ArrayDeque<Pair<Long, Double>>()
    private var windowSum = 0.0
    private var lta = 0.0

    private var candStart = -1L
    private var lastAbove = 0L
    private var peak = 0.0
    private var touchedUntil = 0L

    /** Short-term (1 s) mean of the gravity-free acceleration, m/s²; for logging and the screen. */
    val sta: Double get() = if (window.isEmpty()) 0.0 else windowSum / window.size

    /** One accelerometer sample, m/s², [t] in ms. Returns an event when the alarm goes off. */
    fun add(t: Long, x: Double, y: Double, z: Double): QuakeEvent? {
        if (last < 0) {
            grav[0] = x; grav[1] = y; grav[2] = z
            grav.copyInto(anchor)
            stillSince = t; last = t
            state = QuakeState.ARMING
            return null
        }
        val dt = (t - last).coerceIn(1L, 200L).toDouble()
        last = t
        val a = 1 - exp(-dt / GRAVITY_TAU_MS)
        grav[0] += a * (x - grav[0]); grav[1] += a * (y - grav[1]); grav[2] += a * (z - grav[2])
        val dx = x - grav[0]; val dy = y - grav[1]; val dz = z - grav[2]
        val m = sqrt(dx * dx + dy * dy + dz * dz)

        window.addLast(t to m); windowSum += m
        while (window.first().first < t - STA_MS) windowSum -= window.removeFirst().second
        val sta = sta

        if (state == QuakeState.ALARM) return null

        val turned = angle(grav, anchor)
        when (state) {
            QuakeState.ARMED -> if (turned > LIFT_DEG) restartStillness(t)
            else -> {
                if (turned > STILL_DEG || sta > STILL_ACC) restartStillness(t)
                else {
                    state = QuakeState.ARMING
                    if (t - stillSince >= ARM_MS) state = QuakeState.ARMED
                }
            }
        }

        if (state != QuakeState.ARMED || t < touchedUntil) {
            candStart = -1
            if (state != QuakeState.MOVING) lta += (1 - exp(-dt / LTA_TAU_MS)) * (m - lta)
            return null
        }

        if (sta >= max(STA_LTA * lta, FLOOR_ACC)) {
            if (candStart < 0) { candStart = t; peak = 0.0 }
            lastAbove = t
            peak = max(peak, m)
            if (t - candStart >= SUSTAIN_MS) {
                state = QuakeState.ALARM
                candStart = -1
                return QuakeEvent(t, peak * 100)
            }
        } else {
            if (candStart >= 0 && t - lastAbove > DIP_MS) candStart = -1
            if (candStart < 0) lta += (1 - exp(-dt / LTA_TAU_MS)) * (m - lta)
        }
        return null
    }

    /** The screen was touched: hands on the phone are not an earthquake. */
    fun touched(t: Long) {
        touchedUntil = t + TOUCH_MS
        candStart = -1
    }

    /** The alarm was silenced: listen again only after the phone has been still for 30 s. */
    fun alarmOver(t: Long) {
        state = QuakeState.ARMING
        restartStillness(t)
        state = QuakeState.ARMING
    }

    private fun restartStillness(t: Long) {
        state = QuakeState.MOVING
        stillSince = t
        grav.copyInto(anchor)
        candStart = -1
    }

    private fun angle(u: DoubleArray, v: DoubleArray): Double {
        val nu = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2])
        val nv = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        if (nu < 1e-6 || nv < 1e-6) return 0.0
        val c = ((u[0] * v[0] + u[1] * v[1] + u[2] * v[2]) / (nu * nv)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(c))
    }
}
