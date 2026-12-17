package com.cafercan.pano

import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

private const val SLOT = 15 * MINUTE

/** How long today's deviation from the typical day is expected to last (e-folding time). */
private const val DEVIATION_MINUTES = 90.0

/** A sample closer than this to a gap's edge counts as covering it. */
private const val COVER = 5 * MINUTE

/**
 * Typical city index per weekday and 15-minute slot: the median over the last weeks,
 * so a holiday or a one-off jam does not bend it.
 */
class Profile(history: List<Point>) {
    private val table = HashMap<Int, Int>()

    init {
        val buckets = HashMap<Int, MutableList<Int>>()
        for (p in history) buckets.getOrPut(key(p.t)) { ArrayList() }.add(p.v)
        for ((k, vs) in buckets) table[k] = vs.sorted()[vs.size / 2]
    }

    val isEmpty: Boolean get() = table.isEmpty()

    private fun key(t: Long): Int {
        val z = ZonedDateTime.ofInstant(Instant.ofEpochMilli(t), IST)
        return z.dayOfWeek.value * 96 + (z.hour * 60 + z.minute) / 15
    }

    /** Typical value at [t], interpolated between the surrounding slots. */
    fun normal(t: Long): Int? {
        val t0 = t - Math.floorMod(t, SLOT)
        val a = table[key(t0)] ?: return null
        val b = table[key(t0 + SLOT)] ?: return a
        val f = (t - t0).toDouble() / SLOT
        return (a + (b - a) * f).roundToInt()
    }
}

/** Anadolu's share of the city index, kept within 0.5–1.5. */
fun anadoluShare(r: Reading): Double =
    (r.anadolu.toDouble() / r.total.coerceAtLeast(1)).coerceIn(0.5, 1.5)

/**
 * City forecast at each quarter hour within the next [minutes], unrounded: the typical curve,
 * shifted by how far today is off from typical now, the shift fading out.
 */
private fun forecastRaw(now: Reading, profile: Profile, minutes: Int): List<Pair<Long, Double>> {
    val diff = profile.normal(now.at)?.let { now.total - it } ?: 0
    val first = (now.at / SLOT + 1) * SLOT
    return generateSequence(first) { it + SLOT }
        .takeWhile { it <= now.at + minutes * MINUTE }
        .mapNotNull { t ->
            val n = profile.normal(t) ?: return@mapNotNull null
            val ahead = (t - now.at).toDouble() / MINUTE
            t to (n + diff * exp(-ahead / DEVIATION_MINUTES)).coerceIn(0.0, 100.0)
        }.toList()
}

fun forecastTotal(now: Reading, profile: Profile, minutes: Int = 120): List<Point> =
    forecastRaw(now, profile, minutes).map { (t, v) -> Point(t, v.roundToInt()) }

/** The city forecast times Anadolu's current share. */
fun forecastAnadolu(now: Reading, profile: Profile, minutes: Int = 120): List<Point> {
    val share = anadoluShare(now)
    return forecastRaw(now, profile, minutes).map { (t, v) -> Point(t, (v * share).roundToInt().coerceIn(0, 100)) }
}

/** Value at [t] on the line from [now] through [forecast]; null beyond the last point. */
fun valueAt(now: Point, forecast: List<Point>, t: Long): Int? {
    val line = listOf(now) + forecast.filter { it.t > now.t }
    if (t < now.t || t > line.last().t) return null
    val i = line.indexOfFirst { it.t >= t }
    if (line[i].t == t || i == 0) return line[i].v
    val a = line[i - 1]; val b = line[i]
    return (a.v + (b.v - a.v) * (t - a.t).toDouble() / (b.t - a.t)).roundToInt()
}

data class LevelChange(val t: Long, val level: Level)

/** First forecast point whose level differs from the current one. */
fun nextLevelChange(now: Int, forecast: List<Point>): LevelChange? {
    val level = Level.of(now)
    return forecast.firstOrNull { Level.of(it.v) != level }?.let { LevelChange(it.t, Level.of(it.v)) }
}

/** One stored reading: Anadolu and city index. [total] is 0 in rows written before it was stored. */
data class Sample(val t: Long, val anadolu: Int, val total: Int)

/** Anadolu's usual share of the city index: median over our samples, within 0.5–1.5. */
fun typicalShare(samples: List<Sample>, fallback: Double): Double {
    val r = samples.filter { it.total > 0 }.map { it.anadolu.toDouble() / it.total }.sorted()
    return if (r.isEmpty()) fallback else r[r.size / 2].coerceIn(0.5, 1.5)
}

/** A bar of the "at this time" comparison; [estimated] when derived from the city index. */
data class Compare(val label: String, val v: Int?, val estimated: Boolean)

/**
 * Anadolu now against the typical day, yesterday and last week at the same time.
 * Yesterday and last week come from our own samples, or from the city index × [share].
 */
fun compareNow(now: Reading, samples: List<Sample>, totals: List<Point>, profile: Profile?, share: Double): List<Compare> {
    val own = samples.map { Point(it.t, it.anadolu) }
    fun past(label: String, back: Long): Compare {
        val t = now.at - back
        nearest(own, t, 10 * MINUTE)?.let { return Compare(label, it, false) }
        val city = nearest(totals, t, 10 * MINUTE) ?: return Compare(label, null, true)
        return Compare(label, (city * share).roundToInt().coerceIn(0, 100), true)
    }
    return listOf(
        Compare("Bugün", now.anadolu, false),
        Compare("Normal", profile?.normal(now.at)?.let { (it * share).roundToInt().coerceIn(0, 100) }, false),
        past("Dün", DAY),
        past("Geçen hafta", 7 * DAY),
    )
}

/** Typical Anadolu curve for the day starting at [day0], every quarter hour through midnight. */
fun normalDay(profile: Profile, day0: Long, share: Double): List<Point> =
    (0..96).mapNotNull { k ->
        val t = day0 + k * SLOT
        profile.normal(t)?.let { Point(t, (it * share).roundToInt().coerceIn(0, 100)) }
    }

data class ChartPoint(val t: Long, val v: Int, val estimated: Boolean)

/**
 * Anadolu values over [from, to]: our own samples where we have them; where they are
 * missing (just installed, phone was off), the city index × [share], marked as estimated.
 */
fun anadoluPast(samples: List<Point>, total: List<Point>, share: Double, from: Long, to: Long): List<ChartPoint> {
    val own = samples.filter { it.t in from..to }
    val filled = total.filter { it.t in from..to }
        .filter { p -> own.none { abs(it.t - p.t) <= COVER } }
        .map { ChartPoint(it.t, (it.v * share).roundToInt().coerceIn(0, 100), true) }
    return (own.map { ChartPoint(it.t, it.v, false) } + filled).sortedBy { it.t }
}
