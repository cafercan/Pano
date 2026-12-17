package com.cafercan.pano

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

/*
 * İBB traffic density index (0–100). Same open service the IstanbulTrafik app uses:
 * no API key, but the request needs "Accept: application/json" or the answer is XML.
 */

val IST: ZoneId = ZoneId.of("Europe/Istanbul")

const val MINUTE = 60_000L
const val HOUR = 60 * MINUTE
const val DAY = 24 * HOUR

const val IBB_BASE = "https://api.ibb.gov.tr/tkmservices/api/TrafficData/v1"
/** {"TI":53,"TI_An":54,"TI_Av":51}: city, Anadolu, Avrupa. */
const val IBB_NOW = "$IBB_BASE/TrafficIndex_Sc1_Cont"
/** Last 24 h of the city index, 5-minute steps. İBB publishes no per-side history. */
const val IBB_DAY = "$IBB_BASE/TrafficIndexHistory/1/5M"
/** Last 8 weeks of the city index, 15-minute steps: the basis of the typical-day profile. */
const val IBB_WEEKS = "$IBB_BASE/TrafficIndexHistory/56/15M"

data class Reading(val total: Int, val anadolu: Int, val avrupa: Int, val at: Long)

data class Point(val t: Long, val v: Int)

enum class Level(val label: String, val color: Int, val floor: Int) {
    AKICI("Akıcı", 0xFF43A047.toInt(), 0),
    ORTA("Orta", 0xFFFDD835.toInt(), 30),
    YOGUN("Yoğun", 0xFFFB8C00.toInt(), 50),
    COK_YOGUN("Çok yoğun", 0xFFE53935.toInt(), 70);

    companion object {
        fun of(v: Int): Level = entries.last { v >= it.floor }
    }
}

fun parseNow(json: String, at: Long): Reading {
    val o = JSONObject(json)
    return Reading(o.getInt("TI"), o.getInt("TI_An"), o.getInt("TI_Av"), at)
}

/** Rows look like {"TrafficIndex":54,"TrafficIndexDate":"2026-12-17T14:13:00"}, Istanbul local time. */
fun parseHistory(json: String): List<Point> {
    val a = JSONArray(json)
    return (0 until a.length()).map {
        val o = a.getJSONObject(it)
        val t = LocalDateTime.parse(o.getString("TrafficIndexDate")).atZone(IST).toInstant().toEpochMilli()
        Point(t, o.getInt("TrafficIndex"))
    }.sortedBy { it.t }
}

/** Value of the point closest to [t], if one lies within [tolerance]. */
fun nearest(series: List<Point>, t: Long, tolerance: Long): Int? =
    series.filter { abs(it.t - t) <= tolerance }.minByOrNull { abs(it.t - t) }?.v

/** Change over the last 15 minutes, or null without a sample near then. */
fun trend(series: List<Point>, now: Long, value: Int): Int? =
    nearest(series, now - 15 * MINUTE, 8 * MINUTE)?.let { value - it }
