package com.cafercan.pano

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.roundToInt

private const val RAIN = 0xFF4FA3E0.toInt()
private const val FAINT = 0xFF5C6370.toInt()
private const val COLUMNS = 24

/** Hourly weather for the next 24 hours, opened by swiping up on the traffic details. */
class WeatherView(context: Context) : View(context) {
    var state = PanoState()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val regular = Typeface.DEFAULT

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface = regular,
                     align: Paint.Align = Paint.Align.LEFT): Float {
        p.style = Paint.Style.FILL; p.textSize = size; p.color = color; p.typeface = tf; p.textAlign = align
        c.drawText(s, x, y, p)
        return p.measureText(s)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = System.currentTimeMillis()
        c.drawColor(BG)
        val pad = h * 0.05f
        val titleY = pad + h * 0.04f
        val tw = text(c, "SAATLİK HAVA DURUMU", pad, titleY, h * 0.05f, DIM, medium)
        text(c, "Ataşehir", pad + tw + h * 0.03f, titleY, h * 0.04f, FAINT)
        text(c, fmt(HM, now), w - pad, titleY, h * 0.05f, DIM, medium, Paint.Align.RIGHT)
        text(c, "Trafik ayrıntıları için aşağı kaydırın", w / 2, h - h * 0.02f, h * 0.03f, FAINT, regular, Paint.Align.CENTER)

        val wx = state.weather
        val hours = wx?.hours?.filter { it.code >= 0 && !it.temp.isNaN() }?.take(COLUMNS).orEmpty()
        if (wx == null || hours.size < 2) {
            text(c, "Hava durumu bekleniyor…", pad, h * 0.3f, h * 0.06f, DIM); return
        }
        wx.tomorrow?.let { t ->
            val tx = w - pad - h * 0.17f
            val s = "Yarın ${weatherIcon(t.code, false)} ${t.min.roundToInt()}° / ${t.max.roundToInt()}° · ${wmoText(t.code)}"
            text(c, s, tx, titleY, h * 0.04f, TEXT, regular, Paint.Align.RIGHT)
        }

        val colW = (w - 2 * pad) / COLUMNS
        fun cx(i: Int) = pad + colW * (i + 0.5f)

        // Hour (two digits: 24 narrow columns), icon; a divider and "yarın" at midnight.
        hours.forEachIndexed { i, hr ->
            val hour = java.time.Instant.ofEpochMilli(hr.t).atZone(IST).hour
            if (i == 0) text(c, "şimdi", cx(i), h * 0.22f, h * 0.032f, TEXT, medium, Paint.Align.CENTER)
            else text(c, "%02d".format(hour), cx(i), h * 0.22f, h * 0.036f, DIM, regular, Paint.Align.CENTER)
            if (hour == 0 && i > 0) {
                val x = cx(i) - colW / 2
                line.color = 0x33FFFFFF; line.strokeWidth = 1f
                c.drawLine(x, h * 0.16f, x, h * 0.92f, line)
                text(c, "yarın", x + h * 0.01f, h * 0.15f, h * 0.03f, FAINT)
            }
            text(c, weatherIcon(hr.code, !hr.day), cx(i), h * 0.31f, h * 0.05f, TEXT, regular, Paint.Align.CENTER)
        }

        // Temperature curve with labels.
        val top = h * 0.43f
        val bottom = h * 0.60f
        val lo = hours.minOf { it.temp }
        val hi = hours.maxOf { it.temp }
        val span = (hi - lo).coerceAtLeast(4.0)
        val mid = (hi + lo) / 2
        fun ty(t: Double) = (bottom - ((t - (mid - span / 2)) / span) * (bottom - top)).toFloat()
        val path = Path()
        hours.forEachIndexed { i, hr -> if (i == 0) path.moveTo(cx(i), ty(hr.temp)) else path.lineTo(cx(i), ty(hr.temp)) }
        line.color = 0xFFFFB74D.toInt(); line.strokeWidth = h * 0.007f
        c.drawPath(path, line)
        hours.forEachIndexed { i, hr ->
            p.style = Paint.Style.FILL; p.color = 0xFFFFB74D.toInt()
            c.drawCircle(cx(i), ty(hr.temp), h * 0.01f, p)
            text(c, "${hr.temp.roundToInt()}°", cx(i), ty(hr.temp) - h * 0.028f, h * 0.036f, TEXT, regular, Paint.Align.CENTER)
        }

        // Rain probability bars.
        val barTop = h * 0.68f
        val barBottom = h * 0.84f
        text(c, "Yağış olasılığı", pad, barTop - h * 0.025f, h * 0.03f, FAINT)
        text(c, "Rüzgâr (km/sa)", pad, h * 0.875f, h * 0.026f, FAINT)
        line.color = 0x22FFFFFF; line.strokeWidth = 1f
        c.drawLine(pad, barBottom, w - pad, barBottom, line)
        hours.forEachIndexed { i, hr ->
            val bh = (barBottom - barTop) * hr.rainProb / 100f
            if (hr.rainProb > 0) {
                p.style = Paint.Style.FILL; p.color = RAIN; p.alpha = if (hr.rainProb >= 40) 255 else 140
                c.drawRoundRect(RectF(cx(i) - colW * 0.22f, barBottom - bh, cx(i) + colW * 0.22f, barBottom), h * 0.006f, h * 0.006f, p)
                p.alpha = 255
            }
            val label = if (hr.rainProb > 0) "%${hr.rainProb}" else "—"
            text(c, label, cx(i), barBottom - bh - h * 0.012f, h * 0.027f, if (hr.rainProb >= 40) RAIN else FAINT, regular, Paint.Align.CENTER)
            // Wind, km/h (unit in the caption).
            if (!hr.wind.isNaN()) {
                text(c, "${hr.wind.roundToInt()}", cx(i), h * 0.915f, h * 0.03f, DIM, regular, Paint.Align.CENTER)
            }
        }
    }
}
