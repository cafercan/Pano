package com.cafercan.pano

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class PanoState(
    val current: Reading? = null,
    /** City index, last 24 h (İBB). */
    val day: List<Point> = emptyList(),
    /** Our own samples (Anadolu and city), last 8 days. */
    val samples: List<Sample> = emptyList(),
    /** City index, last 8 weeks (İBB). */
    val weeks: List<Point> = emptyList(),
    val profile: Profile? = null,
    val weather: Weather? = null,
    /** When traffic data was last fetched successfully. */
    val trafficAt: Long = 0,
    val lastQuake: QuakeEvent? = null,
    val rates: Rates? = null,
) {
    val anadolu: List<Point> by lazy { samples.map { Point(it.t, it.anadolu) } }
    /** City index over the whole stored range: 8 weeks, then the finer last 24 hours. */
    val totals: List<Point> by lazy {
        val firstDay = day.firstOrNull()?.t ?: Long.MAX_VALUE
        weeks.filter { it.t < firstDay } + day
    }
}

/** Network and files, all on one background thread; results posted to the main thread. */
class Repo(context: Context) {
    private val dir = context.applicationContext.filesDir
    private val samplesFile = File(dir, "samples.csv")
    private val weeksFile = File(dir, "long.csv")
    private val quakesFile = File(dir, "quakes.csv")
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Touched only on the io thread.
    private var state = PanoState()
    private val samples = ArrayList<Sample>()
    private var weeks: List<Point> = emptyList()
    private var weeksAt = 0L
    private var dayAt = 0L
    private var weatherAt = 0L
    private var ratesAt = 0L
    private var loaded = false

    /** Fetches what is due and posts the new state. Call once a minute. */
    fun tick(done: (PanoState) -> Unit) = io.execute {
        val now = System.currentTimeMillis()
        if (!loaded) load(now)
        try {
            val r = parseNow(get(IBB_NOW), now)
            if (samples.isEmpty() || now - samples.last().t >= 50_000) {
                samples += Sample(now, r.anadolu, r.total)
                append(samplesFile, "$now,${r.anadolu},${r.total}\n")
            }
            state = state.copy(current = r, trafficAt = now)
        } catch (e: Exception) {
            Log.w(TAG, "now fetch failed: $e")
        }
        if (now - dayAt >= 5 * MINUTE) try {
            state = state.copy(day = parseHistory(get(IBB_DAY))); dayAt = now
        } catch (e: Exception) {
            Log.w(TAG, "day fetch failed: $e")
        }
        if (now - weeksAt >= 6 * HOUR) try {
            weeks = parseHistory(get(IBB_WEEKS)); weeksAt = now
            write(weeksFile, "$weeksAt\n" + weeks.joinToString("") { "${it.t},${it.v}\n" })
            state = state.copy(profile = Profile(weeks), weeks = weeks)
        } catch (e: Exception) {
            Log.w(TAG, "weeks fetch failed: $e")
        }
        if (now - weatherAt >= 15 * MINUTE) try {
            state = state.copy(weather = parseWeather(get(WEATHER_URL), now)); weatherAt = now
        } catch (e: Exception) {
            Log.w(TAG, "weather fetch failed: $e")
        }
        // TCMB publishes once a working day; hourly is plenty.
        if (now - ratesAt >= HOUR) try {
            state = state.copy(rates = parseTcmb(get(TCMB_URL), now)); ratesAt = now
        } catch (e: Exception) {
            Log.w(TAG, "rates fetch failed: $e")
        }
        // Keep 8 days of samples; rewrite the file at most once an hour.
        if (samples.isNotEmpty() && now - samples.first().t > KEEP + HOUR) {
            samples.removeAll { now - it.t > KEEP }
            write(samplesFile, samples.joinToString("") { "${it.t},${it.anadolu},${it.total}\n" })
        }
        state = state.copy(samples = samples.toList())
        val s = state
        main.post { done(s) }
    }

    fun recordQuake(e: QuakeEvent, done: (PanoState) -> Unit) = io.execute {
        append(quakesFile, "${e.at},${"%.1f".format(java.util.Locale.ROOT, e.peakGal)}\n")
        state = state.copy(lastQuake = e)
        val s = state
        main.post { done(s) }
    }

    private fun load(now: Long) {
        loaded = true
        read(samplesFile)?.lines()?.forEach { line ->
            val p = line.split(',')
            // "t,anadolu,total"; early rows have no total.
            val t = p[0].toLongOrNull()
            val a = p.getOrNull(1)?.toIntOrNull()
            if (t != null && a != null && now - t <= KEEP) samples += Sample(t, a, p.getOrNull(2)?.toIntOrNull() ?: 0)
        }
        read(weeksFile)?.lines()?.let { lines ->
            weeksAt = lines.firstOrNull()?.toLongOrNull() ?: 0L
            weeks = lines.drop(1).mapNotNull { l ->
                val p = l.split(',')
                if (p.size == 2) p[0].toLongOrNull()?.let { t -> p[1].toIntOrNull()?.let { Point(t, it) } } else null
            }
            if (weeks.isNotEmpty()) state = state.copy(profile = Profile(weeks), weeks = weeks)
        }
        read(quakesFile)?.lines()?.lastOrNull { it.isNotBlank() }?.split(',')?.let { p ->
            if (p.size == 2) p[0].toLongOrNull()?.let { t ->
                state = state.copy(lastQuake = QuakeEvent(t, p[1].toDoubleOrNull() ?: 0.0))
            }
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 30_000
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode != 200) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun read(f: File): String? = try { if (f.exists()) f.readText() else null } catch (_: Exception) { null }
    private fun write(f: File, s: String) = try { f.writeText(s) } catch (e: Exception) { Log.w(TAG, "write $f: $e") }
    private fun append(f: File, s: String) = try { f.appendText(s) } catch (e: Exception) { Log.w(TAG, "append $f: $e") }

    companion object {
        const val TAG = "Pano"
        const val KEEP = 8 * DAY
    }
}
