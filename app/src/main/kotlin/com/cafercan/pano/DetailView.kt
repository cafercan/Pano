package com.cafercan.pano

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/**
 * Traffic details, opened by swiping up on the dashboard: forecast table, the level change
 * to expect, "at this time" comparison and the whole day's chart.
 */
class DetailView(context: Context) : View(context) {
    var state = PanoState()

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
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
        text(c, fmt(HM, now), w - pad, pad + h * 0.04f, h * 0.05f, DIM, medium, Paint.Align.RIGHT)
        text(c, "Ana ekran için aşağı kaydırın", w / 2, h - h * 0.02f, h * 0.03f, 0xFF5C6370.toInt(), regular, Paint.Align.CENTER)

        val cur = state.current ?: run {
            text(c, "Trafik verisi bekleniyor…", pad, h * 0.2f, h * 0.06f, DIM); return
        }
        val profile = state.profile?.takeIf { !it.isEmpty }
        val share = typicalShare(state.samples, anadoluShare(cur))
        drawForecast(c, pad, w * 0.55f, h, pad, cur, profile, now)
        drawCompare(c, w * 0.59f, w - pad, h, pad, cur, profile, share, now)
        drawDay(c, RectF(pad + h * 0.06f, h * 0.60f, w - pad, h * 0.87f), h, cur, profile, share, now)
    }

    private fun drawForecast(c: Canvas, x: Float, right: Float, h: Float, pad: Float,
                             cur: Reading, profile: Profile?, now: Long) {
        text(c, "TAHMİN", x, pad + h * 0.04f, h * 0.05f, DIM, medium)
        // One slot past 2 hours, so "2 sa" can be interpolated at any minute.
        val fa = profile?.let { forecastAnadolu(cur, it, 135) } ?: emptyList()
        val ft = profile?.let { forecastTotal(cur, it, 135) } ?: emptyList()
        val cols = listOf("Şimdi" to 0L, "30 dk" to 30 * MINUTE, "1 sa" to HOUR, "2 sa" to 2 * HOUR)
        val labelW = (right - x) * 0.30f
        val cellW = (right - x - labelW) / cols.size
        val headY = pad + h * 0.12f
        cols.forEachIndexed { i, (name, _) ->
            text(c, name, x + labelW + cellW * (i + 0.5f), headY, h * 0.038f, DIM, regular, Paint.Align.CENTER)
        }
        val rows = listOf(
            Triple("Anadolu", Point(now, cur.anadolu), fa),
            Triple("İst. geneli", Point(now, cur.total), ft),
        )
        val rowH = h * 0.095f
        rows.forEachIndexed { r, (name, nowPoint, f) ->
            val top = headY + h * 0.025f + r * (rowH + h * 0.015f)
            text(c, name, x, top + rowH * 0.65f, h * 0.045f, TEXT, if (r == 0) medium else regular)
            cols.forEachIndexed { i, (_, ahead) ->
                val v = valueAt(nowPoint, f, now + ahead)
                val cell = RectF(x + labelW + cellW * i + h * 0.006f, top, x + labelW + cellW * (i + 1) - h * 0.006f, top + rowH)
                if (v == null) {
                    p.style = Paint.Style.FILL; p.color = 0xFF1E2530.toInt()
                    c.drawRoundRect(cell, h * 0.012f, h * 0.012f, p)
                    text(c, "—", cell.centerX(), cell.centerY() + h * 0.015f, h * 0.045f, DIM, regular, Paint.Align.CENTER)
                } else {
                    val level = Level.of(v)
                    p.style = Paint.Style.FILL; p.color = level.color
                    c.drawRoundRect(cell, h * 0.012f, h * 0.012f, p)
                    val ink = if (level == Level.ORTA || level == Level.YOGUN) 0xFF15181D.toInt() else 0xFFFFFFFF.toInt()
                    text(c, "%$v", cell.centerX(), cell.centerY() + h * 0.018f, h * 0.05f, ink, medium, Paint.Align.CENTER)
                }
            }
        }
        val adviceY = headY + h * 0.025f + 2 * (rowH + h * 0.015f) + h * 0.05f
        when {
            fa.isEmpty() -> text(c, "Tahmin için geçmiş indiriliyor…", x, adviceY, h * 0.04f, DIM)
            else -> {
                val change = nextLevelChange(cur.anadolu, fa.filter { it.t <= now + 2 * HOUR })
                if (change == null) text(c, "▶ 2 saat içinde seviye değişmesi beklenmiyor", x, adviceY, h * 0.042f, DIM)
                else {
                    val w = text(c, "▶ ${fmt(HM, change.t)} sonrası ", x, adviceY, h * 0.042f, TEXT)
                    text(c, change.level.label, x + w, adviceY, h * 0.042f, change.level.color, medium)
                }
            }
        }
    }

    private fun drawCompare(c: Canvas, x: Float, right: Float, h: Float, pad: Float,
                            cur: Reading, profile: Profile?, share: Double, now: Long) {
        text(c, "BU SAATTE (${fmt(HM, now)})", x, pad + h * 0.04f, h * 0.05f, DIM, medium)
        val rows = compareNow(cur, state.samples, state.totals, profile, share)
        val labelW = (right - x) * 0.32f
        val valueW = h * 0.12f
        val barMax = right - x - labelW - valueW
        val rowH = h * 0.068f
        rows.forEachIndexed { i, row ->
            val y = pad + h * 0.10f + i * rowH
            text(c, row.label, x, y + rowH * 0.62f, h * 0.04f, if (i == 0) TEXT else DIM, if (i == 0) medium else regular)
            val v = row.v ?: run {
                text(c, "veri yok", x + labelW, y + rowH * 0.62f, h * 0.035f, 0xFF5C6370.toInt()); return@forEachIndexed
            }
            p.style = Paint.Style.FILL; p.color = Level.of(v).color; p.alpha = if (row.estimated) 110 else 255
            c.drawRoundRect(RectF(x + labelW, y + rowH * 0.18f, x + labelW + barMax * v / 100f, y + rowH * 0.82f),
                h * 0.008f, h * 0.008f, p)
            p.alpha = 255
            val label = (if (row.estimated) "≈" else "") + "$v"
            text(c, label, x + labelW + barMax * v / 100f + h * 0.012f, y + rowH * 0.64f, h * 0.04f, TEXT, medium)
        }
        val noteY = pad + h * 0.10f + rows.size * rowH + h * 0.035f
        if (rows.any { it.estimated && it.v != null }) {
            text(c, "≈ İstanbul geneli × Anadolu payı (kendi kaydı yok)", x, noteY, h * 0.03f, 0xFF5C6370.toInt())
        }
    }

    private fun drawDay(c: Canvas, r: RectF, h: Float, cur: Reading, profile: Profile?, share: Double, now: Long) {
        val day0 = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), IST).toLocalDate().atStartOfDay(IST).toInstant().toEpochMilli()
        val day1 = day0 + DAY
        fun xOf(t: Long) = r.left + (t - day0).toFloat() / DAY * r.width()
        fun yOf(v: Int) = r.bottom - v.coerceIn(0, 100) / 100f * r.height()

        val past = anadoluPast(state.anadolu, state.day, share, day0, now) + ChartPoint(now, cur.anadolu, false)
        val peak = past.maxByOrNull { it.v }
        val titleY = r.top - h * 0.06f
        val tw = text(c, "BUGÜN", r.left - h * 0.06f, titleY, h * 0.05f, DIM, medium)
        peak?.let {
            text(c, "zirve ${fmt(HM, it.t)} %${it.v}", r.left - h * 0.06f + tw + h * 0.03f, titleY, h * 0.042f, Level.of(it.v).color)
        }
        // Legend.
        val lx = r.right
        val ly = titleY
        var x = lx
        x -= text(c, "normal gün", x, ly, h * 0.032f, DIM, regular, Paint.Align.RIGHT) + h * 0.015f
        dash(c, x - h * 0.05f, ly - h * 0.01f, x, ly - h * 0.01f, h, dotted = true); x -= h * 0.08f
        x -= text(c, "İst. geneli", x, ly, h * 0.032f, DIM, regular, Paint.Align.RIGHT) + h * 0.015f
        line.color = 0xFF6FA8DC.toInt(); line.strokeWidth = h * 0.004f; line.pathEffect = null
        c.drawLine(x - h * 0.05f, ly - h * 0.01f, x, ly - h * 0.01f, line); x -= h * 0.08f
        x -= text(c, "Anadolu", x, ly, h * 0.032f, DIM, regular, Paint.Align.RIGHT) + h * 0.015f
        line.color = TEXT; line.strokeWidth = h * 0.008f
        c.drawLine(x - h * 0.05f, ly - h * 0.01f, x, ly - h * 0.01f, line)

        // Level bands and grid.
        listOf(0 to 30, 30 to 50, 50 to 70, 70 to 100).forEachIndexed { i, (a, b) ->
            p.style = Paint.Style.FILL; p.color = Level.entries[i].color; p.alpha = 30
            c.drawRect(r.left, yOf(b), r.right, yOf(a), p)
        }
        p.alpha = 255
        for (v in listOf(30, 50, 70)) text(c, "$v", r.left - h * 0.012f, yOf(v) + h * 0.012f, h * 0.03f, DIM, regular, Paint.Align.RIGHT)
        line.pathEffect = null; line.strokeWidth = 1f; line.color = 0x33FFFFFF
        for (hr in 0..24 step 3) {
            val gx = xOf(day0 + hr * HOUR)
            c.drawLine(gx, r.top, gx, r.bottom, line)
            text(c, "%02d".format(hr), gx, r.bottom + h * 0.045f, h * 0.032f, DIM, regular, Paint.Align.CENTER)
        }

        // Typical day (dotted).
        profile?.let { pr ->
            val n = normalDay(pr, day0, share)
            if (n.size > 1) {
                val path = Path().apply { moveTo(xOf(n[0].t), yOf(n[0].v)); n.drop(1).forEach { lineTo(xOf(it.t), yOf(it.v)) } }
                line.color = DIM; line.strokeWidth = h * 0.005f
                line.pathEffect = DashPathEffect(floatArrayOf(h * 0.004f, h * 0.012f), 0f)
                c.drawPath(path, line); line.pathEffect = null
            }
        }
        // City index today (thin blue).
        val city = state.day.filter { it.t >= day0 } + Point(now, cur.total)
        if (city.size > 1) {
            val path = Path().apply { moveTo(xOf(city[0].t), yOf(city[0].v)); city.drop(1).forEach { lineTo(xOf(it.t), yOf(it.v)) } }
            line.color = 0xFF6FA8DC.toInt(); line.strokeWidth = h * 0.004f
            c.drawPath(path, line)
        }
        // Anadolu today: measured bright, estimated dim.
        line.strokeWidth = h * 0.008f; line.color = TEXT
        for (i in 1 until past.size) {
            val a = past[i - 1]; val b = past[i]
            if (b.t - a.t > 20 * MINUTE) continue
            line.alpha = if (a.estimated || b.estimated) 90 else 255
            c.drawLine(xOf(a.t), yOf(a.v), xOf(b.t), yOf(b.v), line)
        }
        line.alpha = 255
        // Rest of the day (dashed forecast).
        profile?.let { pr ->
            val f = forecastAnadolu(cur, pr, ((day1 - now) / MINUTE).toInt())
            if (f.isNotEmpty()) {
                val path = Path().apply { moveTo(xOf(now), yOf(cur.anadolu)); f.forEach { lineTo(xOf(it.t), yOf(it.v)) } }
                line.color = TEXT; line.alpha = 170; line.strokeWidth = h * 0.006f
                line.pathEffect = DashPathEffect(floatArrayOf(h * 0.02f, h * 0.015f), 0f)
                c.drawPath(path, line); line.pathEffect = null; line.alpha = 255
            }
        }
        // Now.
        line.color = TEXT; line.alpha = 120; line.strokeWidth = 2f
        c.drawLine(xOf(now), r.top, xOf(now), r.bottom, line); line.alpha = 255
        p.style = Paint.Style.FILL; p.color = Level.of(cur.anadolu).color
        c.drawCircle(xOf(now), yOf(cur.anadolu), h * 0.013f, p)
        peak?.let {
            p.color = TEXT
            c.drawCircle(xOf(it.t), yOf(it.v), h * 0.008f, p)
        }
    }

    private fun dash(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, h: Float, dotted: Boolean) {
        line.color = DIM; line.strokeWidth = h * 0.005f
        line.pathEffect = DashPathEffect(if (dotted) floatArrayOf(h * 0.004f, h * 0.012f) else floatArrayOf(h * 0.02f, h * 0.015f), 0f)
        c.drawLine(x0, y0, x1, y1, line)
        line.pathEffect = null
    }
}
