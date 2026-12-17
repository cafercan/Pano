package com.cafercan.pano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class DetailModelTest {
    private fun t(s: String): Long = LocalDateTime.parse(s).atZone(IST).toInstant().toEpochMilli()

    private fun flatProfile(v: Int): Profile {
        val start = t("2026-12-07T00:00:00")
        return Profile((0 until 7 * 96).map { Point(start + it * 15 * MINUTE, v) })
    }

    @Test
    fun cityForecastUsesTheTotalIndex() {
        val now = t("2026-12-17T14:00:00")
        val f = forecastTotal(Reading(60, 80, 40, now), flatProfile(40))
        assertEquals(57, f.first().v)   // 40 + 20·e^(−15/90)
        // Anadolu is the city forecast times its share (80/60), before rounding.
        assertEquals(76, forecastAnadolu(Reading(60, 80, 40, now), flatProfile(40)).first().v)
    }

    @Test
    fun valueAtInterpolatesFromNowIntoTheForecast() {
        val now = t("2026-12-17T14:05:00")
        val f = listOf(Point(t("2026-12-17T14:15:00"), 60), Point(t("2026-12-17T14:30:00"), 90))
        assertEquals(50, valueAt(Point(now, 50), f, now))
        assertEquals(55, valueAt(Point(now, 50), f, t("2026-12-17T14:10:00")))
        // 30 minutes from 14:05 is 14:35, past the last point.
        assertNull(valueAt(Point(now, 50), f, now + 30 * MINUTE))
        assertEquals(80, valueAt(Point(now, 50), f, t("2026-12-17T14:25:00")))
    }

    @Test
    fun nextLevelChangeFindsTheFirstDifferentLevel() {
        val f = listOf(
            Point(t("2026-12-17T18:00:00"), 55),
            Point(t("2026-12-17T18:15:00"), 52),
            Point(t("2026-12-17T18:30:00"), 45),
            Point(t("2026-12-17T18:45:00"), 20),
        )
        assertEquals(LevelChange(t("2026-12-17T18:30:00"), Level.ORTA), nextLevelChange(60, f))
        assertNull(nextLevelChange(60, f.take(2)))
    }

    @Test
    fun typicalShareIsTheMedianRatioWithinLimits() {
        val s = listOf(Sample(1, 60, 50), Sample(2, 55, 50), Sample(3, 90, 50), Sample(4, 10, 0))
        // Ratios 1.2, 1.1, 1.8 (zero total skipped): median 1.2.
        assertEquals(1.2, typicalShare(s, 1.0), 1e-9)
        assertEquals(1.5, typicalShare(listOf(Sample(1, 100, 10)), 1.0), 1e-9)
        assertEquals(0.9, typicalShare(emptyList(), 0.9), 1e-9)
    }

    @Test
    fun comparisonUsesOwnSamplesWhenAvailable() {
        val now = t("2026-12-17T15:00:00")
        val samples = listOf(Sample(now - DAY + 2 * MINUTE, 57, 50))
        val totals = listOf(Point(now - 7 * DAY, 40))
        val rows = compareNow(Reading(55, 60, 50, now), samples, totals, flatProfile(50), 1.1)
        assertEquals(listOf("Bugün", "Normal", "Dün", "Geçen hafta"), rows.map { it.label })
        assertEquals(Compare("Bugün", 60, false), rows[0])
        assertEquals(Compare("Normal", 55, false), rows[1])          // 50 × 1.1
        assertEquals(Compare("Dün", 57, false), rows[2])             // own sample
        assertEquals(Compare("Geçen hafta", 44, true), rows[3])      // city 40 × 1.1, estimated
    }

    @Test
    fun comparisonLeavesGapsEmpty() {
        val now = t("2026-12-17T15:00:00")
        val rows = compareNow(Reading(55, 60, 50, now), emptyList(), emptyList(), null, 1.0)
        assertNull(rows[1].v)
        assertNull(rows[2].v)
        assertNull(rows[3].v)
        assertFalse(rows[0].estimated)
    }

    @Test
    fun normalDayCoversTheWholeDayInQuarterHours() {
        val day0 = t("2026-12-17T00:00:00")
        val n = normalDay(flatProfile(50), day0, 1.2)
        assertEquals(97, n.size)                 // 00:00 … 24:00
        assertTrue(n.all { it.v == 60 })
        assertEquals(day0 + DAY, n.last().t)
    }
}
