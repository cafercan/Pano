package com.cafercan.pano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class WeatherTest {
    private fun t(s: String): Long = LocalDateTime.parse(s).atZone(IST).toInstant().toEpochMilli()

    private fun json(probs: List<Int>) = """
        {"current":{"time":"2026-12-17T14:15","temperature_2m":7.1,"weather_code":3},
         "hourly":{"time":[${(0 until probs.size).joinToString(",") { "\"2026-12-17T%02d:00\"".format(it) }}],
                   "precipitation_probability":[${probs.joinToString(",")}]},
         "daily":{"time":["2026-12-17","2026-12-18"],
                  "temperature_2m_max":[11.4,12.0],"temperature_2m_min":[5.6,6.1]}}
    """

    @Test
    fun readsCurrentAndTodaysRange() {
        val w = parseWeather(json(List(24) { 0 }), t("2026-12-17T14:20:00"))
        assertEquals(7.1, w.temp, 0.001)
        assertEquals(3, w.code)
        assertEquals(11.4, w.max, 0.001)
        assertEquals(5.6, w.min, 0.001)
        assertNull(w.rainFrom)
    }

    @Test
    fun findsTheFirstLikelyRainHourAhead() {
        // 10:00 is in the past; 17:00 is the first future hour at or above 40 %.
        val probs = List(24) { h -> when (h) { 10 -> 90; 16 -> 30; 17 -> 45; 18 -> 80; else -> 0 } }
        val w = parseWeather(json(probs), t("2026-12-17T14:20:00"))
        assertEquals(t("2026-12-17T17:00:00"), w.rainFrom)
        assertEquals(45, w.rainProb)
    }

    @Test
    fun currentHourCountsAsRainNow() {
        val probs = List(24) { h -> if (h == 14) 60 else 0 }
        val w = parseWeather(json(probs), t("2026-12-17T14:20:00"))
        assertEquals(t("2026-12-17T14:00:00"), w.rainFrom)
    }

    @Test
    fun wmoCodesHaveTurkishText() {
        assertEquals("Açık", wmoText(0))
        assertEquals("Kapalı", wmoText(3))
        assertEquals("Yağmurlu", wmoText(63))
        assertEquals("Karlı", wmoText(73))
        assertEquals("Gök gürültülü", wmoText(95))
    }
}
