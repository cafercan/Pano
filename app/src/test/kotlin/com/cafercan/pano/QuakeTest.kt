package com.cafercan.pano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class QuakeTest {
    private val g = 9.81
    private val rate = 50 // Hz, SENSOR_DELAY_GAME on the phone
    private val dt = 1000L / rate
    private val noise = Random(1)

    /** Feeds [seconds] of samples; [extra] adds acceleration (x, y, z) at time s since the segment began. */
    private fun QuakeDetector.feed(
        seconds: Double,
        tilt: Double = 0.0,
        extra: (Double) -> Triple<Double, Double, Double> = { Triple(0.0, 0.0, 0.0) },
    ): List<QuakeEvent> {
        val out = ArrayList<QuakeEvent>()
        val n = (seconds * rate).toInt()
        for (i in 0 until n) {
            val s = i.toDouble() / rate
            val (ex, ey, ez) = extra(s)
            val nz = { noise.nextDouble(-0.01, 0.01) }
            now += dt
            // Phone lying flat; tilt rotates gravity around the x axis.
            val e = add(now, ex + nz(), g * sin(tilt) + ey + nz(), g * cos(tilt) + ez + nz())
            if (e != null) out += e
        }
        return out
    }

    private var now = 0L

    private fun shake(amp: Double, hz: Double = 2.0) = { s: Double ->
        Triple(amp * sin(2 * PI * hz * s), amp * 0.5 * cos(2 * PI * hz * s), 0.0)
    }

    @Test
    fun armsAfterThirtySecondsOfStillness() {
        val d = QuakeDetector()
        d.feed(29.0)
        assertEquals(QuakeState.ARMING, d.state)
        d.feed(1.5)
        assertEquals(QuakeState.ARMED, d.state)
    }

    @Test
    fun sustainedShakingRaisesTheAlarm() {
        val d = QuakeDetector()
        d.feed(31.0)
        val events = d.feed(4.0, extra = shake(0.4))
        assertEquals(1, events.size)
        assertEquals(QuakeState.ALARM, d.state)
        // Peak ≈ |(0.4, 0.2)| ≈ 0.45 m/s² ≈ 45 gal.
        assertTrue(events[0].peakGal in 35.0..55.0)
    }

    @Test
    fun noAlarmWhileNotYetArmed() {
        val d = QuakeDetector()
        d.feed(10.0)
        assertTrue(d.feed(4.0, extra = shake(0.4)).isEmpty())
    }

    @Test
    fun aSingleKnockOnTheTableIsIgnored() {
        val d = QuakeDetector()
        d.feed(31.0)
        // 3 m/s² knock ringing down within ~0.2 s.
        val events = d.feed(5.0, extra = { s ->
            val a = if (s < 0.4) 3.0 * exp(-s / 0.07) * sin(2 * PI * 20 * s) else 0.0
            Triple(0.0, 0.0, a)
        })
        assertTrue(events.isEmpty())
        assertEquals(QuakeState.ARMED, d.state)
    }

    @Test
    fun weakShakingBelowTheFloorIsIgnored() {
        val d = QuakeDetector()
        d.feed(31.0)
        assertTrue(d.feed(5.0, extra = shake(0.05)).isEmpty())
    }

    @Test
    fun pickingThePhoneUpDisarmsIt() {
        val d = QuakeDetector()
        d.feed(31.0)
        // Lifted and tilted by 30° while being moved around.
        val events = d.feed(3.0, tilt = 30 * PI / 180, extra = shake(1.5, 1.0))
        assertTrue(events.isEmpty())
        assertTrue(d.state == QuakeState.ARMING || d.state == QuakeState.MOVING)
        // Put down again (tilted stays tilted): re-arms after 30 s.
        d.feed(31.0, tilt = 30 * PI / 180)
        assertEquals(QuakeState.ARMED, d.state)
    }

    @Test
    fun touchesSuppressDetection() {
        val d = QuakeDetector()
        d.feed(31.0)
        val events = ArrayList<QuakeEvent>()
        // Someone taps the screen every second for 5 s while it wobbles.
        repeat(5) {
            d.touched(now)
            events += d.feed(1.0, extra = shake(0.4))
        }
        assertTrue(events.isEmpty())
    }

    @Test
    fun afterTheAlarmItReArmsOnlyAfterStillnessAgain() {
        val d = QuakeDetector()
        d.feed(31.0)
        assertEquals(1, d.feed(4.0, extra = shake(0.4)).size)
        d.alarmOver(now)
        assertEquals(QuakeState.ARMING, d.state)
        assertTrue(d.feed(10.0, extra = shake(0.4)).isEmpty())
        d.feed(31.0)
        assertEquals(QuakeState.ARMED, d.state)
    }
}
