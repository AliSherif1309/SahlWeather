package com.sahl.weather

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Smart Gulf Comfort & Dust Advisory computed from live Open-Meteo metrics.
 * severity: 0 = pleasant/emerald, 1 = caution/gold-blue, 2 = high/orange, 3 = severe/red.
 */
data class ComfortAdvisory(
    val titleKey: String,
    val bodyKey: String,
    val severity: Int,
    val iconKind: String, // "comfort", "dust", "heat", "uv", "rain", "humidity"
)

/**
 * Normalized sun progress state between today's sunrise and sunset.
 */
data class SunArcState(
    val progress: Float,         // strictly clamped 0f..1f
    val isDaylight: Boolean,
    val daylightMinutes: Int,
    val remainingMinutes: Int,
    val sunriseTime: String,
    val sunsetTime: String,
)

/**
 * Live astronomical moon phase calculated from Unix epoch millis.
 */
data class MoonPhaseInfo(
    val phase: Float,            // 0f..1f (0=new, 0.25=first quarter, 0.5=full, 0.75=last quarter)
    val illuminationPercent: Int, // 0..100
    val phaseKey: String,        // moon_new .. moon_waning_crescent
    val isWaxing: Boolean,
)

/**
 * Alert trigger evaluation result for optional high-dust / rain notifications.
 */
data class WeatherAlertTrigger(
    val shouldNotifyDust: Boolean,
    val shouldNotifyRain: Boolean,
    val peakPm10: Double,
    val peakRainProb: Int,
)

/**
 * Pure-JVM astronomy, comfort advisory, and notification trigger calculations.
 * Zero Android framework dependencies.
 */
object WeatherAstronomy {
    // Known new moon epoch: 2000-01-06T18:14:00Z (ms)
    private const val REF_NEW_MOON_MS = 947182440000L
    private const val SYNODIC_MONTH_DAYS = 29.53058867
    private const val MS_PER_DAY = 86_400_000.0

    const val ALERT_PM10_THRESHOLD = 150.0
    const val ALERT_RAIN_PROB_THRESHOLD = 60
    const val BRIEFING_HOUR = 7

    /**
     * Computes a concise, prioritized Gulf comfort & dust status from live weather data.
     */
    fun computeComfortAdvisory(
        feelsLikeC: Double,
        uvIndex: Double,
        humidityPercent: Int,
        pm10: Double? = null,
        dust: Double? = null,
        precipProbPercent: Int = 0,
    ): ComfortAdvisory {
        val p = pm10 ?: 0.0
        val d = dust ?: 0.0

        return when {
            p >= 250.0 || d >= 300.0 -> ComfortAdvisory(
                titleKey = "adv_severe_dust_title",
                bodyKey = "adv_severe_dust_body",
                severity = 3,
                iconKind = "dust",
            )
            p > ALERT_PM10_THRESHOLD || d >= 120.0 -> ComfortAdvisory(
                titleKey = "adv_high_dust_title",
                bodyKey = "adv_high_dust_body",
                severity = 2,
                iconKind = "dust",
            )
            feelsLikeC >= 43.0 -> ComfortAdvisory(
                titleKey = "adv_extreme_heat_title",
                bodyKey = "adv_extreme_heat_body",
                severity = 3,
                iconKind = "heat",
            )
            feelsLikeC >= 38.0 -> ComfortAdvisory(
                titleKey = "adv_high_heat_title",
                bodyKey = "adv_high_heat_body",
                severity = 2,
                iconKind = "heat",
            )
            uvIndex >= 10.0 -> ComfortAdvisory(
                titleKey = "adv_extreme_uv_title",
                bodyKey = "adv_extreme_uv_body",
                severity = 2,
                iconKind = "uv",
            )
            precipProbPercent > ALERT_RAIN_PROB_THRESHOLD -> ComfortAdvisory(
                titleKey = "adv_rain_title",
                bodyKey = "adv_rain_body",
                severity = 1,
                iconKind = "rain",
            )
            humidityPercent >= 70 && feelsLikeC >= 32.0 -> ComfortAdvisory(
                titleKey = "adv_humid_heat_title",
                bodyKey = "adv_humid_heat_body",
                severity = 1,
                iconKind = "humidity",
            )
            p >= 50.0 || d >= 40.0 -> ComfortAdvisory(
                titleKey = "adv_moderate_dust_title",
                bodyKey = "adv_moderate_dust_body",
                severity = 1,
                iconKind = "dust",
            )
            else -> ComfortAdvisory(
                titleKey = "adv_pleasant_title",
                bodyKey = "adv_pleasant_body",
                severity = 0,
                iconKind = "comfort",
            )
        }
    }

    /**
     * Parses minutes since midnight from an ISO timestamp like "2026-06-20T05:05" or "05:05".
     * Returns null if malformed.
     */
    fun parseMinutesOfDay(iso: String): Int? {
        val hhMm = WeatherMath.extractTimeHhMm(iso.trim())
        val parts = hhMm.split(":")
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].take(2).toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    /**
     * Computes clamped sun-arc progress (0f..1f) and daylight duration.
     */
    fun computeSunArc(
        sunriseIso: String,
        sunsetIso: String,
        currentTimeIso: String,
    ): SunArcState {
        val sr = parseMinutesOfDay(sunriseIso)
        val ss = parseMinutesOfDay(sunsetIso)
        val now = parseMinutesOfDay(currentTimeIso)

        val srLabel = if (sr != null) WeatherMath.extractTimeHhMm(sunriseIso) else "--:--"
        val ssLabel = if (ss != null) WeatherMath.extractTimeHhMm(sunsetIso) else "--:--"

        if (sr == null || ss == null || ss <= sr) {
            return SunArcState(
                progress = 0f,
                isDaylight = false,
                daylightMinutes = 0,
                remainingMinutes = 0,
                sunriseTime = srLabel,
                sunsetTime = ssLabel,
            )
        }

        val total = ss - sr
        if (now == null) {
            return SunArcState(0f, false, total, 0, srLabel, ssLabel)
        }

        val rawProgress = (now - sr).toFloat() / total.toFloat()
        val clamped = rawProgress.coerceIn(0f, 1f)
        val isDay = now in sr..ss
        val remaining = if (now < ss) (ss - now).coerceAtMost(total) else 0

        return SunArcState(
            progress = clamped,
            isDaylight = isDay,
            daylightMinutes = total,
            remainingMinutes = remaining,
            sunriseTime = srLabel,
            sunsetTime = ssLabel,
        )
    }

    /**
     * Formats duration in minutes to compact "Xh Ym" style.
     */
    fun formatDuration(minutes: Int, hourShort: String, minShort: String, style: NumeralStyle): String {
        val safe = minutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return WeatherMath.formatNumerals("${h}$hourShort ${m}$minShort", style)
    }

    /**
     * Computes current moon phase and illumination percentage from epoch milliseconds.
     */
    fun computeMoonPhase(epochMillis: Long): MoonPhaseInfo {
        val daysSinceRef = (epochMillis - REF_NEW_MOON_MS) / MS_PER_DAY
        val cycles = daysSinceRef / SYNODIC_MONTH_DAYS
        val rawPhase = cycles - floor(cycles)
        val phase = rawPhase.toFloat().coerceIn(0f, 1f)
        val illumination = (((1.0 - cos(2.0 * PI * phase)) / 2.0) * 100.0).roundToInt().coerceIn(0, 100)
        val key = when {
            phase < 0.0625f || phase >= 0.9375f -> "moon_new"
            phase < 0.1875f -> "moon_waxing_crescent"
            phase < 0.3125f -> "moon_first_quarter"
            phase < 0.4375f -> "moon_waxing_gibbous"
            phase < 0.5625f -> "moon_full"
            phase < 0.6875f -> "moon_waning_gibbous"
            phase < 0.8125f -> "moon_last_quarter"
            else -> "moon_waning_crescent"
        }
        return MoonPhaseInfo(
            phase = phase,
            illuminationPercent = illumination,
            phaseKey = key,
            isWaxing = phase < 0.5f,
        )
    }

    /**
     * Evaluates high-dust (PM10 > 150) and rain (> 60%) alert triggers with cooldown guard.
     */
    fun evaluateAlertTriggers(
        weather: CityWeather,
        nowMillis: Long,
        lastDustAlertMillis: Long,
        lastRainAlertMillis: Long,
        cooldownMillis: Long = 6L * 60L * 60L * 1000L,
    ): WeatherAlertTrigger {
        val pm10 = weather.airQuality?.pm10 ?: 0.0
        val next6h = weather.hourly.take(6)
        val peakRain = maxOf(
            next6h.maxOfOrNull { it.precipProbPercent } ?: 0,
            weather.daily.firstOrNull()?.precipProbPercent ?: 0,
        )
        val dustCooldownOk = lastDustAlertMillis <= 0L || (nowMillis - lastDustAlertMillis) >= cooldownMillis
        val rainCooldownOk = lastRainAlertMillis <= 0L || (nowMillis - lastRainAlertMillis) >= cooldownMillis

        return WeatherAlertTrigger(
            shouldNotifyDust = pm10 > ALERT_PM10_THRESHOLD && dustCooldownOk,
            shouldNotifyRain = peakRain > ALERT_RAIN_PROB_THRESHOLD && rainCooldownOk,
            peakPm10 = pm10,
            peakRainProb = peakRain,
        )
    }

    /**
     * Finds normalized 0..1 position of an ISO timestamp (e.g. sunrise/sunset) along an hourly list.
     * Returns null if outside the list's time window.
     */
    fun markerFractionInHourly(targetIso: String, hourly: List<HourlyForecast>): Float? {
        if (hourly.size < 2 || targetIso.isBlank()) return null
        val targetMin = parseMinutesOfDay(targetIso) ?: return null
        val targetHhMm = WeatherMath.extractTimeHhMm(targetIso)
        val targetDate = if (targetIso.length >= 10) targetIso.substring(0, 10) else ""

        for (i in 0 until hourly.lastIndex) {
            val h0 = hourly[i].timeIso
            val h1 = hourly[i + 1].timeIso
            val d0 = if (h0.length >= 10) h0.substring(0, 10) else ""
            if (targetDate.isNotEmpty() && d0.isNotEmpty() && d0 != targetDate) continue
            val m0 = parseMinutesOfDay(h0) ?: continue
            val m1raw = parseMinutesOfDay(h1) ?: continue
            val m1 = if (m1raw < m0) m1raw + 1440 else m1raw
            val adjTarget = if (targetMin < m0 && m1 >= 1440) targetMin + 1440 else targetMin
            if (adjTarget in m0..m1) {
                val frac = if (m1 == m0) 0f else (adjTarget - m0).toFloat() / (m1 - m0).toFloat()
                return (i + frac) / hourly.lastIndex.toFloat()
            }
        }
        // Check exact match with last hour
        val last = hourly.last().timeIso
        if (WeatherMath.extractTimeHhMm(last) == targetHhMm &&
            (targetDate.isEmpty() || last.startsWith(targetDate))
        ) {
            return 1f
        }
        return null
    }
}
