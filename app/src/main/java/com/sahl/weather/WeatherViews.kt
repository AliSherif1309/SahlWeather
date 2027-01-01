package com.sahl.weather

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ScrollView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Animated atmospheric backdrop for the Hero card.
 * Respects ANIMATOR_DURATION_SCALE, throttles frames to ~42ms, and pauses when detached/invisible.
 */
class AtmosphericHeroView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private var iconKind: WeatherIconKind,
    private var isDay: Boolean,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val animHandler = Handler(Looper.getMainLooper())
    private var tick = 0f
    private var running = false
    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            tick += 0.042f
            invalidate()
            animHandler.postDelayed(this, 42L)
        }
    }

    private val stars = FloatArray(36) { i ->
        val seed = ((i * 73856093) xor (i * 19349663)) and 0x7FFFFFFF
        (seed % 1000) / 1000f
    }

    fun updateScene(kind: WeatherIconKind, day: Boolean) {
        iconKind = kind
        isDay = day
        invalidate()
    }

    private fun animationsEnabled(): Boolean {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        return scale > 0f
    }

    fun setPaused(paused: Boolean) {
        if (paused) stopLoop() else startLoopIfEligible()
    }

    private fun startLoopIfEligible() {
        if (running || !isAttachedToWindow || visibility != VISIBLE || !animationsEnabled()) return
        running = true
        animHandler.postDelayed(frameRunnable, 42L)
    }

    private fun stopLoop() {
        running = false
        animHandler.removeCallbacks(frameRunnable)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startLoopIfEligible()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startLoopIfEligible() else stopLoop()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density

        // Base atmospheric gradient
        val topColor = when (iconKind) {
            WeatherIconKind.CLEAR -> if (isDay) {
                if (p.dark) 0xFF17352B.toInt() else 0xFFEAF6EE.toInt()
            } else {
                if (p.dark) 0xFF111C22.toInt() else 0xFFE7ECF2.toInt()
            }
            WeatherIconKind.DUST -> if (p.dark) 0xFF2B2418.toInt() else 0xFFF7EFE0.toInt()
            WeatherIconKind.RAIN, WeatherIconKind.STORM -> if (p.dark) 0xFF132224.toInt() else 0xFFE4ECEF.toInt()
            else -> if (p.dark) 0xFF1A2925.toInt() else 0xFFEDF2EE.toInt()
        }
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, w, h, topColor, p.surface, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        when (iconKind) {
            WeatherIconKind.CLEAR -> {
                if (isDay) {
                    val sx = if (layoutDirection == LAYOUT_DIRECTION_RTL) w * 0.16f else w * 0.84f
                    val sy = h * 0.22f
                    val pulse = 1f + sin(tick * 1.1f) * 0.04f
                    paint.shader = RadialGradient(
                        sx, sy, w * 0.55f * pulse,
                        intArrayOf(if (p.dark) 0x3CE2C25B else 0x45D4AF37, 0x00000000),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawCircle(sx, sy, w * 0.55f * pulse, paint)
                    paint.shader = null
                    // Gentle sun rays
                    paint.color = if (p.dark) 0x16E2C25B else 0x1AD4AF37
                    paint.strokeWidth = 1.5f * d
                    for (i in 0 until 6) {
                        val a = tick * 0.18f + i * (PI.toFloat() / 3f)
                        canvas.drawLine(
                            sx + cos(a) * 28f * d,
                            sy + sin(a) * 28f * d,
                            sx + cos(a) * 72f * d,
                            sy + sin(a) * 72f * d,
                            paint,
                        )
                    }
                } else {
                    // Twinkling stars + subtle moonlight glow
                    val mx = if (layoutDirection == LAYOUT_DIRECTION_RTL) w * 0.18f else w * 0.82f
                    paint.shader = RadialGradient(
                        mx, h * 0.25f, w * 0.38f,
                        intArrayOf(if (p.dark) 0x26E2C25B else 0x1E7FA8E8, 0x00000000),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawCircle(mx, h * 0.25f, w * 0.38f, paint)
                    paint.shader = null
                    val starColor = if (p.dark) 0xFFEDEBE4.toInt() else 0xFF3A6CB5.toInt()
                    for (i in 0 until 18) {
                        val x = stars[i * 2] * w
                        val y = stars[i * 2 + 1] * h * 0.72f
                        val alpha = (40 + 130 * ((sin(tick * (1.2f + i * 0.17f) + i) + 1f) * 0.5f)).toInt()
                        paint.color = (starColor and 0x00FFFFFF) or (alpha shl 24)
                        canvas.drawCircle(x, y, (1.0f + (i % 3) * 0.45f) * d, paint)
                    }
                }
            }
            WeatherIconKind.PARTLY_CLOUDY, WeatherIconKind.CLOUDY, WeatherIconKind.FOG -> {
                val mistAlpha = if (iconKind == WeatherIconKind.FOG) 0x26 else 0x18
                val baseColor = if (p.dark) 0x9BA8A3 else 0x5E6B66
                paint.color = (mistAlpha shl 24) or baseColor
                for (i in 0 until 3) {
                    val drift = ((tick * (10f + i * 4f) * d) + i * w * 0.38f) % (w + 180f * d) - 90f * d
                    val cy = h * (0.26f + i * 0.24f) + if (iconKind == WeatherIconKind.FOG) sin(tick + i) * 4f * d else 0f
                    canvas.drawRoundRect(
                        RectF(drift - 70f * d, cy - 18f * d, drift + 70f * d, cy + 18f * d),
                        24f * d,
                        24f * d,
                        paint,
                    )
                }
            }
            WeatherIconKind.RAIN, WeatherIconKind.STORM -> {
                if (iconKind == WeatherIconKind.STORM) {
                    val flashPhase = (tick * 0.45f) % 4.0f
                    if (flashPhase > 3.84f) {
                        paint.color = 0x26FFF8E7
                        canvas.drawRect(0f, 0f, w, h, paint)
                    }
                }
                paint.color = if (p.dark) 0x487FA8E8 else 0x3D3A6CB5
                paint.strokeWidth = 1.4f * d
                paint.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 18) {
                    val x0 = ((i * 53.7f * d) + tick * 24f * d) % (w + 20f * d) - 10f * d
                    val y0 = ((i * 39.1f * d) + tick * 155f * d) % (h + 30f * d) - 15f * d
                    canvas.drawLine(x0, y0, x0 - 6f * d, y0 + 18f * d, paint)
                }
            }
            WeatherIconKind.DUST -> {
                paint.shader = LinearGradient(
                    0f, h * 0.45f, 0f, h,
                    intArrayOf(0x00000000, if (p.dark) 0x33E2C25B else 0x2CD4AF37),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, h * 0.45f, w, h, paint)
                paint.shader = null
                for (i in 0 until 20) {
                    val x = ((i * 47.3f * d) + tick * (28f + (i % 4) * 8f) * d) % (w + 24f * d) - 12f * d
                    val y = ((i * 29.7f) % 100f) / 100f * h + sin(tick * 2f + i) * 3f * d
                    val r = (1.2f + (i % 3) * 0.6f) * d
                    paint.color = if (p.dark) 0x44E2C25B else 0x44B5621A
                    canvas.drawCircle(x, y, r, paint)
                }
            }
            WeatherIconKind.SNOW -> {
                for (i in 0 until 18) {
                    val x = ((i * 59f * d) + sin(tick * 1.4f + i) * 14f * d) % w
                    val safeX = if (x < 0f) x + w else x
                    val y = ((i * 31f * d) + tick * (22f + (i % 3) * 7f) * d) % (h + 12f * d) - 6f * d
                    paint.color = if (p.dark) 0x66EDEBE4 else 0x663A6CB5
                    canvas.drawCircle(safeX, y, (1.6f + (i % 3) * 0.6f) * d, paint)
                }
            }
        }
    }
}

/**
 * Pure-platform Pull-to-Refresh FrameLayout wrapping a ScrollView.
 */
class PullToRefreshLayout(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val scrollView: ScrollView,
    private val onRefresh: () -> Unit,
) : FrameLayout(ctx) {
    private val d = resources.displayMetrics.density
    private val triggerPx = 68f * d
    private val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var startY = 0f
    private var startX = 0f
    private var pulling = false
    private var thresholdCrossed = false
    private var pullOffset = 0f

    var isRefreshing: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                pullOffset = 0f
                thresholdCrossed = false
            }
            ringView.isSpinning = value
            ringView.progress = if (value) 1f else 0f
            ringView.translationY = if (value) 10f * d else -44f * d
            ringView.alpha = if (value) 1f else 0f
        }

    private val ringView = RefreshRingView(ctx, p).apply {
        alpha = 0f
        translationY = -44f * d
    }

    init {
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val ringSize = (34 * d).toInt()
        addView(
            ringView,
            LayoutParams(ringSize, ringSize, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL),
        )
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (isRefreshing) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                pulling = false
                thresholdCrossed = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - startY
                val dx = ev.x - startX
                if (scrollView.scrollY == 0 && dy > touchSlop && abs(dy) > abs(dx) * 1.4f) {
                    pulling = true
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!pulling || isRefreshing) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val raw = (ev.y - startY).coerceAtLeast(0f)
                pullOffset = (raw * 0.55f).coerceAtMost(triggerPx * 1.35f)
                val frac = (pullOffset / triggerPx).coerceIn(0f, 1f)
                ringView.progress = frac
                ringView.alpha = frac
                ringView.translationY = (-36f * d) + pullOffset * 0.72f
                if (frac >= 1f && !thresholdCrossed) {
                    thresholdCrossed = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val shouldTrigger = ev.actionMasked == MotionEvent.ACTION_UP && pullOffset >= triggerPx
                pulling = false
                if (shouldTrigger) {
                    isRefreshing = true
                    onRefresh()
                } else {
                    ringView.animate().alpha(0f).translationY(-44f * d).setDuration(180L).start()
                    pullOffset = 0f
                }
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private class RefreshRingView(ctx: Context, private val p: SahlUi.Palette) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var angle = 0f
        var progress: Float = 0f
            set(value) { field = value.coerceIn(0f, 1f); invalidate() }
        var isSpinning: Boolean = false
            set(value) {
                field = value
                if (value) postOnAnimation(spinStep)
                invalidate()
            }
        private val spinStep = object : Runnable {
            override fun run() {
                if (!isSpinning || !isAttachedToWindow) return
                angle = (angle + 10f) % 360f
                invalidate()
                postOnAnimation(this)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val d = resources.displayMetrics.density
            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(width, height) / 2f - 2f * d
            paint.style = Paint.Style.FILL
            paint.color = p.surface
            canvas.drawCircle(cx, cy, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f * d
            paint.color = p.ring
            canvas.drawCircle(cx, cy, r, paint)

            val arcR = r - 5f * d
            rect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
            paint.strokeWidth = 2.6f * d
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = if (progress >= 1f || isSpinning) p.gold else p.green
            val sweep = if (isSpinning) 250f else (300f * progress)
            val start = if (isSpinning) angle else -90f
            canvas.drawArc(rect, start, sweep, false, paint)
        }
    }
}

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

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * resources.displayMetrics.density
        paint.color = p.ring
        canvas.drawCircle(cx, cy, r, paint)

        paint.color = p.gold
        canvas.drawLine(cx, cy - r, cx, cy - r + 3.5f * resources.displayMetrics.density, paint)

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
 * Custom 240-degree Barometer arc gauge (980–1040 hPa).
 */
class PressureGaugeView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val pressureHpa: Double,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height * 0.56f
        val r = (minOf(width, height) * 0.43f).coerceAtLeast(10f)
        rect.set(cx - r, cy - r, cx + r, cy + r)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f * d
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = p.ring
        canvas.drawArc(rect, 150f, 240f, false, paint)

        val frac = ((pressureHpa - 980.0) / 60.0).toFloat().coerceIn(0f, 1f)
        paint.color = p.gold
        canvas.drawArc(rect, 150f, 240f * frac, false, paint)

        val angleRad = Math.toRadians((150f + 240f * frac).toDouble())
        val nx = cx + (r * 0.72f * cos(angleRad)).toFloat()
        val ny = cy + (r * 0.72f * sin(angleRad)).toFloat()
        paint.strokeWidth = 1.8f * d
        paint.color = p.ink
        canvas.drawLine(cx, cy, nx, ny, paint)
        paint.style = Paint.Style.FILL
        paint.color = p.gold
        canvas.drawCircle(cx, cy, 2.6f * d, paint)
    }
}

/**
 * Rounded UV spectrum gradient bar (0–12+) with glowing position indicator dot.
 */
class UvSpectrumBarView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val uvIndex: Double,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        val frac = (uvIndex / 12.0).toFloat().coerceIn(0f, 1f)
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL

        val colors = if (isRtl) {
            intArrayOf(0xFFEF7B7B.toInt(), 0xFFE7A15B.toInt(), 0xFFE2C25B.toInt(), 0xFF34C78A.toInt())
        } else {
            intArrayOf(0xFF34C78A.toInt(), 0xFFE2C25B.toInt(), 0xFFE7A15B.toInt(), 0xFFEF7B7B.toInt())
        }
        paint.shader = LinearGradient(0f, 0f, w, 0f, colors, floatArrayOf(0f, 0.35f, 0.68f, 1f), Shader.TileMode.CLAMP)
        rect.set(0f, h * 0.2f, w, h * 0.8f)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.shader = null

        val cx = (if (isRtl) (1f - frac) * w else frac * w).coerceIn(r, w - r)
        paint.color = p.surface
        canvas.drawCircle(cx, h / 2f, h * 0.50f, paint)
        paint.color = p.ink
        canvas.drawCircle(cx, h / 2f, h * 0.28f, paint)
    }
}

/**
 * Versatile mini sparkline (bezier curve + soft fill or bars) with optional dashed threshold line.
 */
class SparklineView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val values: List<Float>,
    private val lineColor: Int = p.green,
    private val thresholdValue: Float? = null,
    private val isBar: Boolean = false,
) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePath = Path()
    private val fillPath = Path()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        if (values.size < 2) return
        val d = resources.displayMetrics.density
        val pad = 4f * d
        val left = pad
        val right = width - pad
        val top = pad + 2f * d
        val bottom = height - pad - 2f * d
        val ch = (bottom - top).coerceAtLeast(1f)
        val cw = (right - left).coerceAtLeast(1f)

        val minV = if (isBar) 0f else minOf(values.min(), thresholdValue ?: values.min())
        val maxV = maxOf(values.max(), thresholdValue ?: values.max(), minV + 1f)
        val span = (maxV - minV).coerceAtLeast(0.5f)
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL

        if (thresholdValue != null && thresholdValue in minV..maxV) {
            val ty = bottom - ((thresholdValue - minV) / span) * ch
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f * d
            paint.color = 0x88EF7B7B.toInt()
            paint.pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)
            canvas.drawLine(left, ty, right, ty, paint)
            paint.pathEffect = null
        }

        if (isBar) {
            paint.style = Paint.Style.FILL
            paint.color = lineColor
            val bw = (cw / values.size * 0.62f).coerceIn(2f * d, 10f * d)
            for (i in values.indices) {
                val frac = i.toFloat() / (values.size - 1).coerceAtLeast(1)
                val cx = if (isRtl) right - frac * cw else left + frac * cw
                val bh = ((values[i] - minV) / span).coerceIn(0f, 1f) * ch
                rect.set(cx - bw / 2f, bottom - maxOf(bh, 1.5f * d), cx + bw / 2f, bottom)
                canvas.drawRoundRect(rect, bw / 2f, bw / 2f, paint)
            }
            return
        }

        val xs = FloatArray(values.size)
        val ys = FloatArray(values.size)
        for (i in values.indices) {
            val frac = i.toFloat() / (values.size - 1)
            xs[i] = if (isRtl) right - frac * cw else left + frac * cw
            ys[i] = bottom - ((values[i] - minV) / span).coerceIn(0f, 1f) * ch
        }

        linePath.reset()
        fillPath.reset()
        linePath.moveTo(xs[0], ys[0])
        fillPath.moveTo(xs[0], bottom)
        fillPath.lineTo(xs[0], ys[0])
        for (i in 0 until values.lastIndex) {
            val mx = (xs[i] + xs[i + 1]) / 2f
            linePath.cubicTo(mx, ys[i], mx, ys[i + 1], xs[i + 1], ys[i + 1])
            fillPath.cubicTo(mx, ys[i], mx, ys[i + 1], xs[i + 1], ys[i + 1])
        }
        fillPath.lineTo(xs.last(), bottom)
        fillPath.close()

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, top, 0f, bottom,
            intArrayOf((lineColor and 0x00FFFFFF) or 0x44000000, (lineColor and 0x00FFFFFF) or 0x05000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(fillPath, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * d
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = lineColor
        canvas.drawPath(linePath, paint)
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
 * Interactive Multi-Layer 24-Hour Curve (TEMP / RAIN / WIND / UV / DUST).
 */
class HourlyChartView(
    ctx: Context,
    private val p: SahlUi.Palette,
    private val hourly: List<HourlyForecast>,
    private val tempUnit: TempUnit,
    private val windUnit: WindUnit,
    private val numerals: NumeralStyle,
    private val sunriseFrac: Float?,
    private val sunsetFrac: Float?,
    private val aqiHourly: List<HourlyAirQuality> = emptyList(),
    private val onSelectHour: (Int, HourlyForecast) -> Unit,
) : View(ctx) {
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePath = Path()
    private val secondPath = Path()
    private val fillPath = Path()
    private val rect = RectF()

    var mode: HourlyChartMode = HourlyChartMode.TEMP
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var selectedIndex: Int = 0
        set(value) {
            if (hourly.isEmpty()) return
            val clamped = value.coerceIn(0, hourly.lastIndex)
            if (field != clamped) {
                field = clamped
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
                onSelectHour(clamped, hourly[clamped])
            }
        }

    private fun chartLeft(): Float = 14f * resources.displayMetrics.density
    private fun chartRight(): Float = width - 14f * resources.displayMetrics.density

    private fun xForIndex(i: Int, count: Int, left: Float, right: Float): Float {
        if (count <= 1) return (left + right) / 2f
        val frac = i.toFloat() / (count - 1).toFloat()
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) right - frac * (right - left) else left + frac * (right - left)
    }

    private fun xForFrac(frac: Float, left: Float, right: Float): Float {
        val f = frac.coerceIn(0f, 1f)
        return if (layoutDirection == LAYOUT_DIRECTION_RTL) right - f * (right - left) else left + f * (right - left)
    }

    private fun dustForHour(i: Int): Double {
        val timeIso = hourly.getOrNull(i)?.timeIso.orEmpty()
        val prefix = if (timeIso.length >= 13) timeIso.substring(0, 13) else ""
        val match = if (prefix.isNotEmpty()) aqiHourly.firstOrNull { it.timeIso.startsWith(prefix) } else null
        val item = match ?: aqiHourly.getOrNull(i)
        return maxOf(item?.dust ?: 0.0, item?.pm10 ?: 0.0)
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
        val sel = selectedIndex.coerceIn(0, count - 1)

        // Baseline
        markerPaint.pathEffect = null
        markerPaint.strokeWidth = 1f * d
        markerPaint.color = p.ring
        canvas.drawLine(left, base, right, base, markerPaint)

        val xs = FloatArray(count) { i -> xForIndex(i, count, left, right) }
        val ys = FloatArray(count)
        val dash = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)

        var selectedLabel = ""
        var accentColor = p.gold

        when (mode) {
            HourlyChartMode.TEMP -> {
                // Rain chance bars underneath curve
                val maxBarH = chartH * 0.38f
                val barW = ((right - left) / count.coerceAtLeast(1) * 0.46f).coerceIn(2f * d, 8f * d)
                barPaint.color = 0x557FA8E8
                for (i in 0 until count) {
                    val prob = hourly[i].precipProbPercent.coerceIn(0, 100)
                    if (prob < 5) continue
                    val bh = maxBarH * (prob / 100f)
                    rect.set(xs[i] - barW / 2f, base - bh, xs[i] + barW / 2f, base)
                    canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
                }

                // Golden sunrise/sunset dashed vertical markers
                markerPaint.pathEffect = dash
                markerPaint.strokeWidth = 1.2f * d
                markerPaint.color = 0x88E2C25B.toInt()
                listOfNotNull(sunriseFrac, sunsetFrac).forEach { frac ->
                    val mx = xForFrac(frac, left, right)
                    canvas.drawLine(mx, top - 6f * d, mx, base, markerPaint)
                    dotPaint.color = p.gold
                    canvas.drawCircle(mx, top - 8f * d, 3.0f * d, dotPaint)
                }
                markerPaint.pathEffect = null

                val minT = minOf(hourly.minOf { it.tempC }, hourly.minOf { it.feelsLikeC })
                val maxT = maxOf(hourly.maxOf { it.tempC }, hourly.maxOf { it.feelsLikeC })
                val spanT = (maxT - minT).coerceAtLeast(2.0)

                secondPath.reset()
                for (i in 0 until count) {
                    val norm = ((hourly[i].tempC - minT) / spanT).toFloat()
                    ys[i] = base - (0.14f + norm * 0.72f) * chartH
                    val fNorm = ((hourly[i].feelsLikeC - minT) / spanT).toFloat()
                    val fy = base - (0.14f + fNorm * 0.72f) * chartH
                    if (i == 0) secondPath.moveTo(xs[i], fy) else secondPath.lineTo(xs[i], fy)
                }
                // Dashed feels-like curve
                linePaint.pathEffect = DashPathEffect(floatArrayOf(5f * d, 5f * d), 0f)
                linePaint.shader = null
                linePaint.strokeWidth = 1.4f * d
                linePaint.color = 0x669BA8A3
                canvas.drawPath(secondPath, linePaint)
                linePaint.pathEffect = null

                drawSmoothCurve(
                    canvas, xs, ys, base, top, left, right,
                    intArrayOf(p.green, p.gold, p.orange),
                    0x441E8A70, 0x051E8A70,
                )

                val maxIdx = hourly.indices.maxByOrNull { hourly[it].tempC } ?: 0
                val minIdx = hourly.indices.minByOrNull { hourly[it].tempC } ?: 0
                textPaint.textSize = 9.5f * d
                textPaint.isFakeBoldText = true
                if (abs(maxIdx - sel) >= 2) {
                    textPaint.color = p.orange
                    canvas.drawText(
                        WeatherMath.formatTempValue(hourly[maxIdx].tempC, tempUnit, numerals),
                        xs[maxIdx].coerceIn(left + 16f * d, right - 16f * d),
                        (ys[maxIdx] - 7f * d).coerceAtLeast(11f * d),
                        textPaint,
                    )
                }
                if (minIdx != maxIdx && abs(minIdx - sel) >= 2) {
                    textPaint.color = p.green
                    canvas.drawText(
                        WeatherMath.formatTempValue(hourly[minIdx].tempC, tempUnit, numerals),
                        xs[minIdx].coerceIn(left + 16f * d, right - 16f * d),
                        (ys[minIdx] + 13f * d).coerceAtMost(base - 4f * d),
                        textPaint,
                    )
                }
                selectedLabel = WeatherMath.formatTempValue(hourly[sel].tempC, tempUnit, numerals)
                accentColor = p.gold
            }

            HourlyChartMode.RAIN -> {
                val barW = ((right - left) / count.coerceAtLeast(1) * 0.62f).coerceIn(3f * d, 12f * d)
                for (i in 0 until count) {
                    val prob = hourly[i].precipProbPercent.coerceIn(0, 100)
                    val bh = (prob / 100f) * chartH * 0.86f
                    ys[i] = base - maxOf(bh, 2f * d)
                    barPaint.color = if (i == sel) p.blue else 0x887FA8E8.toInt()
                    rect.set(xs[i] - barW / 2f, ys[i], xs[i] + barW / 2f, base)
                    canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
                }
                selectedLabel = WeatherMath.formatNumerals("${hourly[sel].precipProbPercent}%", numerals)
                accentColor = p.blue
            }

            HourlyChartMode.WIND -> {
                val maxW = maxOf(hourly.maxOf { it.windGustsKmh }, hourly.maxOf { it.windSpeedKmh }, 15.0)
                secondPath.reset()
                for (i in 0 until count) {
                    val norm = (hourly[i].windSpeedKmh / maxW).toFloat().coerceIn(0f, 1f)
                    ys[i] = base - (0.08f + norm * 0.80f) * chartH
                    val gNorm = (hourly[i].windGustsKmh / maxW).toFloat().coerceIn(0f, 1f)
                    val gy = base - (0.08f + gNorm * 0.80f) * chartH
                    if (i == 0) secondPath.moveTo(xs[i], gy) else secondPath.lineTo(xs[i], gy)
                }
                linePaint.pathEffect = DashPathEffect(floatArrayOf(5f * d, 5f * d), 0f)
                linePaint.shader = null
                linePaint.strokeWidth = 1.4f * d
                linePaint.color = 0x77E2C25B
                canvas.drawPath(secondPath, linePaint)
                linePaint.pathEffect = null

                drawSmoothCurve(
                    canvas, xs, ys, base, top, left, right,
                    intArrayOf(p.green, p.gold),
                    0x3A1E8A70, 0x051E8A70,
                )
                selectedLabel = WeatherMath.formatWindValue(hourly[sel].windSpeedKmh, windUnit, numerals)
                accentColor = p.green
            }

            HourlyChartMode.UV -> {
                val maxUv = maxOf(hourly.maxOf { it.uvIndex }, 10.0)
                for (i in 0 until count) {
                    val norm = (hourly[i].uvIndex / maxUv).toFloat().coerceIn(0f, 1f)
                    ys[i] = base - (0.06f + norm * 0.82f) * chartH
                }
                drawSmoothCurve(
                    canvas, xs, ys, base, top, left, right,
                    intArrayOf(0xFF34C78A.toInt(), p.gold, p.orange, p.red),
                    0x44E7A15B, 0x05E7A15B,
                )
                selectedLabel = WeatherMath.formatNumerals(String.format(java.util.Locale.US, "%.1f", hourly[sel].uvIndex), numerals)
                accentColor = p.orange
            }

            HourlyChartMode.DUST -> {
                val vals = DoubleArray(count) { i -> dustForHour(i) }
                val maxD = maxOf(vals.maxOrNull() ?: 0.0, 180.0)
                // Dashed 150 µg/m³ alert reference line
                val refY = base - (0.06f + (150.0 / maxD).toFloat().coerceIn(0f, 1f) * 0.82f) * chartH
                markerPaint.pathEffect = dash
                markerPaint.strokeWidth = 1.1f * d
                markerPaint.color = 0x88EF7B7B.toInt()
                canvas.drawLine(left, refY, right, refY, markerPaint)
                markerPaint.pathEffect = null

                for (i in 0 until count) {
                    val norm = (vals[i] / maxD).toFloat().coerceIn(0f, 1f)
                    ys[i] = base - (0.06f + norm * 0.82f) * chartH
                }
                drawSmoothCurve(
                    canvas, xs, ys, base, top, left, right,
                    intArrayOf(p.gold, p.orange, p.red),
                    0x44E2C25B, 0x05E2C25B,
                )
                selectedLabel = WeatherMath.formatNumerals(vals[sel].roundToInt().toString(), numerals)
                accentColor = p.orange
            }
        }

        // Selected hour hairline + glowing dot
        val sx = xs[sel]
        val sy = ys[sel]
        markerPaint.color = (accentColor and 0x00FFFFFF) or 0x55000000
        markerPaint.strokeWidth = 1.2f * d
        canvas.drawLine(sx, top - 2f * d, sx, base, markerPaint)

        dotPaint.color = (accentColor and 0x00FFFFFF) or 0x44000000
        canvas.drawCircle(sx, sy, 9.5f * d, dotPaint)
        dotPaint.color = accentColor
        canvas.drawCircle(sx, sy, 4.8f * d, dotPaint)
        dotPaint.color = p.surface
        canvas.drawCircle(sx, sy, 2.0f * d, dotPaint)

        // Selected value label
        textPaint.color = p.ink
        textPaint.textSize = 11.5f * d
        textPaint.isFakeBoldText = true
        val clampedTextX = sx.coerceIn(left + 18f * d, right - 18f * d)
        canvas.drawText(selectedLabel, clampedTextX, (sy - 11f * d).coerceAtLeast(13f * d), textPaint)

        // Sparse x-axis time labels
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

    private fun drawSmoothCurve(
        canvas: Canvas,
        xs: FloatArray,
        ys: FloatArray,
        base: Float,
        top: Float,
        left: Float,
        right: Float,
        strokeColors: IntArray,
        fillTop: Int,
        fillBottom: Int,
    ) {
        val d = resources.displayMetrics.density
        val count = xs.size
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

        fillPaint.shader = LinearGradient(0f, top, 0f, base, intArrayOf(fillTop, fillBottom), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPath(fillPath, fillPaint)
        fillPaint.shader = null

        linePaint.strokeWidth = 2.8f * d
        val positions = if (strokeColors.size == 2) floatArrayOf(0f, 1f)
        else if (strokeColors.size == 3) floatArrayOf(0f, 0.55f, 1f)
        else floatArrayOf(0f, 0.35f, 0.68f, 1f)
        linePaint.shader = LinearGradient(left, 0f, right, 0f, strokeColors, positions, Shader.TileMode.CLAMP)
        canvas.drawPath(linePath, linePaint)
        linePaint.shader = null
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

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.1f * d
        paint.color = p.ring
        paint.pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)
        canvas.drawLine(cx - radius - 8f * d, horizonY, cx + radius + 8f * d, horizonY, paint)
        paint.pathEffect = null

        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = p.ring
        canvas.drawArc(rect, 180f, 180f, false, paint)

        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val prog = sunArc.progress.coerceIn(0f, 1f)
        if (prog > 0.01f) {
            paint.shader = LinearGradient(
                cx - radius, horizonY, cx + radius, horizonY,
                intArrayOf(p.green, p.gold, p.orange),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
            if (isRtl) canvas.drawArc(rect, 0f, -180f * prog, false, paint)
            else canvas.drawArc(rect, 180f, 180f * prog, false, paint)
            paint.shader = null
        }

        paint.style = Paint.Style.FILL
        paint.color = p.gold
        canvas.drawCircle(cx - radius, horizonY, 3f * d, paint)
        canvas.drawCircle(cx + radius, horizonY, 3f * d, paint)

        val angleRad = if (isRtl) prog * PI else PI - prog * PI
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

        paint.style = Paint.Style.FILL
        paint.color = 0x22E2C25B
        canvas.drawCircle(cx, cy, r + 3f * resources.displayMetrics.density, paint)

        paint.color = 0xFF23302C.toInt()
        canvas.drawCircle(cx, cy, r, paint)

        canvas.save()
        clipPath.reset()
        clipPath.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val litColor = 0xFFEDEBE4.toInt()
        val phase = moon.phase.coerceIn(0f, 1f)
        val cosTerm = cos(2.0 * PI * phase).toFloat()
        val terminatorRx = r * abs(cosTerm)

        if (phase > 0.02f && phase < 0.98f) {
            paint.color = litColor
            val halfRect = if (moon.isWaxing) {
                RectF(cx, cy - r, cx + r, cy + r)
            } else {
                RectF(cx - r, cy - r, cx, cy + r)
            }
            canvas.drawRect(halfRect, paint)

            ovalRect.set(cx - terminatorRx, cy - r, cx + terminatorRx, cy + r)
            paint.color = if (cosTerm < 0f) litColor else 0xFF23302C.toInt()
            canvas.drawOval(ovalRect, paint)
        }

        canvas.restore()

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * resources.displayMetrics.density
        paint.color = 0x66E2C25B
        canvas.drawCircle(cx, cy, r, paint)
    }
}
