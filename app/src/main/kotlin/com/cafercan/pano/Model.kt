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
 * Anadolu forecast at each quarter hour within the next [minutes]: the typical city curve,
 * shifted by how far today is off from typical now (fading out), times Anadolu's current share.
 */
fun forecastAnadolu(now: Reading, profile: Profile, minutes: Int = 120): List<Point> {
    val diff = profile.normal(now.at)?.let { now.total - it } ?: 0
    val share = anadoluShare(now)
    val first = (now.at / SLOT + 1) * SLOT
    return generateSequence(first) { it + SLOT }
        .takeWhile { it <= now.at + minutes * MINUTE }
        .mapNotNull { t ->
            val n = profile.normal(t) ?: return@mapNotNull null
            val ahead = (t - now.at).toDouble() / MINUTE
            val total = (n + diff * exp(-ahead / DEVIATION_MINUTES)).coerceIn(0.0, 100.0)
            Point(t, (total * share).roundToInt().coerceIn(0, 100))
        }.toList()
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
