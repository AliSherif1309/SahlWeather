package com.sahl.weather

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/**
 * Custom rounded temperature range bar for the 7-day forecast rows.
 */
class TempRangeBarView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val startFrac: Float,
    private val endFrac: Float,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f

        paint.shader = null
        paint.color = p.ring
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)

        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val rawLeft = if (isRtl) (1f - endFrac) * w else startFrac * w
        val rawRight = if (isRtl) (1f - startFrac) * w else endFrac * w
        val left = rawLeft.coerceIn(0f, w - h)
        val right = maxOf(rawRight, left + h).coerceIn(left + h, w)

        paint.shader = LinearGradient(
            left, 0f, right, 0f,
            intArrayOf(0xFF1E8A70.toInt(), p.gold, 0xFFE7A15B.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        rect.set(left, 0f, right, h)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.shader = null
    }
}

/**
 * Rounded AQI severity meter bar (custom View; no stock ProgressBar/SeekBar).
 */
class AqiMeterBarView(
    ctx: Context,
    private val p: SahlUi.Palette,
    fraction: Float,
    private val fillColor: Int,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val frac = fraction.coerceIn(0.05f, 1f)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f

        paint.color = p.ring
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)

        val fw = maxOf(h, w * frac)
        paint.color = fillColor
        if (layoutDirection == LAYOUT_DIRECTION_RTL) {
            rect.set(w - fw, 0f, w, h)
        } else {
            rect.set(0f, 0f, fw, h)
        }
        canvas.drawRoundRect(rect, r, r, paint)
    }
}

/**
 * Minimal page indicator dots for swiping between saved cities.
 */
class PageDotsView(
    ctx: Context,
    private val p: SahlUi.Palette,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var count: Int = 1
        set(value) { field = value.coerceAtLeast(1); invalidate() }
    var selected: Int = 0
        set(value) { field = value.coerceIn(0, (count - 1).coerceAtLeast(0)); invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density
        val dotW = (6 * d).toInt()
        val activeW = (18 * d).toInt()
        val gap = (6 * d).toInt()
        val totalW = if (count <= 1) dotW else activeW + (count - 1) * dotW + (count - 1) * gap
        val totalH = (8 * d).toInt()
        setMeasuredDimension(totalW + paddingLeft + paddingRight, totalH + paddingTop + paddingBottom)
    }

    override fun onDraw(canvas: Canvas) {
        if (count <= 1) return
        val d = resources.displayMetrics.density
        val dotH = 6 * d
        val dotW = 6 * d
        val activeW = 18 * d
        val gap = 6 * d
        val cy = height / 2f
        val rect = RectF()
        var x = paddingLeft.toFloat()
        for (i in 0 until count) {
            val idx = if (layoutDirection == LAYOUT_DIRECTION_RTL) count - 1 - i else i
            val isSel = idx == selected
            val w = if (isSel) activeW else dotW
            paint.color = if (isSel) p.gold else p.ring
            rect.set(x, cy - dotH / 2f, x + w, cy + dotH / 2f)
            canvas.drawRoundRect(rect, dotH / 2f, dotH / 2f, paint)
            x += w + gap
        }
    }
}
