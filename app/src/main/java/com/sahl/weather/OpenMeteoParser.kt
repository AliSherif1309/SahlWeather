package com.sahl.weather

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure-JVM JSON parsers for Open-Meteo Forecast, Air Quality, and Geocoding APIs.
 * Uses org.json only (zero third-party runtime dependencies).
 */
object OpenMeteoParser {

    fun parseForecast(
        cityId: String,
        forecastJson: String,
        airQuality: AirQuality? = null,
        fetchedAtMillis: Long = System.currentTimeMillis(),
    ): CityWeather {
        val root = JSONObject(forecastJson)
        val tz = root.optString("timezone", "auto")
        val cur = root.getJSONObject("current")
        val curTime = cur.optString("time", "")

        val dailyObj = root.optJSONObject("daily")
        val dailyList = parseDaily(dailyObj)

        val hourlyObj = root.optJSONObject("hourly")
        val hourlyList = parseHourly(hourlyObj, curTime, limit = 24)

        val firstDay = dailyList.firstOrNull()
        val visibilityMeters = cur.optDouble("visibility", Double.NaN).takeIf { !it.isNaN() }
            ?: firstHourlyDouble(hourlyObj, "visibility", curTime)
            ?: 10000.0
        val uvIndex = cur.optDouble("uv_index", Double.NaN).takeIf { !it.isNaN() }
            ?: firstHourlyDouble(hourlyObj, "uv_index", curTime)
            ?: 0.0

        val current = CurrentWeather(
            tempC = cur.getDouble("temperature_2m"),
            feelsLikeC = cur.optDouble("apparent_temperature", cur.getDouble("temperature_2m")),
            humidityPercent = cur.optInt("relative_humidity_2m", 0),
            windSpeedKmh = cur.optDouble("wind_speed_10m", 0.0),
            windDirectionDeg = cur.optInt("wind_direction_10m", 0),
            weatherCode = cur.optInt("weather_code", 0),
            isDay = cur.optInt("is_day", 1) == 1,
            uvIndex = uvIndex,
            visibilityMeters = visibilityMeters,
            sunriseIso = firstDay?.sunriseIso.orEmpty(),
            sunsetIso = firstDay?.sunsetIso.orEmpty(),
            todayHighC = firstDay?.highC ?: cur.getDouble("temperature_2m"),
            todayLowC = firstDay?.lowC ?: cur.getDouble("temperature_2m"),
            timeIso = curTime,
        )

        return CityWeather(
            cityId = cityId,
            fetchedAtMillis = fetchedAtMillis,
            timezone = tz,
            current = current,
            hourly = hourlyList,
            daily = dailyList,
            airQuality = airQuality,
        )
    }

    private fun firstHourlyDouble(hourly: JSONObject?, key: String, curTime: String): Double? {
        if (hourly == null || !hourly.has(key)) return null
        val times = hourly.optJSONArray("time") ?: return null
        val arr = hourly.optJSONArray(key) ?: return null
        val targetHour = if (curTime.length >= 13) curTime.substring(0, 13) else curTime
        for (i in 0 until minOf(times.length(), arr.length())) {
            val t = times.optString(i)
            if (targetHour.isNotEmpty() && t.startsWith(targetHour)) {
                val v = arr.optDouble(i, Double.NaN)
                return if (v.isNaN()) null else v
            }
        }
        val fallback = arr.optDouble(0, Double.NaN)
        return if (fallback.isNaN()) null else fallback
    }

    private fun parseHourly(hourly: JSONObject?, curTime: String, limit: Int): List<HourlyForecast> {
        if (hourly == null) return emptyList()
        val times = hourly.optJSONArray("time") ?: return emptyList()
        val temps = hourly.optJSONArray("temperature_2m") ?: return emptyList()
        val codes = hourly.optJSONArray("weather_code")
        val isDays = hourly.optJSONArray("is_day")
        val probs = hourly.optJSONArray("precipitation_probability")

        val targetPrefix = if (curTime.length >= 13) curTime.substring(0, 13) else ""
        var startIdx = 0
        if (targetPrefix.isNotEmpty()) {
            for (i in 0 until times.length()) {
                if (times.optString(i) >= targetPrefix) {
                    startIdx = i
                    break
                }
            }
        }

        val out = ArrayList<HourlyForecast>(limit)
        val end = minOf(times.length(), startIdx + limit)
        for (i in startIdx until end) {
            if (i >= temps.length() || temps.isNull(i)) continue
            out.add(
                HourlyForecast(
                    timeIso = times.optString(i),
                    tempC = temps.optDouble(i, 0.0),
                    weatherCode = codes?.optInt(i, 0) ?: 0,
                    isDay = (isDays?.optInt(i, 1) ?: 1) == 1,
                    precipProbPercent = probs?.optInt(i, 0) ?: 0,
                )
            )
        }
        return out
    }

    private fun parseDaily(daily: JSONObject?): List<DailyForecast> {
        if (daily == null) return emptyList()
        val times = daily.optJSONArray("time") ?: return emptyList()
        val codes = daily.optJSONArray("weather_code")
        val highs = daily.optJSONArray("temperature_2m_max") ?: return emptyList()
        val lows = daily.optJSONArray("temperature_2m_min") ?: return emptyList()
        val probs = daily.optJSONArray("precipitation_probability_max")
        val sunrises = daily.optJSONArray("sunrise")
        val sunsets = daily.optJSONArray("sunset")

        val out = ArrayList<DailyForecast>(times.length())
        for (i in 0 until times.length()) {
            if (i >= highs.length() || i >= lows.length()) break
            out.add(
                DailyForecast(
                    dateIso = times.optString(i),
                    weatherCode = codes?.optInt(i, 0) ?: 0,
                    highC = highs.optDouble(i, 0.0),
                    lowC = lows.optDouble(i, 0.0),
                    precipProbPercent = probs?.optInt(i, 0) ?: 0,
                    sunriseIso = sunrises?.optString(i).orEmpty(),
                    sunsetIso = sunsets?.optString(i).orEmpty(),
                )
            )
        }
        return out
    }

    fun parseAirQuality(aqiJson: String): AirQuality? {
        val root = JSONObject(aqiJson)
        val cur = root.optJSONObject("current") ?: return null
        fun optNullableDouble(key: String): Double? =
            if (cur.has(key) && !cur.isNull(key)) cur.optDouble(key) else null
        fun optNullableInt(key: String): Int? =
            if (cur.has(key) && !cur.isNull(key)) cur.optInt(key) else null

        val eu = optNullableInt("european_aqi")
        val us = optNullableInt("us_aqi")
        val pm10 = optNullableDouble("pm10")
        val pm25 = optNullableDouble("pm2_5")
        val dust = optNullableDouble("dust")

        if (eu == null && us == null && pm10 == null && pm25 == null && dust == null) return null
        return AirQuality(
            europeanAqi = eu,
            usAqi = us,
            pm10 = pm10,
            pm25 = pm25,
            dust = dust,
        )
    }

    fun parseGeocoding(geoJson: String): List<GeocodingResult> {
        val root = JSONObject(geoJson)
        val results: JSONArray = root.optJSONArray("results") ?: return emptyList()
        val out = ArrayList<GeocodingResult>(results.length())
        for (i in 0 until results.length()) {
            val o = results.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            if (name.isEmpty()) continue
            out.add(
                GeocodingResult(
                    name = name,
                    admin1 = o.optString("admin1").trim(),
                    country = o.optString("country").trim(),
                    latitude = o.getDouble("latitude"),
                    longitude = o.getDouble("longitude"),
                )
            )
        }
        return out
    }

    fun serializeWeather(w: CityWeather): String {
        val root = JSONObject()
        root.put("cityId", w.cityId)
        root.put("fetchedAtMillis", w.fetchedAtMillis)
        root.put("timezone", w.timezone)

        val c = w.current
        root.put("current", JSONObject().apply {
            put("tempC", c.tempC)
            put("feelsLikeC", c.feelsLikeC)
            put("humidityPercent", c.humidityPercent)
            put("windSpeedKmh", c.windSpeedKmh)
            put("windDirectionDeg", c.windDirectionDeg)
            put("weatherCode", c.weatherCode)
            put("isDay", c.isDay)
            put("uvIndex", c.uvIndex)
            put("visibilityMeters", c.visibilityMeters)
            put("sunriseIso", c.sunriseIso)
            put("sunsetIso", c.sunsetIso)
            put("todayHighC", c.todayHighC)
            put("todayLowC", c.todayLowC)
            put("timeIso", c.timeIso)
        })

        root.put("hourly", JSONArray().apply {
            for (h in w.hourly) {
                put(JSONObject().apply {
                    put("timeIso", h.timeIso)
                    put("tempC", h.tempC)
                    put("weatherCode", h.weatherCode)
                    put("isDay", h.isDay)
                    put("precipProbPercent", h.precipProbPercent)
                })
            }
        })

        root.put("daily", JSONArray().apply {
            for (d in w.daily) {
                put(JSONObject().apply {
                    put("dateIso", d.dateIso)
                    put("weatherCode", d.weatherCode)
                    put("highC", d.highC)
                    put("lowC", d.lowC)
                    put("precipProbPercent", d.precipProbPercent)
                    put("sunriseIso", d.sunriseIso)
                    put("sunsetIso", d.sunsetIso)
                })
            }
        })

        if (w.airQuality != null) {
            root.put("airQuality", JSONObject().apply {
                if (w.airQuality.europeanAqi != null) put("europeanAqi", w.airQuality.europeanAqi)
                if (w.airQuality.usAqi != null) put("usAqi", w.airQuality.usAqi)
                if (w.airQuality.pm10 != null) put("pm10", w.airQuality.pm10)
                if (w.airQuality.pm25 != null) put("pm25", w.airQuality.pm25)
                if (w.airQuality.dust != null) put("dust", w.airQuality.dust)
            })
        }
        return root.toString()
    }

    fun deserializeWeather(json: String): CityWeather? = runCatching {
        val root = JSONObject(json)
        val c = root.getJSONObject("current")
        val current = CurrentWeather(
            tempC = c.getDouble("tempC"),
            feelsLikeC = c.getDouble("feelsLikeC"),
            humidityPercent = c.getInt("humidityPercent"),
            windSpeedKmh = c.getDouble("windSpeedKmh"),
            windDirectionDeg = c.getInt("windDirectionDeg"),
            weatherCode = c.getInt("weatherCode"),
            isDay = c.getBoolean("isDay"),
            uvIndex = c.getDouble("uvIndex"),
            visibilityMeters = c.getDouble("visibilityMeters"),
            sunriseIso = c.optString("sunriseIso"),
            sunsetIso = c.optString("sunsetIso"),
            todayHighC = c.getDouble("todayHighC"),
            todayLowC = c.getDouble("todayLowC"),
            timeIso = c.optString("timeIso"),
        )
        val hArr = root.optJSONArray("hourly") ?: JSONArray()
        val hourly = (0 until hArr.length()).map {
            val h = hArr.getJSONObject(it)
            HourlyForecast(
                timeIso = h.getString("timeIso"),
                tempC = h.getDouble("tempC"),
                weatherCode = h.getInt("weatherCode"),
                isDay = h.getBoolean("isDay"),
                precipProbPercent = h.getInt("precipProbPercent"),
            )
        }
        val dArr = root.optJSONArray("daily") ?: JSONArray()
        val daily = (0 until dArr.length()).map {
            val d = dArr.getJSONObject(it)
            DailyForecast(
                dateIso = d.getString("dateIso"),
                weatherCode = d.getInt("weatherCode"),
                highC = d.getDouble("highC"),
                lowC = d.getDouble("lowC"),
                precipProbPercent = d.getInt("precipProbPercent"),
                sunriseIso = d.optString("sunriseIso"),
                sunsetIso = d.optString("sunsetIso"),
            )
        }
        val aObj = root.optJSONObject("airQuality")
        val aq = aObj?.let {
            AirQuality(
                europeanAqi = if (it.has("europeanAqi")) it.optInt("europeanAqi") else null,
                usAqi = if (it.has("usAqi")) it.optInt("usAqi") else null,
                pm10 = if (it.has("pm10")) it.optDouble("pm10") else null,
                pm25 = if (it.has("pm25")) it.optDouble("pm25") else null,
                dust = if (it.has("dust")) it.optDouble("dust") else null,
            )
        }
        CityWeather(
            cityId = root.getString("cityId"),
            fetchedAtMillis = root.getLong("fetchedAtMillis"),
            timezone = root.optString("timezone", "auto"),
            current = current,
            hourly = hourly,
            daily = daily,
            airQuality = aq,
        )
    }.getOrNull()
}
