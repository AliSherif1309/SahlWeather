package com.sahl.weather

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.aly.typography.ArabicFonts
import java.util.Locale

/**
 * Pure platform Sahl UI kit for SahlWeather (zero AndroidX / Material, zero stock Switch/SeekBar/AlertDialog).
 * Matches the canonical classic SahlOS palette (#0F1715 / #18221F, Emerald #1E8A70, Gold #E2C25B micro-accents).
 */
object SahlUi {
    const val EMERALD_BG = 0xFF0F1715.toInt()
    const val EMERALD_SURFACE = 0xFF18221F.toInt()
    const val EMERALD_LIGHT = 0xFF1E8A70.toInt()
    const val EMERALD = 0xFF0B5D4B.toInt()
    const val GOLD = 0xFFE2C25B.toInt()

    const val PREFS = "sahl_weather_prefs"

    class Palette(val dark: Boolean) {
        val bg = if (dark) EMERALD_BG else 0xFFF7F5EE.toInt()
        val surface = if (dark) EMERALD_SURFACE else 0xFFFFFFFF.toInt()
        val surfaceAlt = if (dark) 0xFF1E2925.toInt() else 0xFFF9F7F2.toInt()
        val ink = if (dark) 0xFFEDEBE4.toInt() else 0xFF1B2A26.toInt()
        val muted = if (dark) 0xFF9BA8A3.toInt() else 0xFF5E6B66.toInt()
        val ring = if (dark) 0xFF2A3531.toInt() else 0xFFDDD8CC.toInt()
        val green = if (dark) EMERALD_LIGHT else EMERALD
        val emeraldDark = if (dark) 0xFF0A2A23.toInt() else 0xFF073D32.toInt()
        val greenSoft = if (dark) 0xFF16342A.toInt() else 0xFFE2F2EA.toInt()
        val gold = if (dark) GOLD else 0xFFD4AF37.toInt()
        val offTrack = if (dark) 0xFF2B3A35.toInt() else 0xFFD5DCD9.toInt()
        val goldSoft = if (dark) 0xFF3A3015.toInt() else 0xFFFFF4D6.toInt()
        val orange = if (dark) 0xFFE7A15B.toInt() else 0xFFB5621A.toInt()
        val blue = if (dark) 0xFF7FA8E8.toInt() else 0xFF3A6CB5.toInt()
        val red = if (dark) 0xFFEF7B7B.toInt() else 0xFFB23A3A.toInt()
        val redSoft = if (dark) 0xFF3A1D1D.toInt() else 0xFFF8E3E3.toInt()
    }

    class Action(
        val label: String,
        val primary: Boolean = false,
        val dismiss: Boolean = true,
        val danger: Boolean = false,
        val onClick: () -> Unit = {},
    )

    class Option(
        val label: String,
        val icon: Int = 0,
        val selected: Boolean = false,
        val tint: Int? = null,
        val onClick: () -> Unit,
    )

    // ------------------------------------------------------------------ preferences

    fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun langPref(c: Context): String = prefs(c).getString("lang", "system") ?: "system"
    fun setLangPref(c: Context, v: String) = prefs(c).edit().putString("lang", v).apply()

    fun themePref(c: Context): String = prefs(c).getString("theme", "dark") ?: "dark"
    fun setThemePref(c: Context, v: String) = prefs(c).edit().putString("theme", v).apply()

    fun tempUnit(c: Context): TempUnit =
        if (prefs(c).getString("temp_unit", "C") == "F") TempUnit.FAHRENHEIT else TempUnit.CELSIUS

    fun setTempUnit(c: Context, u: TempUnit) =
        prefs(c).edit().putString("temp_unit", if (u == TempUnit.FAHRENHEIT) "F" else "C").apply()

    fun windUnit(c: Context): WindUnit = when (prefs(c).getString("wind_unit", "KMH")) {
        "MS" -> WindUnit.MS
        "MPH" -> WindUnit.MPH
        else -> WindUnit.KMH
    }

    fun setWindUnit(c: Context, u: WindUnit) =
        prefs(c).edit().putString("wind_unit", u.name).apply()

    fun pressureUnit(c: Context): PressureUnit =
        if (prefs(c).getString("pressure_unit", "HPA") == "INHG") PressureUnit.INHG else PressureUnit.HPA

    fun setPressureUnit(c: Context, u: PressureUnit) =
        prefs(c).edit().putString("pressure_unit", u.name).apply()

    fun numeralStyle(c: Context): NumeralStyle {
        val stored = prefs(c).getString("numerals", null)
        return when (stored) {
            "ARABIC_INDIC" -> NumeralStyle.ARABIC_INDIC
            "WESTERN" -> NumeralStyle.WESTERN
            else -> if (isArabic(c)) NumeralStyle.ARABIC_INDIC else NumeralStyle.WESTERN
        }
    }

    fun setNumeralStyle(c: Context, style: NumeralStyle) =
        prefs(c).edit().putString("numerals", style.name).apply()

    fun morningBriefingEnabled(c: Context): Boolean = prefs(c).getBoolean("notif_briefing", false)
    fun setMorningBriefingEnabled(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("notif_briefing", enabled).apply()

    fun briefingHour(c: Context): Int = prefs(c).getInt("briefing_hour", WeatherAstronomy.BRIEFING_HOUR)
    fun setBriefingHour(c: Context, hour: Int) =
        prefs(c).edit().putInt("briefing_hour", hour.coerceIn(5, 11)).apply()

    fun briefingMinute(c: Context): Int = prefs(c).getInt("briefing_minute", 0).coerceIn(0, 59)
    fun setBriefingMinute(c: Context, minute: Int) =
        prefs(c).edit().putInt("briefing_minute", minute.coerceIn(0, 59)).apply()

    fun eveningPreviewEnabled(c: Context): Boolean = prefs(c).getBoolean("notif_evening", false)
    fun setEveningPreviewEnabled(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("notif_evening", enabled).apply()

    fun eveningHour(c: Context): Int = prefs(c).getInt("evening_hour", 20).coerceIn(18, 22)
    fun setEveningHour(c: Context, hour: Int) =
        prefs(c).edit().putInt("evening_hour", hour.coerceIn(18, 22)).apply()

    fun eveningMinute(c: Context): Int = prefs(c).getInt("evening_minute", 0).coerceIn(0, 59)
    fun setEveningMinute(c: Context, minute: Int) =
        prefs(c).edit().putInt("evening_minute", minute.coerceIn(0, 59)).apply()

    fun weatherAlertsEnabled(c: Context): Boolean = prefs(c).getBoolean("notif_alerts", false)
    fun setWeatherAlertsEnabled(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("notif_alerts", enabled).apply()

    fun alertIntervalHours(c: Context): Int {
        val v = prefs(c).getInt("alert_interval_hours", 2)
        return if (v in setOf(1, 2, 3, 6)) v else 2
    }

    fun setAlertIntervalHours(c: Context, hours: Int) {
        val safe = if (hours in setOf(1, 2, 3, 6)) hours else 2
        prefs(c).edit().putInt("alert_interval_hours", safe).apply()
    }

    fun quietHoursEnabled(c: Context): Boolean = prefs(c).getBoolean("quiet_hours_enabled", true)
    fun setQuietHoursEnabled(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("quiet_hours_enabled", enabled).apply()

    fun monitorAllCities(c: Context): Boolean = prefs(c).getBoolean("monitor_all_cities", false)
    fun setMonitorAllCities(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("monitor_all_cities", enabled).apply()

    fun ongoingWeatherNotifEnabled(c: Context): Boolean = prefs(c).getBoolean("ongoing_weather_notif", false)
    fun setOngoingWeatherNotifEnabled(c: Context, enabled: Boolean) =
        prefs(c).edit().putBoolean("ongoing_weather_notif", enabled).apply()

    // Delivery telemetry & mute state
    fun lastBgSyncMillis(c: Context): Long = prefs(c).getLong("last_bg_sync_ms", 0L)
    fun setLastBgSyncMillis(c: Context, ms: Long) = prefs(c).edit().putLong("last_bg_sync_ms", ms).apply()

    fun lastBgSyncStatus(c: Context): String = prefs(c).getString("last_bg_sync_status", "") ?: ""
    fun setLastBgSyncStatus(c: Context, status: String) =
        prefs(c).edit().putString("last_bg_sync_status", status).apply()

    fun lastBriefingDate(c: Context): String? = prefs(c).getString("last_briefing_date", null)
    fun setLastBriefingDate(c: Context, dateIso: String) =
        prefs(c).edit().putString("last_briefing_date", dateIso).apply()

    fun lastEveningDate(c: Context): String? = prefs(c).getString("last_evening_date", null)
    fun setLastEveningDate(c: Context, dateIso: String) =
        prefs(c).edit().putString("last_evening_date", dateIso).apply()

    fun nextBriefingMillis(c: Context): Long = prefs(c).getLong("next_briefing_ms", 0L)
    fun setNextBriefingMillis(c: Context, ms: Long) = prefs(c).edit().putLong("next_briefing_ms", ms).apply()

    fun nextEveningMillis(c: Context): Long = prefs(c).getLong("next_evening_ms", 0L)
    fun setNextEveningMillis(c: Context, ms: Long) = prefs(c).edit().putLong("next_evening_ms", ms).apply()

    fun nextAlertCheckMillis(c: Context): Long = prefs(c).getLong("next_alert_check_ms", 0L)
    fun setNextAlertCheckMillis(c: Context, ms: Long) = prefs(c).edit().putLong("next_alert_check_ms", ms).apply()

    fun mutedAlertUntil(c: Context, type: String): Long = prefs(c).getLong("muted_until_$type", 0L)
    fun setMutedAlertUntil(c: Context, type: String, untilMs: Long) =
        prefs(c).edit().putLong("muted_until_$type", untilMs).apply()

    fun localize(base: Context): Context {
        val lang = langPref(base)
        if (lang == "system") return base
        val cfg = Configuration(base.resources.configuration)
        val locale = Locale(lang)
        cfg.setLocale(locale)
        cfg.setLayoutDirection(locale)
        return base.createConfigurationContext(cfg)
    }

    fun isArabic(ctx: Context): Boolean = ctx.resources.configuration.locales[0].language == "ar"

    fun isDark(ctx: Context): Boolean = when (themePref(ctx)) {
        "dark" -> true
        "light" -> false
        else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun palette(ctx: Context) = Palette(isDark(ctx))

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    // ------------------------------------------------------------------ typography & insets

    fun applyFont(root: View) { runCatching { ArabicFonts.watchRoot(root) } }
    fun applyFont(window: Window?) { runCatching { ArabicFonts.watch(window) } }

    fun edgeToEdge(a: Activity) {
        val w = a.window
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        @Suppress("DEPRECATION")
        run {
            w.statusBarColor = Color.TRANSPARENT
            w.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= 28) {
            w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            w.isNavigationBarContrastEnforced = false
        }
    }

    fun applySystemBarAppearance(a: Activity, p: Palette) {
        val light = !p.dark
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            a.window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            @Suppress("DEPRECATION")
            run {
                var f = a.window.decorView.systemUiVisibility
                val bits = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                f = if (light) f or bits else f and bits.inv()
                a.window.decorView.systemUiVisibility = f
            }
        }
    }

    fun applyInsets(view: View) {
        val l = view.paddingLeft; val t = view.paddingTop; val r = view.paddingRight; val b = view.paddingBottom
        view.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.navigationBars()
                )
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(l + bars.left, t + bars.top, r + bars.right, b + maxOf(bars.bottom, ime.bottom))
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    l + insets.systemWindowInsetLeft,
                    t + insets.systemWindowInsetTop,
                    r + insets.systemWindowInsetRight,
                    b + insets.systemWindowInsetBottom,
                )
            }
            insets
        }
        view.requestApplyInsets()
    }

    // ------------------------------------------------------------------ drawables & builders

    fun shape(fill: Int, radiusPx: Int, strokePx: Int = 0, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusPx.toFloat()
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    fun oval(fill: Int, strokePx: Int = 0, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    fun ripple(content: Drawable?, color: Int, radiusPx: Int): Drawable {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radiusPx.toFloat() }
        val rc = Color.argb(46, Color.red(color), Color.green(color), Color.blue(color))
        return RippleDrawable(ColorStateList.valueOf(rc), content, mask)
    }

    fun label(
        ctx: Context,
        text: CharSequence,
        p: Palette,
        sizeSp: Float = 14f,
        bold: Boolean = false,
        color: Int = p.ink,
    ) = TextView(ctx).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }

    fun icon(ctx: Context, res: Int, tint: Int? = null, sizeDp: Int = 24) = ImageView(ctx).apply {
        setImageResource(res)
        if (tint != null) imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun iconButton(ctx: Context, res: Int, desc: String, p: Palette, tint: Int = p.ink, sizeDp: Int = 42, onClick: () -> Unit) =
        ImageView(ctx).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(tint)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = desc
            background = ripple(null, p.green, dp(ctx, sizeDp / 2))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        }

    fun pillButton(
        ctx: Context,
        text: String,
        primary: Boolean,
        p: Palette,
        danger: Boolean = false,
        onClick: () -> Unit,
    ): TextView {
        val r = dp(ctx, 22)
        val fg = when {
            primary -> Color.WHITE
            danger -> p.red
            else -> p.green
        }
        val fill = when {
            danger && primary -> p.red
            primary -> p.green
            else -> Color.TRANSPARENT
        }
        return TextView(ctx).apply {
            this.text = text
            textSize = 14.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(fg)
            minHeight = dp(ctx, 44)
            setPadding(dp(ctx, 18), dp(ctx, 10), dp(ctx, 18), dp(ctx, 10))
            background = ripple(
                if (primary) shape(fill, r) else shape(Color.TRANSPARENT, r, dp(ctx, 1), if (danger) p.red else p.ring),
                fg, r,
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    fun field(ctx: Context, hint: String, p: Palette) = EditText(ctx).apply {
        this.hint = hint
        setHintTextColor(p.muted)
        setTextColor(p.ink)
        textSize = 15f
        background = shape(p.surfaceAlt, dp(ctx, 14), dp(ctx, 1), p.ring)
        setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        isSingleLine = true
    }

    fun card(ctx: Context, p: Palette, padDp: Int = 16, goldStroke: Boolean = false) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val strokeColor = if (goldStroke) Color.argb(72, Color.red(p.gold), Color.green(p.gold), Color.blue(p.gold)) else p.ring
        background = shape(p.surface, dp(ctx, 20), dp(ctx, 1), strokeColor)
        setPadding(dp(ctx, padDp), dp(ctx, padDp), dp(ctx, padDp), dp(ctx, padDp))
    }

    fun lp(
        w: Int = MATCH_PARENT,
        h: Int = WRAP_CONTENT,
        weight: Float = 0f,
        top: Int = 0,
        bottom: Int = 0,
        start: Int = 0,
        end: Int = 0,
    ) = LinearLayout.LayoutParams(w, h, weight).apply {
        topMargin = top; bottomMargin = bottom; marginStart = start; marginEnd = end
    }

    // ------------------------------------------------------------------ weather drawable & text helpers

    fun weatherIconRes(kind: WeatherIconKind, isDay: Boolean): Int = when (kind) {
        WeatherIconKind.CLEAR -> if (isDay) R.drawable.ic_wx_sun else R.drawable.ic_wx_moon
        WeatherIconKind.PARTLY_CLOUDY -> if (isDay) R.drawable.ic_wx_partly_cloudy_day else R.drawable.ic_wx_partly_cloudy_night
        WeatherIconKind.CLOUDY -> R.drawable.ic_wx_cloud
        WeatherIconKind.FOG -> R.drawable.ic_wx_fog
        WeatherIconKind.RAIN -> R.drawable.ic_wx_rain
        WeatherIconKind.STORM -> R.drawable.ic_wx_storm
        WeatherIconKind.SNOW -> R.drawable.ic_wx_snow
        WeatherIconKind.DUST -> R.drawable.ic_wx_dust
    }

    fun weatherLabel(ctx: Context, key: String): String = when (key) {
        "wx_clear" -> ctx.getString(R.string.wx_clear)
        "wx_mainly_clear" -> ctx.getString(R.string.wx_mainly_clear)
        "wx_partly_cloudy" -> ctx.getString(R.string.wx_partly_cloudy)
        "wx_overcast" -> ctx.getString(R.string.wx_overcast)
        "wx_fog" -> ctx.getString(R.string.wx_fog)
        "wx_drizzle" -> ctx.getString(R.string.wx_drizzle)
        "wx_rain_light" -> ctx.getString(R.string.wx_rain_light)
        "wx_rain" -> ctx.getString(R.string.wx_rain)
        "wx_rain_heavy" -> ctx.getString(R.string.wx_rain_heavy)
        "wx_snow" -> ctx.getString(R.string.wx_snow)
        "wx_showers" -> ctx.getString(R.string.wx_showers)
        "wx_storm" -> ctx.getString(R.string.wx_storm)
        "wx_dust" -> ctx.getString(R.string.wx_dust)
        else -> ctx.getString(R.string.wx_unknown)
    }

    fun compassLabel(ctx: Context, deg: Int): String = when (WeatherMath.compassIndex(deg)) {
        0 -> ctx.getString(R.string.dir_n)
        1 -> ctx.getString(R.string.dir_ne)
        2 -> ctx.getString(R.string.dir_e)
        3 -> ctx.getString(R.string.dir_se)
        4 -> ctx.getString(R.string.dir_s)
        5 -> ctx.getString(R.string.dir_sw)
        6 -> ctx.getString(R.string.dir_w)
        else -> ctx.getString(R.string.dir_nw)
    }

    fun aqiLabel(ctx: Context, tierKey: String): String = when (tierKey) {
        "aqi_good" -> ctx.getString(R.string.aqi_good)
        "aqi_fair" -> ctx.getString(R.string.aqi_fair)
        "aqi_moderate" -> ctx.getString(R.string.aqi_moderate)
        "aqi_poor" -> ctx.getString(R.string.aqi_poor)
        "aqi_very_poor" -> ctx.getString(R.string.aqi_very_poor)
        else -> ctx.getString(R.string.aqi_hazardous)
    }

    fun aqiColor(p: Palette, tierKey: String): Int = when (tierKey) {
        "aqi_good" -> 0xFF34C78A.toInt()
        "aqi_fair" -> p.gold
        "aqi_moderate" -> 0xFFE8B44B.toInt()
        "aqi_poor" -> p.orange
        "aqi_very_poor" -> p.red
        else -> 0xFFD94A5A.toInt()
    }

    fun dustAdvisory(ctx: Context, risk: Int): String = when (risk) {
        3 -> ctx.getString(R.string.dust_advisory_severe)
        2 -> ctx.getString(R.string.dust_advisory_high)
        1 -> ctx.getString(R.string.dust_advisory_moderate)
        else -> ctx.getString(R.string.dust_advisory_low)
    }

    fun uvLabel(ctx: Context, uv: Double): String = when (WeatherMath.uvLevelKey(uv)) {
        "uv_low" -> ctx.getString(R.string.uv_low)
        "uv_moderate" -> ctx.getString(R.string.uv_moderate)
        "uv_high" -> ctx.getString(R.string.uv_high)
        "uv_very_high" -> ctx.getString(R.string.uv_very_high)
        else -> ctx.getString(R.string.uv_extreme)
    }

    fun dewPointComfortLabel(ctx: Context, dpC: Double): String = when (WeatherMath.dewPointComfortKey(dpC)) {
        "dp_dry" -> ctx.getString(R.string.dp_dry)
        "dp_comfortable" -> ctx.getString(R.string.dp_comfortable)
        "dp_pleasant" -> ctx.getString(R.string.dp_pleasant)
        "dp_sticky" -> ctx.getString(R.string.dp_sticky)
        "dp_muggy" -> ctx.getString(R.string.dp_muggy)
        else -> ctx.getString(R.string.dp_oppressive)
    }

    fun beaufortLabel(ctx: Context, windKmh: Double): String = when (WeatherMath.beaufortKey(windKmh)) {
        "wind_calm" -> ctx.getString(R.string.wind_calm)
        "wind_light" -> ctx.getString(R.string.wind_light)
        "wind_moderate" -> ctx.getString(R.string.wind_moderate)
        "wind_fresh" -> ctx.getString(R.string.wind_fresh)
        "wind_strong" -> ctx.getString(R.string.wind_strong)
        else -> ctx.getString(R.string.wind_gale)
    }

    fun visibilityStatusLabel(ctx: Context, meters: Double): String = when (WeatherMath.visibilityStatusKey(meters)) {
        "vis_excellent" -> ctx.getString(R.string.vis_excellent)
        "vis_good" -> ctx.getString(R.string.vis_good)
        "vis_hazy" -> ctx.getString(R.string.vis_hazy)
        else -> ctx.getString(R.string.vis_poor)
    }

    fun pressureTrendLabel(ctx: Context, trend: PressureTrend): String = when (trend) {
        PressureTrend.RISING -> "↑ ${ctx.getString(R.string.pressure_rising)}"
        PressureTrend.FALLING -> "↓ ${ctx.getString(R.string.pressure_falling)}"
        PressureTrend.STEADY -> "→ ${ctx.getString(R.string.pressure_steady)}"
    }

    fun activityTitle(ctx: Context, kind: String): String = when (kind) {
        "exercise" -> ctx.getString(R.string.act_exercise)
        "driving" -> ctx.getString(R.string.act_driving)
        "car_wash" -> ctx.getString(R.string.act_car_wash)
        else -> ctx.getString(R.string.act_stargazing)
    }

    fun activityReason(ctx: Context, key: String): String = when (key) {
        "act_reason_heat" -> ctx.getString(R.string.act_reason_heat)
        "act_reason_rain" -> ctx.getString(R.string.act_reason_rain)
        "act_reason_dust" -> ctx.getString(R.string.act_reason_dust)
        "act_reason_uv" -> ctx.getString(R.string.act_reason_uv)
        "act_reason_vis" -> ctx.getString(R.string.act_reason_vis)
        "act_reason_wind" -> ctx.getString(R.string.act_reason_wind)
        "act_reason_clear_road" -> ctx.getString(R.string.act_reason_clear_road)
        "act_reason_stay_clean" -> ctx.getString(R.string.act_reason_stay_clean)
        "act_reason_clouds" -> ctx.getString(R.string.act_reason_clouds)
        "act_reason_bright_moon" -> ctx.getString(R.string.act_reason_bright_moon)
        "act_reason_clear_sky" -> ctx.getString(R.string.act_reason_clear_sky)
        else -> ctx.getString(R.string.act_reason_ideal)
    }

    fun chartModeLabel(ctx: Context, mode: HourlyChartMode): String = when (mode) {
        HourlyChartMode.TEMP -> ctx.getString(R.string.mode_temp)
        HourlyChartMode.RAIN -> ctx.getString(R.string.mode_rain)
        HourlyChartMode.WIND -> ctx.getString(R.string.mode_wind)
        HourlyChartMode.UV -> ctx.getString(R.string.mode_uv)
        HourlyChartMode.DUST -> ctx.getString(R.string.mode_dust)
    }

    fun advisoryTitle(ctx: Context, key: String): String = when (key) {
        "adv_severe_dust_title" -> ctx.getString(R.string.adv_severe_dust_title)
        "adv_high_dust_title" -> ctx.getString(R.string.adv_high_dust_title)
        "adv_extreme_heat_title" -> ctx.getString(R.string.adv_extreme_heat_title)
        "adv_high_heat_title" -> ctx.getString(R.string.adv_high_heat_title)
        "adv_extreme_uv_title" -> ctx.getString(R.string.adv_extreme_uv_title)
        "adv_rain_title" -> ctx.getString(R.string.adv_rain_title)
        "adv_humid_heat_title" -> ctx.getString(R.string.adv_humid_heat_title)
        "adv_moderate_dust_title" -> ctx.getString(R.string.adv_moderate_dust_title)
        else -> ctx.getString(R.string.adv_pleasant_title)
    }

    fun advisoryBody(ctx: Context, key: String): String = when (key) {
        "adv_severe_dust_body" -> ctx.getString(R.string.adv_severe_dust_body)
        "adv_high_dust_body" -> ctx.getString(R.string.adv_high_dust_body)
        "adv_extreme_heat_body" -> ctx.getString(R.string.adv_extreme_heat_body)
        "adv_high_heat_body" -> ctx.getString(R.string.adv_high_heat_body)
        "adv_extreme_uv_body" -> ctx.getString(R.string.adv_extreme_uv_body)
        "adv_rain_body" -> ctx.getString(R.string.adv_rain_body)
        "adv_humid_heat_body" -> ctx.getString(R.string.adv_humid_heat_body)
        "adv_moderate_dust_body" -> ctx.getString(R.string.adv_moderate_dust_body)
        else -> ctx.getString(R.string.adv_pleasant_body)
    }

    fun advisoryColor(p: Palette, severity: Int): Int = when (severity) {
        3 -> p.red
        2 -> p.orange
        1 -> p.gold
        else -> p.green
    }

    fun advisorySoftBg(p: Palette, severity: Int): Int = when (severity) {
        3 -> p.redSoft
        2 -> if (p.dark) 0xFF332215.toInt() else 0xFFFFEFE0.toInt()
        1 -> p.goldSoft
        else -> p.greenSoft
    }

    fun advisoryIconRes(iconKind: String): Int = when (iconKind) {
        "dust" -> R.drawable.ic_wx_dust
        "heat" -> R.drawable.ic_temp
        "uv" -> R.drawable.ic_uv
        "rain" -> R.drawable.ic_wx_rain
        "humidity" -> R.drawable.ic_humidity
        else -> R.drawable.ic_check
    }

    fun moonPhaseLabel(ctx: Context, key: String): String = when (key) {
        "moon_new" -> ctx.getString(R.string.moon_new)
        "moon_waxing_crescent" -> ctx.getString(R.string.moon_waxing_crescent)
        "moon_first_quarter" -> ctx.getString(R.string.moon_first_quarter)
        "moon_waxing_gibbous" -> ctx.getString(R.string.moon_waxing_gibbous)
        "moon_full" -> ctx.getString(R.string.moon_full)
        "moon_waning_gibbous" -> ctx.getString(R.string.moon_waning_gibbous)
        "moon_last_quarter" -> ctx.getString(R.string.moon_last_quarter)
        else -> ctx.getString(R.string.moon_waning_crescent)
    }

    // ------------------------------------------------------------------ dialogs & bottom sheets

    private class MaxHeightScrollView(ctx: Context, private val maxPx: Int) : ScrollView(ctx) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST))
        }
    }

    private fun baseDialog(activity: Activity): Dialog = Dialog(activity).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setBackgroundDrawable(shape(Color.TRANSPARENT, 0))
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    private fun show(dialog: Dialog, root: View, activity: Activity, bottom: Boolean) {
        root.layoutDirection = if (isArabic(activity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        dialog.setContentView(root)
        dialog.window?.apply {
            val dm = activity.resources.displayMetrics
            val w = if (bottom) MATCH_PARENT else minOf((dm.widthPixels * 0.92f).toInt(), dp(activity, 460))
            setLayout(w, WRAP_CONTENT)
            setGravity(if (bottom) Gravity.BOTTOM else Gravity.CENTER)
        }
        applyFont(dialog.window)
        if (!activity.isFinishing && !activity.isDestroyed) dialog.show()
    }

    private fun actionsRow(ctx: Context, dialog: Dialog, actions: List<Action>, p: Palette): View {
        val stack = actions.size > 2
        val row = LinearLayout(ctx).apply { orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
        actions.forEachIndexed { i, a ->
            val b = pillButton(ctx, a.label, a.primary, p, a.danger) {
                if (a.dismiss) dialog.dismiss()
                a.onClick()
            }
            row.addView(
                b,
                if (stack) lp(top = if (i > 0) dp(ctx, 8) else 0)
                else lp(0, WRAP_CONTENT, 1f, start = if (i > 0) dp(ctx, 8) else 0),
            )
        }
        return row
    }

    fun dialog(
        activity: Activity,
        title: String,
        message: CharSequence? = null,
        content: View? = null,
        actions: List<Action> = listOf(Action(activity.getString(R.string.ok), primary = true)),
    ): Dialog {
        val p = palette(activity)
        val dialog = baseDialog(activity)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 20), dp(activity, 20), dp(activity, 16))
            background = shape(p.surface, dp(activity, 24), dp(activity, 1), p.ring)
        }
        card.addView(label(activity, title, p, 19f, bold = true))
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (!message.isNullOrEmpty()) {
            body.addView(label(activity, message, p, 14.5f, color = p.muted).apply { setPadding(0, dp(activity, 10), 0, 0) })
        }
        if (content != null) body.addView(content, lp(top = dp(activity, 12)))
        val maxH = (activity.resources.displayMetrics.heightPixels * 0.62f).toInt()
        card.addView(MaxHeightScrollView(activity, maxH).apply { addView(body) }, lp())
        if (actions.isNotEmpty()) card.addView(actionsRow(activity, dialog, actions, p), lp(top = dp(activity, 18)))
        show(dialog, card, activity, false)
        return dialog
    }

    fun bottomSheet(
        activity: Activity,
        title: String,
        content: View,
        actions: List<Action> = emptyList(),
    ): Dialog {
        val p = palette(activity)
        val dialog = baseDialog(activity)
        val top = dp(activity, 26).toFloat()
        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 18), dp(activity, 10), dp(activity, 18), dp(activity, 16))
            background = GradientDrawable().apply {
                setColor(p.surface)
                cornerRadii = floatArrayOf(top, top, top, top, 0f, 0f, 0f, 0f)
                setStroke(dp(activity, 1), p.ring)
            }
        }
        sheet.addView(
            View(activity).apply { background = shape(p.ring, dp(activity, 3)) },
            LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 5)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(activity, 10)
            },
        )
        sheet.addView(label(activity, title, p, 18f, bold = true, color = p.ink).apply {
            setPadding(dp(activity, 4), 0, dp(activity, 4), dp(activity, 8))
        })
        val maxH = (activity.resources.displayMetrics.heightPixels * 0.78f).toInt()
        sheet.addView(MaxHeightScrollView(activity, maxH).apply { addView(content) }, lp())
        if (actions.isNotEmpty()) sheet.addView(actionsRow(activity, dialog, actions, p), lp(top = dp(activity, 12)))
        val base = dp(activity, 16)
        sheet.setOnApplyWindowInsetsListener { v, insets ->
            val b = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, base + b)
            insets
        }
        show(dialog, sheet, activity, true)
        return dialog
    }

    fun sheetRow(
        ctx: Context,
        p: Palette,
        text: String,
        iconRes: Int,
        trailing: String? = null,
        selected: Boolean? = null,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(ctx, 50)
        setPadding(dp(ctx, 10), dp(ctx, 6), dp(ctx, 10), dp(ctx, 6))
        background = ripple(if (selected == true) shape(p.greenSoft, dp(ctx, 14)) else null, p.green, dp(ctx, 14))
        if (iconRes != 0) addView(icon(ctx, iconRes, if (selected == true) p.green else p.muted).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 14)
        })
        addView(label(ctx, text, p, 15f, bold = selected == true), lp(0, WRAP_CONTENT, 1f))
        if (trailing != null) addView(label(ctx, trailing, p, 13f, color = p.muted))
        if (selected != null) addView(
            icon(ctx, if (selected) R.drawable.ic_radio_on else R.drawable.ic_radio_off, if (selected) p.green else p.muted, 20).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = dp(ctx, 10)
            },
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    /**
     * Toggle row that updates its thumb/track visually IN PLACE without dismissing/recreating the dialog.
     */
    fun toggleRowInPlace(
        ctx: Context,
        p: Palette,
        text: String,
        iconRes: Int,
        initialChecked: Boolean,
        onToggle: (Boolean) -> Unit,
    ): LinearLayout {
        var checked = initialChecked
        val thumbSize = dp(ctx, 18)
        val strokePx = (1.5f * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val thumbView = View(ctx).apply { background = oval(Color.WHITE) }
        val track = FrameLayout(ctx)

        fun applyToggleVisual() {
            track.background = shape(
                if (checked) p.green else p.offTrack,
                dp(ctx, 14),
                if (checked) strokePx else 0,
                if (checked) p.gold else Color.TRANSPARENT,
            )
            thumbView.layoutParams = FrameLayout.LayoutParams(
                thumbSize,
                thumbSize,
                Gravity.CENTER_VERTICAL or (if (checked) Gravity.END else Gravity.START),
            ).apply {
                marginStart = dp(ctx, 3)
                marginEnd = dp(ctx, 3)
            }
        }

        track.addView(thumbView)
        applyToggleVisual()

        return sheetRow(ctx, p, text, iconRes) {
            checked = !checked
            applyToggleVisual()
            onToggle(checked)
        }.apply {
            addView(track, lp(dp(ctx, 44), dp(ctx, 26), start = dp(ctx, 10)))
        }
    }

    fun optionsSheet(activity: Activity, title: String, options: List<Option>): Dialog {
        val p = palette(activity)
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        lateinit var d: Dialog
        options.forEach { o ->
            col.addView(sheetRow(activity, p, o.label, o.icon, selected = o.selected) { d.dismiss(); o.onClick() })
        }
        d = bottomSheet(activity, title, col)
        return d
    }
}
