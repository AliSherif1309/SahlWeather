package com.sahl.weather

enum class TempUnit { CELSIUS, FAHRENHEIT }
enum class WindUnit { KMH, MS }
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
)

data class HourlyForecast(
    val timeIso: String,
    val tempC: Double,
    val weatherCode: Int,
    val isDay: Boolean,
    val precipProbPercent: Int,
)

data class DailyForecast(
    val dateIso: String,
    val weatherCode: Int,
    val highC: Double,
    val lowC: Double,
    val precipProbPercent: Int,
    val sunriseIso: String,
    val sunsetIso: String,
)

data class AirQuality(
    val europeanAqi: Int?,
    val usAqi: Int?,
    val pm10: Double?,
    val pm25: Double?,
    val dust: Double?,
)

data class CityWeather(
    val cityId: String,
    val fetchedAtMillis: Long,
    val timezone: String,
    val current: CurrentWeather,
    val hourly: List<HourlyForecast>,
    val daily: List<DailyForecast>,
    val airQuality: AirQuality?,
)
