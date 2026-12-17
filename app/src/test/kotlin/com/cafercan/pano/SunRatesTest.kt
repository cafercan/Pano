package com.cafercan.pano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

class SunRatesTest {
    private fun t(s: String): Long = LocalDateTime.parse(s).atZone(IST).toInstant().toEpochMilli()

    private fun near(expected: String, actual: Long, minutes: Int) =
        assertTrue("expected $expected, got ${fmt(HM, actual)}", abs(actual - t(expected)) <= minutes * MINUTE)

    @Test
    fun istanbulWinterSunTimesMatchOpenMeteo() {
        // Open-Meteo for 40.98 N 29.12 E on 2026-12-17: sunrise 08:22, sunset 17:36.
        val s = sunTimes(LocalDate.of(2026, 12, 17))!!
        near("2026-12-17T08:22:00", s.rise, 2)
        near("2026-12-17T17:36:00", s.set, 2)
    }

    @Test
    fun istanbulSummerSolstice() {
        // Solar noon ≈ 13:05, day ≈ 15 h 08 min.
        val s = sunTimes(LocalDate.of(2026, 6, 21))!!
        near("2026-06-21T05:31:00", s.rise, 3)
        near("2026-06-21T20:39:00", s.set, 3)
    }

    @Test
    fun noPolarNightAtIstanbulButNullBeyondTheArcticCircle() {
        assertNull(sunTimes(LocalDate.of(2026, 12, 21), lat = 78.2, lon = 15.6))
    }

    private val day = SunTimes(rise = t("2026-12-17T08:00:00"), set = t("2026-12-17T18:00:00"))

    @Test
    fun brightnessFollowsTheEastFacingRoom() {
        // Night, morning sun in the room, afternoon without it, night again.
        assertEquals(0.10f, brightnessAt(t("2026-12-17T03:00:00"), day), 0.001f)
        assertEquals(0.40f, brightnessAt(t("2026-12-17T10:00:00"), day), 0.001f)
        assertEquals(0.25f, brightnessAt(t("2026-12-17T15:00:00"), day), 0.001f)
        assertEquals(0.10f, brightnessAt(t("2026-12-17T21:00:00"), day), 0.001f)
    }

    @Test
    fun brightnessRampsOverAnHourAroundEachChange() {
        // Sunrise 08:00: 07:30 → 0.10, 08:00 → 0.25, 08:30 → 0.40.
        assertEquals(0.10f, brightnessAt(t("2026-12-17T07:30:00"), day), 0.001f)
        assertEquals(0.25f, brightnessAt(t("2026-12-17T08:00:00"), day), 0.001f)
        assertEquals(0.40f, brightnessAt(t("2026-12-17T08:30:00"), day), 0.001f)
        // Solar noon 13:00: halfway between 0.40 and 0.25.
        assertEquals(0.325f, brightnessAt(t("2026-12-17T13:00:00"), day), 0.001f)
        // Sunset 18:00: halfway between 0.25 and 0.10.
        assertEquals(0.175f, brightnessAt(t("2026-12-17T18:00:00"), day), 0.001f)
    }

    @Test
    fun brightnessStaysWithinTenToFortyPercent() {
        var x = t("2026-12-17T00:00:00")
        while (x < t("2026-12-18T00:00:00")) {
            assertTrue(brightnessAt(x, day) in 0.10f..0.40f)
            x += 5 * MINUTE
        }
    }

    private val xml = """<?xml version="1.0" encoding="UTF-8"?>
        <Tarih_Date Tarih="16.12.2026" Date="12/16/2026"  Bulten_No="2026/237" >
        <Currency CrossOrder="0" Kod="USD" CurrencyCode="USD">
            <Unit>1</Unit><Isim>ABD DOLARI</Isim>
            <ForexBuying>51.1883</ForexBuying><ForexSelling>51.2805</ForexSelling>
        </Currency>
        <Currency CrossOrder="1" Kod="AUD" CurrencyCode="AUD">
            <Unit>1</Unit><ForexBuying>33.9</ForexBuying><ForexSelling>34.1</ForexSelling>
        </Currency>
        <Currency CrossOrder="9" Kod="EUR" CurrencyCode="EUR">
            <Unit>1</Unit><ForexBuying>59.4021</ForexBuying><ForexSelling>59.5091</ForexSelling>
        </Currency>
        </Tarih_Date>"""

    @Test
    fun tcmbRatesUseForexSelling() {
        val r = parseTcmb(xml, at = 5L)
        assertEquals("16.12.2026", r.date)
        assertEquals(51.2805, r.usd, 1e-9)
        assertEquals(59.5091, r.eur, 1e-9)
        assertEquals("USD 51,28 · EUR 59,51", r.text())
    }

    @Test(expected = IllegalArgumentException::class)
    fun tcmbWithoutDollarIsRejected() {
        parseTcmb(xml.replace("USD", "XXX"), at = 5L)
    }
}
