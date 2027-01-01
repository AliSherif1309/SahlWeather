package com.sahl.weather

import java.util.Locale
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

enum class ActivityRating { GOOD, FAIR, POOR }

data class ActivityOutlook(
    val kind: String, // "exercise", "driving", "car_wash", "stargazing"
    val rating: ActivityRating,
    val reasonKey: String,
)

data class BestWindow(
    val startIso: String,
    val endIso: String,
    val score: Int,
)

data class DustPeakInfo(
    val timeIso: String,
    val peakDust: Double,
    val peakPm10: Double,
    val isElevated: Boolean,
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
    val solarNoonTime: String = "--:--",
    val goldenHourTime: String = "--:--",
    val firstLightTime: String = "--:--",
    val lastLightTime: String = "--:--",
)

/**
 * Live astronomical moon phase calculated from Unix epoch millis.
 */
data class MoonPhaseInfo(
    val phase: Float,            // 0f..1f (0=new, 0.25=first quarter, 0.5=full, 0.75=last quarter)
    val illuminationPercent: Int, // 0..100
    val phaseKey: String,        // moon_new .. moon_waning_crescent
    val isWaxing: Boolean,
    val lunarAgeDays: Double = 0.0,
    val daysToFullMoon: Int = 0,
    val daysToNewMoon: Int = 0,
)

/**
 * Alert trigger evaluation result for optional high-dust / rain / extreme heat notifications.
 */
data class WeatherAlertTrigger(
    val shouldNotifyDust: Boolean,
    val shouldNotifyRain: Boolean,
    val peakPm10: Double,
    val peakRainProb: Int,
    val shouldNotifyHeat: Boolean = false,
    val peakFeelsLikeC: Double = 0.0,
)

/**
 * Pure-JVM astronomy, comfort advisory, activity advisor, dust peak, and alert calculations.
 * Zero Android framework dependencies.
 */
object WeatherAstronomy {
    // Known new moon epoch: 2000-01-06T18:14:00Z (ms)
    private const val REF_NEW_MOON_MS = 947182440000L
    private const val SYNODIC_MONTH_DAYS = 29.53058867
    private const val MS_PER_DAY = 86_400_000.0

    const val ALERT_PM10_THRESHOLD = 150.0
    const val ALERT_RAIN_PROB_THRESHOLD = 60
    const val ALERT_HEAT_FEELS_THRESHOLD = 44.0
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
     * Scores each hour in the next 24h and returns the best contiguous 3-hour outdoor window.
     */
    fun computeBestOutdoorWindow(
        hourly: List<HourlyForecast>,
        aqiHourly: List<HourlyAirQuality> = emptyList(),
    ): BestWindow? {
        if (hourly.size < 3) return null
        val aqiByPrefix = HashMap<String, HourlyAirQuality>(aqiHourly.size)
        for (a in aqiHourly) {
            if (a.timeIso.length >= 13) aqiByPrefix[a.timeIso.substring(0, 13)] = a
        }
        val scores = IntArray(hourly.size) { i ->
            val h = hourly[i]
            var s = 100
            if (h.feelsLikeC > 37.0) s -= ((h.feelsLikeC - 37.0) * 6.0).roundToInt()
            if (h.feelsLikeC < 8.0) s -= ((8.0 - h.feelsLikeC) * 4.5).roundToInt()
            if (h.uvIndex > 8.0) s -= ((h.uvIndex - 8.0) * 7.0).roundToInt()
            if (h.precipProbPercent > 40) s -= (h.precipProbPercent - 40)
            if (h.windSpeedKmh > 35.0) s -= ((h.windSpeedKmh - 35.0) * 1.5).roundToInt()
            val aq = if (h.timeIso.length >= 13) aqiByPrefix[h.timeIso.substring(0, 13)] else null
            if (aq != null) {
                val d = aq.dust ?: 0.0
                val p = aq.pm10 ?: 0.0
                if (d > 100.0) s -= 28
                if (p > 120.0) s -= 24
            }
            s.coerceIn(0, 100)
        }
        var bestStart = 0
        var bestAvg = -1
        for (i in 0..hourly.size - 3) {
            val avg = (scores[i] + scores[i + 1] + scores[i + 2]) / 3
            if (avg > bestAvg) {
                bestAvg = avg
                bestStart = i
            }
        }
        return BestWindow(
            startIso = hourly[bestStart].timeIso,
            endIso = hourly[bestStart + 2].timeIso,
            score = bestAvg,
        )
    }

    /**
     * Computes 4 practical Gulf/everyday activity outlooks: exercise, driving, car_wash, stargazing.
     */
    fun computeActivityOutlooks(weather: CityWeather): List<ActivityOutlook> {
        val cur = weather.current
        val dust = weather.airQuality?.dust ?: 0.0
        val pm10 = weather.airQuality?.pm10 ?: 0.0
        val next6 = weather.hourly.take(6)
        val rainSoon = maxOf(
            next6.maxOfOrNull { it.precipProbPercent } ?: 0,
            weather.daily.firstOrNull()?.precipProbPercent ?: 0,
        )

        // Exercise / Walk
        val exercise = when {
            dust >= 150.0 || pm10 >= 150.0 || cur.feelsLikeC >= 41.0 || rainSoon >= 70 ->
                ActivityOutlook("exercise", ActivityRating.POOR, if (cur.feelsLikeC >= 41.0) "act_reason_heat" else if (rainSoon >= 70) "act_reason_rain" else "act_reason_dust")
            cur.feelsLikeC >= 35.0 || cur.uvIndex >= 8.0 || dust >= 60.0 || cur.windSpeedKmh >= 32.0 ->
                ActivityOutlook("exercise", ActivityRating.FAIR, if (cur.uvIndex >= 8.0) "act_reason_uv" else if (cur.feelsLikeC >= 35.0) "act_reason_heat" else "act_reason_dust")
            else ->
                ActivityOutlook("exercise", ActivityRating.GOOD, "act_reason_ideal")
        }

        // Driving
        val driving = when {
            cur.visibilityMeters < 2000.0 || cur.windGustsKmh >= 60.0 || rainSoon >= 75 ->
                ActivityOutlook("driving", ActivityRating.POOR, if (cur.visibilityMeters < 2000.0) "act_reason_vis" else "act_reason_rain")
            cur.visibilityMeters < 5000.0 || dust >= 100.0 || cur.windGustsKmh >= 40.0 || rainSoon >= 40 ->
                ActivityOutlook("driving", ActivityRating.FAIR, if (dust >= 100.0) "act_reason_dust" else if (rainSoon >= 40) "act_reason_rain" else "act_reason_wind")
            else ->
                ActivityOutlook("driving", ActivityRating.GOOD, "act_reason_clear_road")
        }

        // Car Wash (checks next 48h rain & dust!)
        val maxRain48h = weather.daily.take(2).maxOfOrNull { it.precipProbPercent } ?: rainSoon
        val maxDust24h = weather.airQuality?.hourly?.maxOfOrNull { it.dust ?: 0.0 } ?: dust
        val carWash = when {
            maxRain48h >= 50 || maxDust24h >= 120.0 ->
                ActivityOutlook("car_wash", ActivityRating.POOR, if (maxRain48h >= 50) "act_reason_rain" else "act_reason_dust")
            maxRain48h >= 25 || maxDust24h >= 50.0 ->
                ActivityOutlook("car_wash", ActivityRating.FAIR, if (maxRain48h >= 25) "act_reason_rain" else "act_reason_dust")
            else ->
                ActivityOutlook("car_wash", ActivityRating.GOOD, "act_reason_stay_clean")
        }

        // Stargazing (checks tonight's cloud cover, dust, and moon illumination)
        val nightHours = weather.hourly.filter { !it.isDay }.ifEmpty { weather.hourly.takeLast(6) }
        val avgNightCloud = if (nightHours.isNotEmpty()) nightHours.map { it.cloudCoverPercent }.average() else cur.cloudCoverPercent.toDouble()
        val moon = computeMoonPhase(weather.fetchedAtMillis)
        val stargazing = when {
            avgNightCloud >= 65.0 || dust >= 120.0 || rainSoon >= 50 ->
                ActivityOutlook("stargazing", ActivityRating.POOR, if (avgNightCloud >= 65.0) "act_reason_clouds" else "act_reason_dust")
            avgNightCloud >= 35.0 || dust >= 50.0 || moon.illuminationPercent >= 85 ->
                ActivityOutlook("stargazing", ActivityRating.FAIR, if (avgNightCloud >= 35.0) "act_reason_clouds" else if (dust >= 50.0) "act_reason_dust" else "act_reason_bright_moon")
            else ->
                ActivityOutlook("stargazing", ActivityRating.GOOD, "act_reason_clear_sky")
        }

        return listOf(exercise, driving, carWash, stargazing)
    }

    /**
     * Finds the peak dust/PM10 hour in the next 24h from hourly air quality data.
     */
    fun computeDustPeak(aqi: AirQuality?): DustPeakInfo? {
        val list = aqi?.hourly ?: return null
        if (list.isEmpty()) return null
        val peak = list.maxByOrNull { maxOf(it.dust ?: 0.0, it.pm10 ?: 0.0) } ?: return null
        val d = peak.dust ?: 0.0
        val p = peak.pm10 ?: 0.0
        return DustPeakInfo(
            timeIso = peak.timeIso,
            peakDust = d,
            peakPm10 = p,
            isElevated = d >= 100.0 || p >= 120.0,
        )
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

    private fun formatMinutesOfDay(minutes: Int): String {
        val norm = ((minutes % 1440) + 1440) % 1440
        return String.format(Locale.US, "%02d:%02d", norm / 60, norm % 60)
    }

    /**
     * Computes clamped sun-arc progress (0f..1f), daylight duration, solar noon, golden hour, and twilight times.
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
        val solarNoon = formatMinutesOfDay(sr + total / 2)
        val goldenHour = formatMinutesOfDay(ss - 50)
        val firstLight = formatMinutesOfDay(sr - 26)
        val lastLight = formatMinutesOfDay(ss + 26)

        if (now == null) {
            return SunArcState(0f, false, total, 0, srLabel, ssLabel, solarNoon, goldenHour, firstLight, lastLight)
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
            solarNoonTime = solarNoon,
            goldenHourTime = goldenHour,
            firstLightTime = firstLight,
            lastLightTime = lastLight,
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
     * Computes current moon phase, illumination percentage, lunar age, and countdowns from epoch millis.
     */
    fun computeMoonPhase(epochMillis: Long): MoonPhaseInfo {
        val daysSinceRef = (epochMillis - REF_NEW_MOON_MS) / MS_PER_DAY
        val cycles = daysSinceRef / SYNODIC_MONTH_DAYS
        val rawPhase = cycles - floor(cycles)
        val phase = rawPhase.toFloat().coerceIn(0f, 1f)
        val lunarAge = rawPhase * SYNODIC_MONTH_DAYS
        val daysToFull = if (lunarAge <= SYNODIC_MONTH_DAYS / 2.0) {
            ((SYNODIC_MONTH_DAYS / 2.0) - lunarAge).roundToInt()
        } else {
            ((SYNODIC_MONTH_DAYS * 1.5) - lunarAge).roundToInt()
        }
        val daysToNew = (SYNODIC_MONTH_DAYS - lunarAge).roundToInt().let { if (it >= 30) 0 else it }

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
            lunarAgeDays = lunarAge,
            daysToFullMoon = daysToFull.coerceAtLeast(0),
            daysToNewMoon = daysToNew.coerceAtLeast(0),
        )
    }

    /**
     * Evaluates high-dust (PM10 > 150), rain (> 60%), and extreme heat (feelsLike >= 44°C) alert triggers with cooldown guard.
     */
    fun evaluateAlertTriggers(
        weather: CityWeather,
        nowMillis: Long,
        lastDustAlertMillis: Long,
        lastRainAlertMillis: Long,
        cooldownMillis: Long = 6L * 60L * 60L * 1000L,
        lastHeatAlertMillis: Long = 0L,
    ): WeatherAlertTrigger {
        val pm10 = weather.airQuality?.pm10 ?: 0.0
        val next6h = weather.hourly.take(6)
        val peakRain = maxOf(
            next6h.maxOfOrNull { it.precipProbPercent } ?: 0,
            weather.daily.firstOrNull()?.precipProbPercent ?: 0,
        )
        val peakFeelsLike = maxOf(
            weather.current.feelsLikeC,
            next6h.maxOfOrNull { it.feelsLikeC } ?: weather.current.feelsLikeC,
        )
        val dustCooldownOk = lastDustAlertMillis <= 0L || (nowMillis - lastDustAlertMillis) >= cooldownMillis
        val rainCooldownOk = lastRainAlertMillis <= 0L || (nowMillis - lastRainAlertMillis) >= cooldownMillis
        val heatCooldownOk = lastHeatAlertMillis <= 0L || (nowMillis - lastHeatAlertMillis) >= cooldownMillis

        return WeatherAlertTrigger(
            shouldNotifyDust = pm10 > ALERT_PM10_THRESHOLD && dustCooldownOk,
            shouldNotifyRain = peakRain > ALERT_RAIN_PROB_THRESHOLD && rainCooldownOk,
            peakPm10 = pm10,
            peakRainProb = peakRain,
            shouldNotifyHeat = peakFeelsLike >= ALERT_HEAT_FEELS_THRESHOLD && heatCooldownOk,
            peakFeelsLikeC = peakFeelsLike,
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
        val last = hourly.last().timeIso
        if (WeatherMath.extractTimeHhMm(last) == targetHhMm &&
            (targetDate.isEmpty() || last.startsWith(targetDate))
        ) {
            return 1f
        }
        return null
    }
}
