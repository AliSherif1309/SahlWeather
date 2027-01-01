package com.sahl.weather

enum class TempUnit { CELSIUS, FAHRENHEIT }
enum class WindUnit { KMH, MS, MPH }
enum class PressureUnit { HPA, INHG }
enum class PressureTrend { RISING, STEADY, FALLING }
enum class HourlyChartMode { TEMP, RAIN, WIND, UV, DUST }
enum class NumeralStyle { WESTERN, ARABIC_INDIC }

data class SavedCity(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
    val isGps: Boolean = false,
) {
    fun displayName(arabic: Boolean): String {
        val primary = if (arabic) nameAr.ifBlank { nameEn } else nameEn.ifBlank { nameAr }
        return primary.ifBlank { "${"%.2f".format(latitude)}, ${"%.2f".format(longitude)}" }
    }
}

data class GeocodingResult(
    val name: String,
    val admin1: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
)

enum class WeatherIconKind {
    CLEAR,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    RAIN,
    STORM,
    SNOW,
    DUST,
}

data class WeatherCondition(
    val wmoCode: Int,
    val iconKind: WeatherIconKind,
    val labelKey: String,
)

data class CurrentWeather(
    val tempC: Double,
    val feelsLikeC: Double,
    val humidityPercent: Int,
    val windSpeedKmh: Double,
    val windDirectionDeg: Int,
    val weatherCode: Int,
    val isDay: Boolean,
    val uvIndex: Double,
    val visibilityMeters: Double,
    val sunriseIso: String,
    val sunsetIso: String,
    val todayHighC: Double,
    val todayLowC: Double,
    val timeIso: String,
    val dewPointC: Double = 0.0,
    val pressureMslHpa: Double = 1013.0,
    val pressureTrend: PressureTrend = PressureTrend.STEADY,
    val windGustsKmh: Double = 0.0,
    val cloudCoverPercent: Int = 0,
    val precipMm: Double = 0.0,
    val yesterdayTempDeltaC: Double? = null,
)

data class HourlyForecast(
    val timeIso: String,
    val tempC: Double,
    val weatherCode: Int,
    val isDay: Boolean,
    val precipProbPercent: Int,
    val feelsLikeC: Double = tempC,
    val humidityPercent: Int = 0,
    val windSpeedKmh: Double = 0.0,
    val windDirectionDeg: Int = 0,
    val windGustsKmh: Double = 0.0,
    val precipMm: Double = 0.0,
    val uvIndex: Double = 0.0,
    val cloudCoverPercent: Int = 0,
    val pressureHpa: Double = 1013.0,
)

data class DailyForecast(
    val dateIso: String,
    val weatherCode: Int,
    val highC: Double,
    val lowC: Double,
    val precipProbPercent: Int,
    val sunriseIso: String,
    val sunsetIso: String,
    val feelsLikeHighC: Double = highC,
    val feelsLikeLowC: Double = lowC,
    val uvIndexMax: Double = 0.0,
    val windSpeedMaxKmh: Double = 0.0,
    val windGustsMaxKmh: Double = 0.0,
    val precipSumMm: Double = 0.0,
)

data class HourlyAirQuality(
    val timeIso: String,
    val usAqi: Int?,
    val pm10: Double?,
    val pm25: Double?,
    val dust: Double?,
)

data class AirQuality(
    val europeanAqi: Int?,
    val usAqi: Int?,
    val pm10: Double?,
    val pm25: Double?,
    val dust: Double?,
    val ozone: Double? = null,
    val nitrogenDioxide: Double? = null,
    val hourly: List<HourlyAirQuality> = emptyList(),
)

data class CityWeather(
    val cityId: String,
    val fetchedAtMillis: Long,
    val timezone: String,
    val current: CurrentWeather,
    val hourly: List<HourlyForecast>,
    val daily: List<DailyForecast>,
    val airQuality: AirQuality?,
    val utcOffsetSeconds: Int = 0,
    val extendedHourly: List<HourlyForecast> = emptyList(),
)
