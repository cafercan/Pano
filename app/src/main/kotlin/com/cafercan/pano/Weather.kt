package com.cafercan.pano

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** Open-Meteo, no key. Ataşehir. */
const val WEATHER_URL = "https://api.open-meteo.com/v1/forecast?latitude=40.98&longitude=29.12" +
    "&current=temperature_2m,weather_code" +
    "&hourly=temperature_2m,weather_code,precipitation_probability,wind_speed_10m,is_day" +
    "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=Europe%2FIstanbul&forecast_days=2"

private const val RAIN_PROB = 40
private const val RAIN_LOOKAHEAD = 12 * HOUR
private const val HOURS_KEPT = 24

/** One hour of the forecast; [code] is -1 when the reply had no hourly details. */
data class HourWeather(val t: Long, val temp: Double, val code: Int, val rainProb: Int, val wind: Double, val day: Boolean)

data class DaySummary(val min: Double, val max: Double, val code: Int)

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
    /** From the current hour on, at most 24 hours. */
    val hours: List<HourWeather> = emptyList(),
    val tomorrow: DaySummary? = null,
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
    val temps = hourly.optJSONArray("temperature_2m")
    val codes = hourly.optJSONArray("weather_code")
    val winds = hourly.optJSONArray("wind_speed_10m")
    val isDay = hourly.optJSONArray("is_day")
    var rainFrom: Long? = null
    var rainProb = 0
    val ahead = ArrayList<HourWeather>()
    for (i in 0 until hours.length()) {
        val start = LocalDateTime.parse(hours.getString(i)).atZone(IST).toInstant().toEpochMilli()
        if (start + HOUR <= now) continue
        val p = if (probs.isNull(i)) 0 else probs.getInt(i)
        if (rainFrom == null && start <= now + RAIN_LOOKAHEAD && p >= RAIN_PROB) {
            rainFrom = start; rainProb = p
        }
        if (ahead.size < HOURS_KEPT) ahead += HourWeather(
            t = start,
            temp = temps?.optDouble(i, Double.NaN) ?: Double.NaN,
            code = codes?.optInt(i, -1) ?: -1,
            rainProb = p,
            wind = winds?.optDouble(i, Double.NaN) ?: Double.NaN,
            day = isDay?.optInt(i, 1)?.let { it == 1 } ?: true,
        )
    }
    val dayCodes = daily.optJSONArray("weather_code")
    val tomorrow = if (dayCodes != null && d + 1 < days.length()) DaySummary(
        daily.getJSONArray("temperature_2m_min").getDouble(d + 1),
        daily.getJSONArray("temperature_2m_max").getDouble(d + 1),
        dayCodes.optInt(d + 1, -1),
    ) else null

    return Weather(
        temp = cur.getDouble("temperature_2m"),
        code = cur.getInt("weather_code"),
        min = daily.getJSONArray("temperature_2m_min").getDouble(d),
        max = daily.getJSONArray("temperature_2m_max").getDouble(d),
        rainFrom = rainFrom,
        rainProb = rainProb,
        at = now,
        hours = ahead,
        tomorrow = tomorrow,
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

/** Emoji for a WMO code; the moon for clear nights. */
fun weatherIcon(code: Int, night: Boolean): String = when (code) {
    0 -> if (night) "🌙" else "☀️"
    1, 2 -> if (night) "☁️" else "⛅"
    3 -> "☁️"
    45, 48 -> "🌫️"
    in 51..67, in 80..82 -> "🌧️"
    in 71..77, 85, 86 -> "❄️"
    in 95..99 -> "⛈️"
    else -> "☁️"
}
