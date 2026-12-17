package com.cafercan.pano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ModelTest {
    private fun t(s: String): Long = LocalDateTime.parse(s).atZone(IST).toInstant().toEpochMilli()

    @Test
    fun parseNowReadsAllThreeIndexes() {
        val r = parseNow("""{"TI":53,"TI_An":54,"TI_Av":51}""", 1000L)
        assertEquals(Reading(53, 54, 51, 1000L), r)
    }

    @Test
    fun parseHistoryUsesIstanbulTimeAndSorts() {
        val p = parseHistory(
            """[{"TrafficIndex":54,"TrafficIndexDate":"2026-12-17T14:13:00"},
                {"TrafficIndex":50,"TrafficIndexDate":"2026-12-17T14:08:00"}]"""
        )
        assertEquals(listOf(Point(t("2026-12-17T14:08:00"), 50), Point(t("2026-12-17T14:13:00"), 54)), p)
    }

    @Test
    fun levelsFollowTheThresholds() {
        assertEquals(Level.AKICI, Level.of(29))
        assertEquals(Level.ORTA, Level.of(30))
        assertEquals(Level.YOGUN, Level.of(50))
        assertEquals(Level.COK_YOGUN, Level.of(70))
    }

    @Test
    fun trendComparesWithFifteenMinutesAgo() {
        val now = t("2026-12-17T14:00:00")
        val series = listOf(Point(now - 15 * MINUTE, 40))
        assertEquals(5, trend(series, now, 45))
        assertNull(trend(emptyList(), now, 45))
    }

    @Test
    fun profileTakesTheMedianOfTheSameWeekdaySlot() {
        // Three Thursdays at 14:00 with 40, 90 (a one-off jam) and 50: median is 50.
        val h = listOf(
            Point(t("2026-11-26T14:00:00"), 40),
            Point(t("2026-12-03T14:00:00"), 90),
            Point(t("2026-12-10T14:00:00"), 50),
        )
        assertEquals(50, Profile(h).normal(t("2026-12-17T14:00:00")))
        // Another weekday has no data.
        assertNull(Profile(h).normal(t("2026-12-18T14:00:00")))
    }

    @Test
    fun profileInterpolatesBetweenSlots() {
        val h = listOf(Point(t("2026-12-10T14:00:00"), 40), Point(t("2026-12-10T14:15:00"), 60))
        assertEquals(50, Profile(h).normal(t("2026-12-17T14:07:30")))
    }

    @Test
    fun profileSlotKeyCrossesMidnightToTheNextWeekday() {
        // Wednesday 23:45 and Thursday 00:00 are different weekdays.
        val h = listOf(Point(t("2026-12-09T23:45:00"), 20), Point(t("2026-12-10T00:00:00"), 80))
        val p = Profile(h)
        assertEquals(20, p.normal(t("2026-12-16T23:45:00")))
        assertEquals(80, p.normal(t("2026-12-17T00:00:00")))
    }

    private fun flatProfile(v: Int): Profile {
        val start = t("2026-12-07T00:00:00")
        return Profile((0 until 7 * 96).map { Point(start + it * 15 * MINUTE, v) })
    }

    @Test
    fun forecastDeviationFadesTowardsNormal() {
        val now = t("2026-12-17T14:00:00")
        // City is 20 above a flat normal of 40; Anadolu equals the city index.
        val f = forecastAnadolu(Reading(60, 60, 60, now), flatProfile(40))
        assertEquals(8, f.size) // every 15 minutes for 2 hours
        assertEquals(now + 15 * MINUTE, f.first().t)
        assertEquals(now + 120 * MINUTE, f.last().t)
        // 40 + 20·e^(−15/90) = 56.9 and 40 + 20·e^(−120/90) = 45.3
        assertEquals(57, f.first().v)
        assertEquals(45, f.last().v)
    }

    @Test
    fun forecastStartsAtTheNextQuarterHour() {
        val now = t("2026-12-17T14:07:00")
        val f = forecastAnadolu(Reading(40, 40, 40, now), flatProfile(40))
        assertEquals(t("2026-12-17T14:15:00"), f.first().t)
    }

    @Test
    fun forecastKeepsTheAnadoluShareWithinLimits() {
        val now = t("2026-12-17T14:00:00")
        // Share 80/40 = 2.0 is clamped to 1.5.
        val f = forecastAnadolu(Reading(40, 80, 0, now), flatProfile(40))
        assertEquals(60, f.first().v)
    }

    @Test
    fun forecastSurvivesAZeroCityIndex() {
        val now = t("2026-12-17T14:00:00")
        val f = forecastAnadolu(Reading(0, 0, 0, now), flatProfile(0))
        assertTrue(f.all { it.v == 0 })
    }

    @Test
    fun forecastIsEmptyWithoutAProfile() {
        val now = t("2026-12-17T14:00:00")
        assertTrue(forecastAnadolu(Reading(40, 40, 40, now), Profile(emptyList())).isEmpty())
    }

    @Test
    fun pastUsesOwnSamplesAndFillsGapsFromTheCityIndex() {
        val to = t("2026-12-17T14:00:00")
        val from = to - 2 * HOUR
        // Own samples only for the last 30 minutes.
        val samples = (0..30).map { Point(to - (30 - it) * MINUTE, 70) }
        // City index every 5 minutes over the whole window.
        val total = (0..24).map { Point(from + it * 5 * MINUTE, 50) }
        val past = anadoluPast(samples, total, 1.2, from, to)
        val estimated = past.filter { it.estimated }
        val measured = past.filter { !it.estimated }
        assertTrue(estimated.isNotEmpty())
        assertTrue(estimated.all { it.v == 60 && it.t < to - 30 * MINUTE })
        assertEquals(31, measured.size)
        assertTrue(measured.all { it.v == 70 })
        assertEquals(past.sortedBy { it.t }, past)
    }

    @Test
    fun pastHasNoEstimatesWhenSamplesCoverTheWindow() {
        val to = t("2026-12-17T14:00:00")
        val from = to - 2 * HOUR
        val samples = (0..120).map { Point(from + it * MINUTE, 55) }
        val total = (0..24).map { Point(from + it * 5 * MINUTE, 50) }
        assertFalse(anadoluPast(samples, total, 1.0, from, to).any { it.estimated })
    }
}
