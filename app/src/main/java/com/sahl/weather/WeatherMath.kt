package com.sahl.weather

import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM weather math, WMO mapping, AQI/UV classification, numeral shaping,
 * Beaufort/dew-point/visibility descriptors, city local clock, and GPS guard.
 * No Android framework dependencies.
 */
object WeatherMath {
    const val CITY_CACHE_GUARD_KM = 25.0
    const val DUST_ELEVATED_UG_M3 = 100.0

    fun celsiusToFahrenheit(c: Double): Double = c * 9.0 / 5.0 + 32.0

    fun formatTempValue(c: Double, unit: TempUnit, style: NumeralStyle): String {
        val v = if (unit == TempUnit.FAHRENHEIT) celsiusToFahrenheit(c) else c
        return formatNumerals("${v.roundToInt()}°", style)
    }

    fun formatTempWithUnit(c: Double, unit: TempUnit, style: NumeralStyle): String {
        val v = if (unit == TempUnit.FAHRENHEIT) celsiusToFahrenheit(c) else c
        val suffix = if (unit == TempUnit.FAHRENHEIT) "°F" else "°C"
        return formatNumerals("${v.roundToInt()}$suffix", style)
    }

    fun kmhToMs(kmh: Double): Double = kmh / 3.6
    fun kmhToMph(kmh: Double): Double = kmh * 0.621371

    fun formatWindValue(kmh: Double, unit: WindUnit, style: NumeralStyle): String {
        val raw = when (unit) {
            WindUnit.MS -> String.format(Locale.US, "%.1f", kmhToMs(kmh))
            WindUnit.MPH -> kmhToMph(kmh).roundToInt().toString()
            WindUnit.KMH -> kmh.roundToInt().toString()
        }
        return formatNumerals(raw, style)
    }

    fun hpaToInHg(hpa: Double): Double = hpa * 0.02953

    fun formatPressureValue(hpa: Double, unit: PressureUnit, style: NumeralStyle): String {
        val raw = if (unit == PressureUnit.INHG) {
            String.format(Locale.US, "%.2f", hpaToInHg(hpa))
        } else {
            hpa.roundToInt().toString()
        }
        return formatNumerals(raw, style)
    }

    fun formatPrecipMm(mm: Double, style: NumeralStyle): String {
        val safe = mm.coerceAtLeast(0.0)
        val raw = if (safe < 0.05) "0" else if (safe < 10.0) String.format(Locale.US, "%.1f", safe) else safe.roundToInt().toString()
        return formatNumerals(raw, style)
    }

    fun dewPointComfortKey(dewPointC: Double): String = when {
        dewPointC < 10.0 -> "dp_dry"
        dewPointC < 16.0 -> "dp_comfortable"
        dewPointC < 19.0 -> "dp_pleasant"
        dewPointC < 22.0 -> "dp_sticky"
        dewPointC < 25.0 -> "dp_muggy"
        else -> "dp_oppressive"
    }

    fun beaufortKey(windKmh: Double): String = when {
        windKmh < 5.0 -> "wind_calm"
        windKmh < 20.0 -> "wind_light"
        windKmh < 39.0 -> "wind_moderate"
        windKmh < 50.0 -> "wind_fresh"
        windKmh < 62.0 -> "wind_strong"
        else -> "wind_gale"
    }

    fun visibilityStatusKey(meters: Double): String = when {
        meters >= 10000.0 -> "vis_excellent"
        meters >= 6000.0 -> "vis_good"
        meters >= 3000.0 -> "vis_hazy"
        else -> "vis_poor"
    }

    fun formatCityLocalTime(nowUtcMillis: Long, utcOffsetSeconds: Int, style: NumeralStyle): String {
        val totalMinutes = ((nowUtcMillis / 60_000L) + (utcOffsetSeconds / 60L))
        val modDay = (((totalMinutes % 1440L) + 1440L) % 1440L).toInt()
        val hh = modDay / 60
        val mm = modDay % 60
        return formatNumerals(String.format(Locale.US, "%02d:%02d", hh, mm), style)
    }

    fun formatShareSummary(
        cityName: String,
        conditionLabel: String,
        tempStr: String,
        feelsStr: String,
        hiStr: String,
        loStr: String,
        humidityStr: String,
        windStr: String,
        aqiSummary: String?,
        arabic: Boolean,
    ): String = buildString {
        if (arabic) {
            append("$cityName — $tempStr ($conditionLabel)\n")
            append("المحسوسة: $feelsStr · العظمى: $hiStr · الصغرى: $loStr\n")
            append("الرطوبة: $humidityStr · الرياح: $windStr")
            if (!aqiSummary.isNullOrBlank()) append("\nجودة الهواء: $aqiSummary")
            append("\n— سهل للطقس")
        } else {
            append("$cityName — $tempStr ($conditionLabel)\n")
            append("Feels like: $feelsStr · H: $hiStr · L: $loStr\n")
            append("Humidity: $humidityStr · Wind: $windStr")
            if (!aqiSummary.isNullOrBlank()) append("\nAir Quality: $aqiSummary")
            append("\n— Sahl Weather")
        }
    }

    fun formatNumerals(input: String, style: NumeralStyle): String {
        if (style != NumeralStyle.ARABIC_INDIC) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '0'..'9') {
                sb.append(('٠'.code + (ch - '0')).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** 8-point compass index: 0=N, 1=NE, 2=E, 3=SE, 4=S, 5=SW, 6=W, 7=NW. */
    fun compassIndex(deg: Int): Int {
        val norm = ((deg % 360) + 360) % 360
        return ((norm + 22.5) / 45.0).toInt() % 8
    }

    /** Haversine great-circle distance in kilometers. */
    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = (lat2 - lat1) * PI / 180.0
        val dLon = (lon2 - lon1) * PI / 180.0
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1 * PI / 180.0) * cos(lat2 * PI / 180.0) *
            sin(dLon / 2) * sin(dLon / 2)
        return r * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }

    /** Returns true if the string looks like raw numeric coordinates (e.g. "24.71, 46.67"). */
    fun looksLikeCoordinates(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        return name.trim().matches(Regex("^-?\\d+(\\.\\d+)?\\s*,\\s*-?\\d+(\\.\\d+)?$"))
    }

    /**
     * City-name fallback guard:
     * NEVER overwrite a valid cached city name with raw coordinates or blank text
     * if Geocoder fails while the user is within 25 km of the cached GPS coordinates.
     */
    fun resolveCityName(
        geocodedName: String?,
        cachedName: String?,
        cachedLat: Double?,
        cachedLon: Double?,
        newLat: Double,
        newLon: Double,
        fallbackCoordsLabel: String = formatCoords(newLat, newLon),
        guardKm: Double = CITY_CACHE_GUARD_KM,
    ): String {
        val cleanGeo = geocodedName?.trim().orEmpty()
        if (cleanGeo.isNotEmpty() && !looksLikeCoordinates(cleanGeo)) {
            return cleanGeo
        }

        val cleanCache = cachedName?.trim().orEmpty()
        if (cleanCache.isNotEmpty() && !looksLikeCoordinates(cleanCache) && cachedLat != null && cachedLon != null) {
            val dist = haversineKm(cachedLat, cachedLon, newLat, newLon)
            if (dist <= guardKm) {
                return cleanCache
            }
        }

        return fallbackCoordsLabel
    }

    fun formatCoords(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.2f, %.2f", lat, lon)

    /**
     * Maps Open-Meteo WMO weather interpretation codes to SahlWeather condition metadata.
     * Also checks optional dust level (µg/m³): when skies are dry and airborne dust is high,
     * upgrades to DUST icon/label for accurate Gulf weather representation.
     */
    fun mapWmoCode(code: Int, dustUgM3: Double? = null): WeatherCondition {
        if (dustUgM3 != null && dustUgM3 >= DUST_ELEVATED_UG_M3 && code in setOf(0, 1, 2, 3, 45, 48)) {
            return WeatherCondition(code, WeatherIconKind.DUST, "wx_dust")
        }
        return when (code) {
            0 -> WeatherCondition(code, WeatherIconKind.CLEAR, "wx_clear")
            1 -> WeatherCondition(code, WeatherIconKind.CLEAR, "wx_mainly_clear")
            2 -> WeatherCondition(code, WeatherIconKind.PARTLY_CLOUDY, "wx_partly_cloudy")
            3 -> WeatherCondition(code, WeatherIconKind.CLOUDY, "wx_overcast")
            45, 48 -> WeatherCondition(code, WeatherIconKind.FOG, "wx_fog")
            51, 53, 55, 56, 57 -> WeatherCondition(code, WeatherIconKind.RAIN, "wx_drizzle")
            61, 66 -> WeatherCondition(code, WeatherIconKind.RAIN, "wx_rain_light")
            63 -> WeatherCondition(code, WeatherIconKind.RAIN, "wx_rain")
            65, 67 -> WeatherCondition(code, WeatherIconKind.RAIN, "wx_rain_heavy")
            71, 73, 75, 77, 85, 86 -> WeatherCondition(code, WeatherIconKind.SNOW, "wx_snow")
            80, 81, 82 -> WeatherCondition(code, WeatherIconKind.RAIN, "wx_showers")
            95, 96, 99 -> WeatherCondition(code, WeatherIconKind.STORM, "wx_storm")
            else -> WeatherCondition(code, WeatherIconKind.CLOUDY, "wx_unknown")
        }
    }

    /** Returns an AQI tier key based on US AQI (or derived from European AQI when US is null). */
    fun aqiTierKey(aqi: AirQuality): String {
        val us = aqi.usAqi
        if (us != null) {
            return when {
                us <= 50 -> "aqi_good"
                us <= 100 -> "aqi_moderate"
                us <= 150 -> "aqi_fair"
                us <= 200 -> "aqi_poor"
                us <= 300 -> "aqi_very_poor"
                else -> "aqi_hazardous"
            }
        }
        val eu = aqi.europeanAqi ?: return "aqi_good"
        return when {
            eu <= 20 -> "aqi_good"
            eu <= 40 -> "aqi_fair"
            eu <= 60 -> "aqi_moderate"
            eu <= 80 -> "aqi_poor"
            eu <= 100 -> "aqi_very_poor"
            else -> "aqi_hazardous"
        }
    }

    /** Returns dust advisory tier: 0=low, 1=moderate, 2=high, 3=severe. */
    fun dustRiskLevel(dustUgM3: Double?, pm10: Double? = null): Int {
        val d = dustUgM3 ?: 0.0
        val p = pm10 ?: 0.0
        return when {
            d >= 300 || p >= 250 -> 3
            d >= 120 || p >= 120 -> 2
            d >= 40 || p >= 50 -> 1
            else -> 0
        }
    }

    fun uvLevelKey(uv: Double): String = when {
        uv < 3.0 -> "uv_low"
        uv < 6.0 -> "uv_moderate"
        uv < 8.0 -> "uv_high"
        uv < 11.0 -> "uv_very_high"
        else -> "uv_extreme"
    }

    /** Extract HH:mm from an ISO-8601 local timestamp like "2026-06-20T14:00". */
    fun extractTimeHhMm(iso: String): String {
        val t = iso.indexOf('T')
        if (t < 0 || iso.length < t + 6) return iso
        return iso.substring(t + 1, t + 6)
    }

    /** Returns normalized 0..1 range bar bounds for a day's min/max within the week's min/max. */
    fun rangeBarBounds(dayMin: Double, dayMax: Double, weekMin: Double, weekMax: Double): Pair<Float, Float> {
        val span = (weekMax - weekMin).coerceAtLeast(0.5)
        val start = ((dayMin - weekMin) / span).toFloat().coerceIn(0f, 1f)
        val end = ((dayMax - weekMin) / span).toFloat().coerceIn(start, 1f)
        return start to end
    }
}
