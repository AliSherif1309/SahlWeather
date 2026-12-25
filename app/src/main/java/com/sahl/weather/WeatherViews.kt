package com.sahl.weather

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Custom rounded temperature range bar for the 7-day forecast rows.
 * Optional [currentFrac] draws a live golden dot on Today's row showing current temp position.
 */
class TempRangeBarView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val startFrac: Float,
    private val endFrac: Float,
    private val currentFrac: Float? = null,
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

        if (currentFrac != null) {
            val cf = currentFrac.coerceIn(startFrac, endFrac)
            val cx = if (isRtl) (1f - cf) * w else cf * w
            val safeX = cx.coerceIn(r, w - r)
            paint.color = p.surface
            canvas.drawCircle(safeX, r, r + 1.5f, paint)
            paint.color = 0xFFFFF8E7.toInt()
            canvas.drawCircle(safeX, r, r * 0.78f, paint)
        }
    }
}

/**
 * Mini custom Canvas wind compass rose showing live wind direction arrow.
 */
class CompassRoseView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val directionDeg: Int,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrowPath = Path()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = (minOf(width, height) / 2f) - 2f * resources.displayMetrics.density
        if (r <= 4f) return

        // Outer dial ring
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * resources.displayMetrics.density
        paint.color = p.ring
        canvas.drawCircle(cx, cy, r, paint)

        // Subtle north tick
        paint.color = p.gold
        canvas.drawLine(cx, cy - r, cx, cy - r + 3.5f * resources.displayMetrics.density, paint)

        // Rotate needle to meteorological wind direction
        canvas.save()
        canvas.rotate(directionDeg.toFloat(), cx, cy)
        arrowPath.reset()
        val tipY = cy - r * 0.68f
        val tailY = cy + r * 0.56f
        val wing = r * 0.30f
        arrowPath.moveTo(cx, tipY)
        arrowPath.lineTo(cx + wing, cy + r * 0.12f)
        arrowPath.lineTo(cx, tailY * 0.4f + cy * 0.6f)
        arrowPath.lineTo(cx - wing, cy + r * 0.12f)
        arrowPath.close()
        paint.style = Paint.Style.FILL
        paint.color = p.gold
        canvas.drawPath(arrowPath, paint)
        canvas.restore()

        paint.style = Paint.Style.FILL
        paint.color = p.surface
        canvas.drawCircle(cx, cy, 1.8f * resources.displayMetrics.density, paint)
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

/**
 * Interactive 24-Hour Temperature & Rain Curve (Custom Canvas).
 * - Smooth emerald-to-gold cubic bezier temperature curve + translucent gradient fill
 * - Subtle blue rain-chance vertical bars underneath
 * - Golden dashed sunrise/sunset markers
 * - Tap or drag to inspect exact hour values
 */
class HourlyChartView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val hourly: List<HourlyForecast>,
    private val tempUnit: TempUnit,
    private val numerals: NumeralStyle,
    private val sunriseFrac: Float?,
    private val sunsetFrac: Float?,
    private val onSelectHour: (Int, HourlyForecast) -> Unit,
) : View(ctx) {
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val linePath = Path()
    private val fillPath = Path()
    private val rect = RectF()

    var selectedIndex: Int = 0
        set(value) {
            if (hourly.isEmpty()) return
            val clamped = value.coerceIn(0, hourly.lastIndex)
            if (field != clamped) {
                field = clamped
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
                onSelectHour(clamped, hourly[clamped])
            }
        }

    private fun chartLeft(): Float = 14f * resources.displayMetrics.density
    private fun chartRight(): Float = width - 14f * resources.displayMetrics.density

    private fun xForIndex(i: Int, count: Int, left: Float, right: Float): Float {
        if (count <= 1) return (left + right) / 2f
        val frac = i.toFloat() / (count - 1).toFloat()
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) {
            right - frac * (right - left)
        } else {
            left + frac * (right - left)
        }
    }

    private fun xForFrac(frac: Float, left: Float, right: Float): Float {
        val f = frac.coerceIn(0f, 1f)
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) {
            right - f * (right - left)
        } else {
            left + f * (right - left)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (hourly.size < 2) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val left = chartLeft()
                val right = chartRight()
                val span = (right - left).coerceAtLeast(1f)
                val rawFrac = ((event.x - left) / span).coerceIn(0f, 1f)
                val frac = if (layoutDirection == LAYOUT_DIRECTION_RTL) 1f - rawFrac else rawFrac
                selectedIndex = (frac * hourly.lastIndex).roundToInt()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        if (hourly.isEmpty()) return
        val d = resources.displayMetrics.density
        val left = chartLeft()
        val right = chartRight()
        val top = 26f * d
        val base = height - 28f * d
        val chartH = (base - top).coerceAtLeast(1f)
        val count = hourly.size

        // Subtle baseline
        markerPaint.pathEffect = null
        markerPaint.strokeWidth = 1f * d
        markerPaint.color = p.ring
        canvas.drawLine(left, base, right, base, markerPaint)

        // Rain chance bars underneath curve
        val maxBarH = chartH * 0.42f
        val barW = ((right - left) / count.coerceAtLeast(1) * 0.48f).coerceIn(2f * d, 8f * d)
        barPaint.color = 0x557FA8E8
        for (i in 0 until count) {
            val prob = hourly[i].precipProbPercent.coerceIn(0, 100)
            if (prob < 5) continue
            val cx = xForIndex(i, count, left, right)
            val bh = maxBarH * (prob / 100f)
            rect.set(cx - barW / 2f, base - bh, cx + barW / 2f, base)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
        }

        // Golden sunrise/sunset dashed vertical markers
        val dash = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)
        markerPaint.pathEffect = dash
        markerPaint.strokeWidth = 1.2f * d
        markerPaint.color = 0x88E2C25B.toInt()
        listOfNotNull(sunriseFrac, sunsetFrac).forEach { frac ->
            val mx = xForFrac(frac, left, right)
            canvas.drawLine(mx, top - 6f * d, mx, base, markerPaint)
            dotPaint.color = p.gold
            canvas.drawCircle(mx, top - 8f * d, 3.2f * d, dotPaint)
        }
        markerPaint.pathEffect = null

        // Compute temperature points
        val minT = hourly.minOf { it.tempC }
        val maxT = hourly.maxOf { it.tempC }
        val spanT = (maxT - minT).coerceAtLeast(2.0)
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        for (i in 0 until count) {
            xs[i] = xForIndex(i, count, left, right)
            val norm = ((hourly[i].tempC - minT) / spanT).toFloat()
            ys[i] = base - (0.14f + norm * 0.72f) * chartH
        }

        // Build smooth cubic bezier path
        linePath.reset()
        fillPath.reset()
        linePath.moveTo(xs[0], ys[0])
        fillPath.moveTo(xs[0], base)
        fillPath.lineTo(xs[0], ys[0])
        for (i in 0 until count - 1) {
            val midX = (xs[i] + xs[i + 1]) / 2f
            linePath.cubicTo(midX, ys[i], midX, ys[i + 1], xs[i + 1], ys[i + 1])
            fillPath.cubicTo(midX, ys[i], midX, ys[i + 1], xs[i + 1], ys[i + 1])
        }
        fillPath.lineTo(xs[count - 1], base)
        fillPath.close()

        // Soft emerald/gold gradient fill
        fillPaint.shader = LinearGradient(
            0f, top, 0f, base,
            intArrayOf(0x441E8A70, 0x051E8A70),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(fillPath, fillPaint)
        fillPaint.shader = null

        // Curve stroke in emerald -> gold gradient
        linePaint.strokeWidth = 2.8f * d
        linePaint.shader = LinearGradient(
            left, 0f, right, 0f,
            intArrayOf(p.green, p.gold, p.orange),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(linePath, linePaint)
        linePaint.shader = null

        // Subtle H / L peak markers when distinct from selected hour
        val sel = selectedIndex.coerceIn(0, count - 1)
        val maxIdx = hourly.indices.maxByOrNull { hourly[it].tempC } ?: 0
        val minIdx = hourly.indices.minByOrNull { hourly[it].tempC } ?: 0
        textPaint.textSize = 9.5f * d
        textPaint.isFakeBoldText = true
        if (kotlin.math.abs(maxIdx - sel) >= 2) {
            textPaint.color = p.orange
            val mx = xs[maxIdx].coerceIn(left + 16f * d, right - 16f * d)
            canvas.drawText(
                WeatherMath.formatTempValue(hourly[maxIdx].tempC, tempUnit, numerals),
                mx,
                (ys[maxIdx] - 7f * d).coerceAtLeast(11f * d),
                textPaint,
            )
        }
        if (minIdx != maxIdx && kotlin.math.abs(minIdx - sel) >= 2) {
            textPaint.color = p.green
            val lx = xs[minIdx].coerceIn(left + 16f * d, right - 16f * d)
            canvas.drawText(
                WeatherMath.formatTempValue(hourly[minIdx].tempC, tempUnit, numerals),
                lx,
                (ys[minIdx] + 13f * d).coerceAtMost(base - 4f * d),
                textPaint,
            )
        }

        // Selected hour hairline + glowing golden dot
        val sx = xs[sel]
        val sy = ys[sel]
        markerPaint.color = 0x55E2C25B
        markerPaint.strokeWidth = 1.2f * d
        canvas.drawLine(sx, top - 2f * d, sx, base, markerPaint)

        dotPaint.color = 0x44E2C25B
        canvas.drawCircle(sx, sy, 9.5f * d, dotPaint)
        dotPaint.color = p.gold
        canvas.drawCircle(sx, sy, 4.8f * d, dotPaint)
        dotPaint.color = p.surface
        canvas.drawCircle(sx, sy, 2.0f * d, dotPaint)

        // Selected temp label above point
        textPaint.color = p.ink
        textPaint.textSize = 11.5f * d
        textPaint.isFakeBoldText = true
        val clampedTextX = sx.coerceIn(left + 16f * d, right - 16f * d)
        canvas.drawText(
            WeatherMath.formatTempValue(hourly[sel].tempC, tempUnit, numerals),
            clampedTextX,
            (sy - 11f * d).coerceAtLeast(13f * d),
            textPaint,
        )

        // Sparse x-axis time labels (every ~6 hours)
        textPaint.color = p.muted
        textPaint.textSize = 10f * d
        textPaint.isFakeBoldText = false
        val step = if (count >= 18) 6 else if (count >= 8) 3 else 1
        var i = 0
        while (i < count) {
            val t = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(hourly[i].timeIso), numerals)
            canvas.drawText(t, xs[i], height - 8f * d, textPaint)
            i += step
        }
        if ((count - 1) % step != 0 && count > 2) {
            val lastIdx = count - 1
            val t = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(hourly[lastIdx].timeIso), numerals)
            canvas.drawText(t, xs[lastIdx], height - 8f * d, textPaint)
        }
    }
}

/**
 * Custom Canvas semi-circular Sun Progress Arc from sunrise to sunset.
 */
class SunArcView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val sunArc: SunArcState,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val padH = 16f * d
        val stroke = 3.2f * d
        val radius = minOf((width - padH * 2f) / 2f, height - 22f * d).coerceAtLeast(18f * d)
        val cx = width / 2f
        val horizonY = height - 14f * d
        rect.set(cx - radius, horizonY - radius, cx + radius, horizonY + radius)

        // Dashed horizon line
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.1f * d
        paint.color = p.ring
        paint.pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)
        canvas.drawLine(cx - radius - 8f * d, horizonY, cx + radius + 8f * d, horizonY, paint)
        paint.pathEffect = null

        // Remaining track arc
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = p.ring
        canvas.drawArc(rect, 180f, 180f, false, paint)

        // Progress arc (RTL-aware)
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val prog = sunArc.progress.coerceIn(0f, 1f)
        if (prog > 0.01f) {
            paint.shader = LinearGradient(
                cx - radius, horizonY, cx + radius, horizonY,
                intArrayOf(p.green, p.gold, p.orange),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            if (isRtl) {
                canvas.drawArc(rect, 0f, -180f * prog, false, paint)
            } else {
                canvas.drawArc(rect, 180f, 180f * prog, false, paint)
            }
            paint.shader = null
        }

        // Horizon sunrise/sunset dots
        paint.style = Paint.Style.FILL
        paint.color = p.gold
        canvas.drawCircle(cx - radius, horizonY, 3f * d, paint)
        canvas.drawCircle(cx + radius, horizonY, 3f * d, paint)

        // Sun position on arc
        val angleRad = if (isRtl) {
            prog * PI
        } else {
            PI - prog * PI
        }
        val sunX = cx + (radius * cos(angleRad)).toFloat()
        val sunY = horizonY - (radius * sin(angleRad)).toFloat()

        if (sunArc.isDaylight) {
            paint.color = 0x44F5C84C
            canvas.drawCircle(sunX, sunY, 10.5f * d, paint)
            paint.color = 0xFFF5C84C.toInt()
            canvas.drawCircle(sunX, sunY, 5.2f * d, paint)
            paint.color = 0xFFFFF8E7.toInt()
            canvas.drawCircle(sunX, sunY, 2.3f * d, paint)
        } else {
            paint.color = p.muted
            canvas.drawCircle(sunX, sunY, 4.5f * d, paint)
        }
    }
}

/**
 * Custom Canvas live Moon Phase vector with accurate illumination terminator.
 */
class MoonPhaseView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val moon: MoonPhaseInfo,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()
    private val ovalRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = (minOf(width, height) / 2f) - 4f * resources.displayMetrics.density
        if (r <= 4f) return

        // Subtle outer halo
        paint.style = Paint.Style.FILL
        paint.color = 0x22E2C25B
        canvas.drawCircle(cx, cy, r + 3f * resources.displayMetrics.density, paint)

        // Dark lunar disc base
        paint.color = 0xFF23302C.toInt()
        canvas.drawCircle(cx, cy, r, paint)

        // Clip to circle and render lit portion
        canvas.save()
        clipPath.reset()
        clipPath.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val litColor = 0xFFEDEBE4.toInt()
        val phase = moon.phase.coerceIn(0f, 1f)
        // cosTerm: +1 at new moon, 0 at quarters, -1 at full moon
        val cosTerm = cos(2.0 * PI * phase).toFloat()
        val terminatorRx = r * kotlin.math.abs(cosTerm)

        if (phase > 0.02f && phase < 0.98f) {
            // Draw illuminated hemisphere (right side for waxing, left for waning)
            paint.color = litColor
            val halfRect = if (moon.isWaxing) {
                RectF(cx, cy - r, cx + r, cy + r)
            } else {
                RectF(cx - r, cy - r, cx, cy + r)
            }
            canvas.drawRect(halfRect, paint)

            // Draw elliptical terminator overlay
            ovalRect.set(cx - terminatorRx, cy - r, cx + terminatorRx, cy + r)
            // When gibbous (cosTerm < 0), terminator expands lit area; when crescent (cosTerm > 0), darkens it.
            paint.color = if (cosTerm < 0f) litColor else 0xFF23302C.toInt()
            canvas.drawOval(ovalRect, paint)
        }

        canvas.restore()

        // Delicate gold rim stroke
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * resources.displayMetrics.density
        paint.color = 0x66E2C25B
        canvas.drawCircle(cx, cy, r, paint)
    }
}
