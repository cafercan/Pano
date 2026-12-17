package com.cafercan.pano

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal val TR = Locale("tr", "TR")
internal val HM = DateTimeFormatter.ofPattern("HH:mm", TR)
internal val HMS = DateTimeFormatter.ofPattern("HH:mm:ss", TR)
internal val DATE = DateTimeFormatter.ofPattern("d MMMM EEEE", TR)
internal val DAY_HM = DateTimeFormatter.ofPattern("d.MM HH:mm", TR)

internal fun fmt(f: DateTimeFormatter, t: Long) = f.format(Instant.ofEpochMilli(t).atZone(IST))

internal const val BG = 0xFF0E1116.toInt()
internal const val DIM = 0xFF8A93A0.toInt()
internal const val TEXT = 0xFFECEFF4.toInt()
internal const val WARN = 0xFFFB8C00.toInt()
internal const val OK = 0xFF43A047.toInt()

/** The whole dashboard, drawn on one canvas (landscape). */
class PanoView(context: Context) : View(context) {
    var state = PanoState()
    var quakeState = QuakeState.MOVING
    var quakeEnabled = true
    var soundOn = true
    /** Non-null while the shaking alarm is on. */
    var alarm: QuakeEvent? = null
    /** Battery level 0–100, or -1 before the first reading. */
    var battery = -1
    var charging = false

    /** Tap target of the settings gear, in view coordinates. */
    val gearRect = RectF()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val regular = Typeface.DEFAULT

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = System.currentTimeMillis()
        alarm?.let { drawAlarm(c, w, h, it, now); return }
        c.drawColor(BG)
        val pad = h * 0.05f
        val split = w * 0.42f
        drawLeft(c, pad, split - pad, h, now)
        drawRight(c, split + pad * 0.5f, w - pad, h, pad, now)
        drawStatus(c, pad, w - pad, h - pad * 0.55f, h, now)
        drawBattery(c, w - pad, pad + h * 0.04f, h)
    }

    /** Small battery outline, filled to the level, with the percentage to its left; top right corner. */
    private fun drawBattery(c: Canvas, right: Float, base: Float, h: Float) {
        if (battery < 0) return
        val color = when {
            battery <= 15 -> 0xFFE53935.toInt()
            battery <= 30 -> WARN
            else -> DIM
        }
        val bw = h * 0.055f; val bh = h * 0.028f; val tip = h * 0.006f
        val top = base - bh
        val body = RectF(right - bw - tip, top, right - tip, base)
        line.pathEffect = null; line.strokeWidth = h * 0.003f; line.color = color
        c.drawRoundRect(body, bh * 0.2f, bh * 0.2f, line)
        p.style = Paint.Style.FILL; p.color = color
        c.drawRect(right - tip, top + bh * 0.3f, right, base - bh * 0.3f, p)
        val inset = h * 0.005f
        c.drawRect(body.left + inset, body.top + inset,
            body.left + inset + (body.width() - 2 * inset) * battery / 100f, body.bottom - inset, p)
        val label = (if (charging) "⚡ " else "") + "%$battery"
        text(c, label, body.left - h * 0.012f, base, h * 0.036f, color, regular, Paint.Align.RIGHT)
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface = regular,
                     align: Paint.Align = Paint.Align.LEFT): Float {
        p.textSize = size; p.color = color; p.typeface = tf; p.textAlign = align
        c.drawText(s, x, y, p)
        return p.measureText(s)
    }

    private fun drawLeft(c: Canvas, x: Float, right: Float, h: Float, now: Long) {
        // As big as the left column allows.
        p.typeface = light; p.textSize = h * 0.36f
        val clockSize = minOf(h * 0.36f, p.textSize * (right - x) / p.measureText("00:00"))
        text(c, fmt(HM, now), x - h * 0.01f, h * 0.36f, clockSize, TEXT, light)
        text(c, fmt(DATE, now), x, h * 0.47f, h * 0.065f, DIM)
        sunTimes(Instant.ofEpochMilli(now).atZone(IST).toLocalDate())?.let { s ->
            text(c, "Gün doğumu ${fmt(HM, s.rise)} · Gün batımı ${fmt(HM, s.set)}", x, h * 0.545f, h * 0.042f, DIM)
        }

        val wx = state.weather ?: run {
            text(c, "Hava durumu bekleniyor…", x, h * 0.66f, h * 0.05f, DIM); return
        }
        val hour = Instant.ofEpochMilli(now).atZone(IST).hour
        val night = hour < 7 || hour >= 18
        val tw = text(c, weatherIcon(wx.code, night), x, h * 0.70f, h * 0.13f, TEXT)
        text(c, "${wx.temp.roundToInt()}°", x + tw + h * 0.03f, h * 0.70f, h * 0.15f, TEXT, light)
        text(c, wmoText(wx.code), x, h * 0.78f, h * 0.06f, TEXT)
        val rain = wx.rainFrom?.let { if (it <= now) "Şimdi yağış olası (%${wx.rainProb})" else "${fmt(HM, it)}'dan sonra yağış (%${wx.rainProb})" }
        text(c, "En düşük ${wx.min.roundToInt()}° · En yüksek ${wx.max.roundToInt()}°" + (rain?.let { " · $it" } ?: ""),
            x, h * 0.85f, h * 0.045f, DIM)
    }

    private fun drawRight(c: Canvas, x: Float, right: Float, h: Float, pad: Float, now: Long) {
        text(c, "ANADOLU YAKASI", x, pad + h * 0.04f, h * 0.05f, DIM, medium)
        val cur = state.current
        if (cur == null) {
            text(c, "Trafik verisi bekleniyor…", x, h * 0.25f, h * 0.06f, DIM); return
        }
        val level = Level.of(cur.anadolu)
        val big = text(c, "%${cur.anadolu}", x - h * 0.01f, h * 0.28f, h * 0.20f, level.color, medium)
        val tx = x + big + h * 0.04f
        text(c, level.label, tx, h * 0.17f, h * 0.075f, level.color, medium)
        val tr = trend(state.anadolu, now, cur.anadolu)
        val trendText = when {
            tr == null -> ""
            tr >= 3 -> "↑ artıyor (+$tr)"
            tr <= -3 -> "↓ azalıyor ($tr)"
            else -> "→ sabit"
        }
        val profile = state.profile
        val forecast = if (profile != null && !profile.isEmpty) forecastAnadolu(cur, profile) else emptyList()
        // Same interpolation as the details table, so both screens show the same numbers.
        val longer = if (profile != null && !profile.isEmpty) forecastAnadolu(cur, profile, 135) else emptyList()
        val ahead = listOf(1, 2).mapNotNull { hrs ->
            valueAt(Point(now, cur.anadolu), longer, now + hrs * HOUR)?.let { "$hrs sa sonra %$it" }
        }.joinToString(" · ")
        text(c, trendText, tx, h * 0.23f, h * 0.05f, TEXT)
        text(c, ahead, tx, h * 0.285f, h * 0.045f, DIM)

        drawChart(c, RectF(x + h * 0.06f, h * 0.36f, right, h * 0.80f), cur, forecast, now, h)
    }

    private fun drawChart(c: Canvas, r: RectF, cur: Reading, forecast: List<Point>, now: Long, h: Float) {
        val t0 = now - 2 * HOUR
        val t1 = now + 2 * HOUR
        fun xOf(t: Long) = r.left + (t - t0).toFloat() / (t1 - t0) * r.width()
        fun yOf(v: Int) = r.bottom - v.coerceIn(0, 100) / 100f * r.height()

        // Level bands.
        val bands = listOf(0 to 30, 30 to 50, 50 to 70, 70 to 100)
        bands.forEachIndexed { i, (a, b) ->
            p.color = Level.entries[i].color; p.alpha = 34; p.style = Paint.Style.FILL
            c.drawRect(r.left, yOf(b), r.right, yOf(a), p)
        }
        p.alpha = 255
        for (v in listOf(30, 50, 70)) {
            text(c, "$v", r.left - h * 0.012f, yOf(v) + h * 0.012f, h * 0.032f, DIM, regular, Paint.Align.RIGHT)
        }
        // Hour lines.
        line.strokeWidth = 1f; line.color = 0x33FFFFFF; line.pathEffect = null
        var t = Instant.ofEpochMilli(t0).atZone(IST).truncatedTo(java.time.temporal.ChronoUnit.HOURS)
            .plusHours(1).toInstant().toEpochMilli()
        while (t < t1) {
            val x = xOf(t)
            c.drawLine(x, r.top, x, r.bottom, line)
            text(c, fmt(HM, t), x, r.bottom + h * 0.05f, h * 0.035f, DIM, regular, Paint.Align.CENTER)
            t += HOUR
        }

        // Measured (solid) and estimated (dim) past.
        val past = anadoluPast(state.anadolu, state.day, anadoluShare(cur), t0, now)
        line.strokeWidth = h * 0.008f
        for (i in 1 until past.size) {
            val a = past[i - 1]; val b = past[i]
            if (b.t - a.t > 20 * MINUTE) continue
            line.color = TEXT; line.alpha = if (a.estimated || b.estimated) 80 else 255
            c.drawLine(xOf(a.t), yOf(a.v), xOf(b.t), yOf(b.v), line)
        }
        // Forecast (dashed), starting from now.
        if (forecast.isNotEmpty()) {
            val path = Path().apply {
                moveTo(xOf(now), yOf(cur.anadolu))
                forecast.forEach { lineTo(xOf(it.t), yOf(it.v)) }
            }
            line.color = TEXT; line.alpha = 200
            line.pathEffect = DashPathEffect(floatArrayOf(h * 0.025f, h * 0.018f), 0f)
            c.drawPath(path, line)
            line.pathEffect = null
        } else {
            text(c, "Tahmin için geçmiş indiriliyor…", xOf(now + HOUR), r.centerY(), h * 0.035f, DIM, regular, Paint.Align.CENTER)
        }
        // Now.
        line.color = TEXT; line.alpha = 140; line.strokeWidth = 2f
        c.drawLine(xOf(now), r.top, xOf(now), r.bottom, line)
        line.alpha = 255
        p.color = Level.of(cur.anadolu).color; p.style = Paint.Style.FILL
        c.drawCircle(xOf(now), yOf(cur.anadolu), h * 0.016f, p)
        text(c, "şimdi", xOf(now), r.top - h * 0.012f, h * 0.032f, DIM, regular, Paint.Align.CENTER)
    }

    private fun drawStatus(c: Canvas, x: Float, right: Float, y: Float, h: Float, now: Long) {
        val size = h * 0.038f
        state.rates?.let { r ->
            val rw = text(c, r.text(), x, y - h * 0.055f, h * 0.036f, DIM)
            text(c, "  TCMB ${r.date.substringBeforeLast('.')}", x + rw, y - h * 0.055f, h * 0.03f, 0xFF5C6370.toInt())
        }
        val age = now - state.trafficAt
        val sw = when {
            state.trafficAt == 0L -> text(c, "Bağlanıyor…", x, y, size, DIM)
            age > 3 * MINUTE -> text(c, "Trafik verisi ${age / MINUTE} dk önce alındı", x, y, size, WARN)
            else -> text(c, "Güncellendi ${fmt(HM, state.trafficAt)}", x, y, size, DIM)
        }
        // Data sources must be credited (Open-Meteo: CC BY 4.0).
        text(c, " · Veri: İBB, Open-Meteo", x + sw, y, size * 0.8f, 0xFF5C6370.toInt())
        // Gear (settings) at the far right, generous tap target.
        val gw = text(c, "⚙", right, y + size * 0.1f, size * 1.6f, DIM, regular, Paint.Align.RIGHT)
        gearRect.set(right - gw - h * 0.06f, y - h * 0.12f, right + h * 0.05f, height.toFloat())

        val (q, qc) = when {
            !quakeEnabled -> "Sarsıntı algılama kapalı" to DIM
            quakeState == QuakeState.ARMED -> "● Sarsıntı dinleniyor" to OK
            else -> "○ Telefon hareketsiz kalınca dinlenecek" to DIM
        }
        val extra = buildString {
            if (quakeEnabled && !soundOn) append(" · ses kapalı")
            state.lastQuake?.let { append(" · son: ${fmt(DAY_HM, it.at)} (${it.peakGal.roundToInt()} gal)") }
        }
        text(c, q + extra, right - gw - h * 0.04f, y, size, qc, regular, Paint.Align.RIGHT)
    }

    private fun drawAlarm(c: Canvas, w: Float, h: Float, e: QuakeEvent, now: Long) {
        val on = (now / 500) % 2 == 0L
        c.drawColor(if (on) 0xFFC62828.toInt() else 0xFF7F0000.toInt())
        text(c, "SARSINTI ALGILANDI", w / 2, h * 0.38f, h * 0.14f, Color.WHITE, medium, Paint.Align.CENTER)
        text(c, "${fmt(HMS, e.at)} · tepe ivme ${e.peakGal.roundToInt()} gal", w / 2, h * 0.55f, h * 0.07f, Color.WHITE, regular, Paint.Align.CENTER)
        text(c, "Susturmak için ekrana dokunun", w / 2, h * 0.75f, h * 0.05f, 0xDDFFFFFF.toInt(), regular, Paint.Align.CENTER)
        postInvalidateDelayed(500)
    }
}
