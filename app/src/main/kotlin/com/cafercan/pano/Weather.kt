package com.cafercan.pano

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** Open-Meteo, no key. Ataşehir. */
const val WEATHER_URL = "https://api.open-meteo.com/v1/forecast?latitude=40.98&longitude=29.12" +
    "&current=temperature_2m,weather_code&hourly=precipitation_probability" +
    "&daily=temperature_2m_max,temperature_2m_min&timezone=Europe%2FIstanbul&forecast_days=2"

private const val RAIN_PROB = 40
private const val RAIN_LOOKAHEAD = 12 * HOUR

data class Weather(
    val temp: Double,
    /** WMO weather code. */
    val code: Int,
    val min: Double,
    val max: Double,
    /** Start of the first hour (the current one included) within 12 h where rain is likely. */
    val rainFrom: Long?,
    val rainProb: Int,
    val at: Long,
)

fun parseWeather(json: String, now: Long): Weather {
    val o = JSONObject(json)
    val cur = o.getJSONObject("current")

    val daily = o.getJSONObject("daily")
    val days = daily.getJSONArray("time")
    val today = Instant.ofEpochMilli(now).atZone(IST).toLocalDate()
    val d = (0 until days.length()).firstOrNull { LocalDate.parse(days.getString(it)) == today } ?: 0

    val hourly = o.getJSONObject("hourly")
    val hours = hourly.getJSONArray("time")
    val probs = hourly.getJSONArray("precipitation_probability")
    var rainFrom: Long? = null
    var rainProb = 0
    for (i in 0 until hours.length()) {
        val start = LocalDateTime.parse(hours.getString(i)).atZone(IST).toInstant().toEpochMilli()
        if (start + HOUR <= now || start > now + RAIN_LOOKAHEAD || probs.isNull(i)) continue
        val p = probs.getInt(i)
        if (p >= RAIN_PROB) {
            rainFrom = start; rainProb = p; break
        }
    }

    return Weather(
        temp = cur.getDouble("temperature_2m"),
        code = cur.getInt("weather_code"),
        min = daily.getJSONArray("temperature_2m_min").getDouble(d),
        max = daily.getJSONArray("temperature_2m_max").getDouble(d),
        rainFrom = rainFrom,
        rainProb = rainProb,
        at = now,
    )
}

fun wmoText(code: Int): String = when (code) {
    0 -> "Açık"
    1 -> "Az bulutlu"
    2 -> "Parçalı bulutlu"
    3 -> "Kapalı"
    45, 48 -> "Sisli"
    in 51..57 -> "Çiseleyen yağmur"
    in 61..67 -> "Yağmurlu"
    in 71..77 -> "Karlı"
    in 80..82 -> "Sağanak yağışlı"
    85, 86 -> "Kar sağanağı"
    in 95..99 -> "Gök gürültülü"
    else -> "—"
}
