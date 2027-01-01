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
        val utcOffsetSeconds = root.optInt("utc_offset_seconds", 0)
        val cur = root.getJSONObject("current")
        val curTime = cur.optString("time", "")
        val todayDate = if (curTime.length >= 10) curTime.substring(0, 10) else ""

        val dailyObj = root.optJSONObject("daily")
        val allDaily = parseDaily(dailyObj)
        val todayDailyIdx = if (todayDate.isNotEmpty()) {
            allDaily.indexOfFirst { it.dateIso >= todayDate }.takeIf { it >= 0 } ?: 0
        } else 0
        val yesterdayDaily = if (todayDailyIdx > 0) allDaily[todayDailyIdx - 1] else null
        val dailyList = if (todayDailyIdx > 0) allDaily.subList(todayDailyIdx, allDaily.size).toList() else allDaily

        val hourlyObj = root.optJSONObject("hourly")
        val extendedHourly = parseHourly(hourlyObj, curTime, limit = 168)
        val hourlyList = extendedHourly.take(24)

        val curTemp = cur.getDouble("temperature_2m")
        val firstDay = dailyList.firstOrNull()
        val visibilityMeters = cur.optDouble("visibility", Double.NaN).takeIf { !it.isNaN() }
            ?: firstHourlyDouble(hourlyObj, "visibility", curTime)
            ?: 10000.0
        val uvIndex = cur.optDouble("uv_index", Double.NaN).takeIf { !it.isNaN() }
            ?: firstHourlyDouble(hourlyObj, "uv_index", curTime)
            ?: 0.0
        val dewPointC = cur.optDouble("dew_point_2m", Double.NaN).takeIf { !it.isNaN() }
            ?: computeApproxDewPoint(curTemp, cur.optInt("relative_humidity_2m", 0))
        val pressureHpa = cur.optDouble("pressure_msl", Double.NaN).takeIf { !it.isNaN() }
            ?: cur.optDouble("surface_pressure", Double.NaN).takeIf { !it.isNaN() }
            ?: firstHourlyDouble(hourlyObj, "pressure_msl", curTime)
            ?: 1013.0
        val pressureTrend = computePressureTrend(hourlyObj, curTime, pressureHpa)
        val windGustsKmh = cur.optDouble("wind_gusts_10m", Double.NaN).takeIf { !it.isNaN() }
            ?: firstHourlyDouble(hourlyObj, "wind_gusts_10m", curTime)
            ?: cur.optDouble("wind_speed_10m", 0.0)
        val cloudCover = cur.optInt("cloud_cover", -1).takeIf { it >= 0 }
            ?: firstHourlyDouble(hourlyObj, "cloud_cover", curTime)?.toInt()
            ?: 0
        val precipMm = cur.optDouble("precipitation", Double.NaN).takeIf { !it.isNaN() } ?: 0.0

        val yesterdayDelta = computeYesterdayDelta(
            curTemp = curTemp,
            curTime = curTime,
            hourlyObj = hourlyObj,
            yesterdayDaily = yesterdayDaily,
            todayDaily = firstDay,
        )

        val current = CurrentWeather(
            tempC = curTemp,
            feelsLikeC = cur.optDouble("apparent_temperature", curTemp),
            humidityPercent = cur.optInt("relative_humidity_2m", 0),
            windSpeedKmh = cur.optDouble("wind_speed_10m", 0.0),
            windDirectionDeg = cur.optInt("wind_direction_10m", 0),
            weatherCode = cur.optInt("weather_code", 0),
            isDay = cur.optInt("is_day", 1) == 1,
            uvIndex = uvIndex,
            visibilityMeters = visibilityMeters,
            sunriseIso = firstDay?.sunriseIso.orEmpty(),
            sunsetIso = firstDay?.sunsetIso.orEmpty(),
            todayHighC = firstDay?.highC ?: curTemp,
            todayLowC = firstDay?.lowC ?: curTemp,
            timeIso = curTime,
            dewPointC = dewPointC,
            pressureMslHpa = pressureHpa,
            pressureTrend = pressureTrend,
            windGustsKmh = windGustsKmh,
            cloudCoverPercent = cloudCover.coerceIn(0, 100),
            precipMm = precipMm.coerceAtLeast(0.0),
            yesterdayTempDeltaC = yesterdayDelta,
        )

        return CityWeather(
            cityId = cityId,
            fetchedAtMillis = fetchedAtMillis,
            timezone = tz,
            current = current,
            hourly = hourlyList,
            daily = dailyList,
            airQuality = airQuality,
            utcOffsetSeconds = utcOffsetSeconds,
            extendedHourly = extendedHourly,
        )
    }

    private fun computeApproxDewPoint(tempC: Double, rhPercent: Int): Double {
        val rh = rhPercent.coerceIn(1, 100) / 100.0
        val a = 17.27
        val b = 237.7
        val alpha = ((a * tempC) / (b + tempC)) + kotlin.math.ln(rh)
        return (b * alpha) / (a - alpha)
    }

    private fun computePressureTrend(hourly: JSONObject?, curTime: String, currentPressure: Double): PressureTrend {
        if (hourly == null) return PressureTrend.STEADY
        val times = hourly.optJSONArray("time") ?: return PressureTrend.STEADY
        val arr = hourly.optJSONArray("pressure_msl")
            ?: hourly.optJSONArray("surface_pressure")
            ?: return PressureTrend.STEADY
        val targetHour = if (curTime.length >= 13) curTime.substring(0, 13) else curTime
        var curIdx = -1
        if (targetHour.isNotEmpty()) {
            for (i in 0 until minOf(times.length(), arr.length())) {
                if (times.optString(i).startsWith(targetHour)) {
                    curIdx = i
                    break
                }
            }
        }
        if (curIdx < 3) return PressureTrend.STEADY
        val prev = arr.optDouble(curIdx - 3, Double.NaN)
        if (prev.isNaN()) return PressureTrend.STEADY
        val diff = currentPressure - prev
        return when {
            diff >= 1.2 -> PressureTrend.RISING
            diff <= -1.2 -> PressureTrend.FALLING
            else -> PressureTrend.STEADY
        }
    }

    private fun computeYesterdayDelta(
        curTemp: Double,
        curTime: String,
        hourlyObj: JSONObject?,
        yesterdayDaily: DailyForecast?,
        todayDaily: DailyForecast?,
    ): Double? {
        if (yesterdayDaily != null && curTime.length >= 13 && hourlyObj != null) {
            val hourSuffix = curTime.substring(10, 13) // "T14"
            val targetPrefix = yesterdayDaily.dateIso + hourSuffix
            val times = hourlyObj.optJSONArray("time")
            val temps = hourlyObj.optJSONArray("temperature_2m")
            if (times != null && temps != null) {
                for (i in 0 until minOf(times.length(), temps.length())) {
                    if (times.optString(i).startsWith(targetPrefix)) {
                        val yTemp = temps.optDouble(i, Double.NaN)
                        if (!yTemp.isNaN()) return curTemp - yTemp
                    }
                }
            }
        }
        if (yesterdayDaily != null && todayDaily != null) {
            return todayDaily.highC - yesterdayDaily.highC
        }
        return null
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
        val feels = hourly.optJSONArray("apparent_temperature")
        val hums = hourly.optJSONArray("relative_humidity_2m")
        val codes = hourly.optJSONArray("weather_code")
        val isDays = hourly.optJSONArray("is_day")
        val probs = hourly.optJSONArray("precipitation_probability")
        val precips = hourly.optJSONArray("precipitation")
        val uvs = hourly.optJSONArray("uv_index")
        val winds = hourly.optJSONArray("wind_speed_10m")
        val windDirs = hourly.optJSONArray("wind_direction_10m")
        val gusts = hourly.optJSONArray("wind_gusts_10m")
        val clouds = hourly.optJSONArray("cloud_cover")
        val pressures = hourly.optJSONArray("pressure_msl")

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

        val out = ArrayList<HourlyForecast>(minOf(limit, times.length() - startIdx).coerceAtLeast(0))
        val end = minOf(times.length(), startIdx + limit)
        for (i in startIdx until end) {
            if (i >= temps.length() || temps.isNull(i)) continue
            val tempC = temps.optDouble(i, 0.0)
            val windKmh = winds?.optDouble(i, 0.0)?.takeIf { !it.isNaN() } ?: 0.0
            out.add(
                HourlyForecast(
                    timeIso = times.optString(i),
                    tempC = tempC,
                    weatherCode = codes?.optInt(i, 0) ?: 0,
                    isDay = (isDays?.optInt(i, 1) ?: 1) == 1,
                    precipProbPercent = probs?.optInt(i, 0) ?: 0,
                    feelsLikeC = feels?.optDouble(i, tempC)?.takeIf { !it.isNaN() } ?: tempC,
                    humidityPercent = hums?.optInt(i, 0) ?: 0,
                    windSpeedKmh = windKmh,
                    windDirectionDeg = windDirs?.optInt(i, 0) ?: 0,
                    windGustsKmh = gusts?.optDouble(i, windKmh)?.takeIf { !it.isNaN() } ?: windKmh,
                    precipMm = precips?.optDouble(i, 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                    uvIndex = uvs?.optDouble(i, 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                    cloudCoverPercent = (clouds?.optInt(i, 0) ?: 0).coerceIn(0, 100),
                    pressureHpa = pressures?.optDouble(i, 1013.0)?.takeIf { !it.isNaN() } ?: 1013.0,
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
        val feelsHighs = daily.optJSONArray("apparent_temperature_max")
        val feelsLows = daily.optJSONArray("apparent_temperature_min")
        val probs = daily.optJSONArray("precipitation_probability_max")
        val precipSums = daily.optJSONArray("precipitation_sum")
        val uvs = daily.optJSONArray("uv_index_max")
        val windMax = daily.optJSONArray("wind_speed_10m_max")
        val gustMax = daily.optJSONArray("wind_gusts_10m_max")
        val sunrises = daily.optJSONArray("sunrise")
        val sunsets = daily.optJSONArray("sunset")

        val out = ArrayList<DailyForecast>(times.length())
        for (i in 0 until times.length()) {
            if (i >= highs.length() || i >= lows.length()) break
            val hi = highs.optDouble(i, 0.0)
            val lo = lows.optDouble(i, 0.0)
            val wMax = windMax?.optDouble(i, 0.0)?.takeIf { !it.isNaN() } ?: 0.0
            out.add(
                DailyForecast(
                    dateIso = times.optString(i),
                    weatherCode = codes?.optInt(i, 0) ?: 0,
                    highC = hi,
                    lowC = lo,
                    precipProbPercent = probs?.optInt(i, 0) ?: 0,
                    sunriseIso = sunrises?.optString(i).orEmpty(),
                    sunsetIso = sunsets?.optString(i).orEmpty(),
                    feelsLikeHighC = feelsHighs?.optDouble(i, hi)?.takeIf { !it.isNaN() } ?: hi,
                    feelsLikeLowC = feelsLows?.optDouble(i, lo)?.takeIf { !it.isNaN() } ?: lo,
                    uvIndexMax = uvs?.optDouble(i, 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                    windSpeedMaxKmh = wMax,
                    windGustsMaxKmh = gustMax?.optDouble(i, wMax)?.takeIf { !it.isNaN() } ?: wMax,
                    precipSumMm = precipSums?.optDouble(i, 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                )
            )
        }
        return out
    }

    fun parseAirQuality(aqiJson: String): AirQuality? {
        val root = JSONObject(aqiJson)
        val cur = root.optJSONObject("current")
        val curTime = cur?.optString("time", "").orEmpty()

        fun optNullableDouble(obj: JSONObject?, key: String): Double? =
            if (obj != null && obj.has(key) && !obj.isNull(key)) obj.optDouble(key) else null
        fun optNullableInt(obj: JSONObject?, key: String): Int? =
            if (obj != null && obj.has(key) && !obj.isNull(key)) obj.optInt(key) else null

        val eu = optNullableInt(cur, "european_aqi")
        val us = optNullableInt(cur, "us_aqi")
        val pm10 = optNullableDouble(cur, "pm10")
        val pm25 = optNullableDouble(cur, "pm2_5")
        val dust = optNullableDouble(cur, "dust")
        val ozone = optNullableDouble(cur, "ozone")
        val no2 = optNullableDouble(cur, "nitrogen_dioxide")

        val hourlyObj = root.optJSONObject("hourly")
        val hourlyList = parseHourlyAqi(hourlyObj, curTime, limit = 24)

        if (eu == null && us == null && pm10 == null && pm25 == null && dust == null &&
            ozone == null && no2 == null && hourlyList.isEmpty()
        ) return null

        return AirQuality(
            europeanAqi = eu,
            usAqi = us,
            pm10 = pm10,
            pm25 = pm25,
            dust = dust,
            ozone = ozone,
            nitrogenDioxide = no2,
            hourly = hourlyList,
        )
    }

    private fun parseHourlyAqi(hourly: JSONObject?, curTime: String, limit: Int): List<HourlyAirQuality> {
        if (hourly == null) return emptyList()
        val times = hourly.optJSONArray("time") ?: return emptyList()
        val usArr = hourly.optJSONArray("us_aqi")
        val pm10Arr = hourly.optJSONArray("pm10")
        val pm25Arr = hourly.optJSONArray("pm2_5")
        val dustArr = hourly.optJSONArray("dust")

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
        val out = ArrayList<HourlyAirQuality>(minOf(limit, times.length() - startIdx).coerceAtLeast(0))
        val end = minOf(times.length(), startIdx + limit)
        for (i in startIdx until end) {
            out.add(
                HourlyAirQuality(
                    timeIso = times.optString(i),
                    usAqi = if (usArr != null && i < usArr.length() && !usArr.isNull(i)) usArr.optInt(i) else null,
                    pm10 = if (pm10Arr != null && i < pm10Arr.length() && !pm10Arr.isNull(i)) pm10Arr.optDouble(i) else null,
                    pm25 = if (pm25Arr != null && i < pm25Arr.length() && !pm25Arr.isNull(i)) pm25Arr.optDouble(i) else null,
                    dust = if (dustArr != null && i < dustArr.length() && !dustArr.isNull(i)) dustArr.optDouble(i) else null,
                )
            )
        }
        return out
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

    private fun serializeHourlyItem(h: HourlyForecast): JSONObject = JSONObject().apply {
        put("timeIso", h.timeIso)
        put("tempC", h.tempC)
        put("weatherCode", h.weatherCode)
        put("isDay", h.isDay)
        put("precipProbPercent", h.precipProbPercent)
        put("feelsLikeC", h.feelsLikeC)
        put("humidityPercent", h.humidityPercent)
        put("windSpeedKmh", h.windSpeedKmh)
        put("windDirectionDeg", h.windDirectionDeg)
        put("windGustsKmh", h.windGustsKmh)
        put("precipMm", h.precipMm)
        put("uvIndex", h.uvIndex)
        put("cloudCoverPercent", h.cloudCoverPercent)
        put("pressureHpa", h.pressureHpa)
    }

    private fun deserializeHourlyItem(h: JSONObject): HourlyForecast {
        val tempC = h.getDouble("tempC")
        val windKmh = h.optDouble("windSpeedKmh", 0.0)
        return HourlyForecast(
            timeIso = h.getString("timeIso"),
            tempC = tempC,
            weatherCode = h.getInt("weatherCode"),
            isDay = h.getBoolean("isDay"),
            precipProbPercent = h.getInt("precipProbPercent"),
            feelsLikeC = h.optDouble("feelsLikeC", tempC),
            humidityPercent = h.optInt("humidityPercent", 0),
            windSpeedKmh = windKmh,
            windDirectionDeg = h.optInt("windDirectionDeg", 0),
            windGustsKmh = h.optDouble("windGustsKmh", windKmh),
            precipMm = h.optDouble("precipMm", 0.0),
            uvIndex = h.optDouble("uvIndex", 0.0),
            cloudCoverPercent = h.optInt("cloudCoverPercent", 0),
            pressureHpa = h.optDouble("pressureHpa", 1013.0),
        )
    }

    fun serializeWeather(w: CityWeather): String {
        val root = JSONObject()
        root.put("cityId", w.cityId)
        root.put("fetchedAtMillis", w.fetchedAtMillis)
        root.put("timezone", w.timezone)
        root.put("utcOffsetSeconds", w.utcOffsetSeconds)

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
            put("dewPointC", c.dewPointC)
            put("pressureMslHpa", c.pressureMslHpa)
            put("pressureTrend", c.pressureTrend.name)
            put("windGustsKmh", c.windGustsKmh)
            put("cloudCoverPercent", c.cloudCoverPercent)
            put("precipMm", c.precipMm)
            if (c.yesterdayTempDeltaC != null) put("yesterdayTempDeltaC", c.yesterdayTempDeltaC)
        })

        root.put("hourly", JSONArray().apply {
            for (h in w.hourly) put(serializeHourlyItem(h))
        })

        if (w.extendedHourly.isNotEmpty()) {
            root.put("extendedHourly", JSONArray().apply {
                for (h in w.extendedHourly) put(serializeHourlyItem(h))
            })
        }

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
                    put("feelsLikeHighC", d.feelsLikeHighC)
                    put("feelsLikeLowC", d.feelsLikeLowC)
                    put("uvIndexMax", d.uvIndexMax)
                    put("windSpeedMaxKmh", d.windSpeedMaxKmh)
                    put("windGustsMaxKmh", d.windGustsMaxKmh)
                    put("precipSumMm", d.precipSumMm)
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
                if (w.airQuality.ozone != null) put("ozone", w.airQuality.ozone)
                if (w.airQuality.nitrogenDioxide != null) put("nitrogenDioxide", w.airQuality.nitrogenDioxide)
                if (w.airQuality.hourly.isNotEmpty()) {
                    put("hourly", JSONArray().apply {
                        for (ha in w.airQuality.hourly) {
                            put(JSONObject().apply {
                                put("timeIso", ha.timeIso)
                                if (ha.usAqi != null) put("usAqi", ha.usAqi)
                                if (ha.pm10 != null) put("pm10", ha.pm10)
                                if (ha.pm25 != null) put("pm25", ha.pm25)
                                if (ha.dust != null) put("dust", ha.dust)
                            })
                        }
                    })
                }
            })
        }
        return root.toString()
    }

    fun deserializeWeather(json: String): CityWeather? = runCatching {
        val root = JSONObject(json)
        val c = root.getJSONObject("current")
        val trend = runCatching {
            PressureTrend.valueOf(c.optString("pressureTrend", "STEADY"))
        }.getOrDefault(PressureTrend.STEADY)
        val yDelta = if (c.has("yesterdayTempDeltaC") && !c.isNull("yesterdayTempDeltaC")) {
            c.optDouble("yesterdayTempDeltaC")
        } else null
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
            dewPointC = c.optDouble("dewPointC", 0.0),
            pressureMslHpa = c.optDouble("pressureMslHpa", 1013.0),
            pressureTrend = trend,
            windGustsKmh = c.optDouble("windGustsKmh", c.getDouble("windSpeedKmh")),
            cloudCoverPercent = c.optInt("cloudCoverPercent", 0),
            precipMm = c.optDouble("precipMm", 0.0),
            yesterdayTempDeltaC = yDelta,
        )
        val hArr = root.optJSONArray("hourly") ?: JSONArray()
        val hourly = (0 until hArr.length()).map { deserializeHourlyItem(hArr.getJSONObject(it)) }
        val extArr = root.optJSONArray("extendedHourly")
        val extendedHourly = if (extArr != null) {
            (0 until extArr.length()).map { deserializeHourlyItem(extArr.getJSONObject(it)) }
        } else hourly

        val dArr = root.optJSONArray("daily") ?: JSONArray()
        val daily = (0 until dArr.length()).map {
            val d = dArr.getJSONObject(it)
            val hi = d.getDouble("highC")
            val lo = d.getDouble("lowC")
            val wMax = d.optDouble("windSpeedMaxKmh", 0.0)
            DailyForecast(
                dateIso = d.getString("dateIso"),
                weatherCode = d.getInt("weatherCode"),
                highC = hi,
                lowC = lo,
                precipProbPercent = d.getInt("precipProbPercent"),
                sunriseIso = d.optString("sunriseIso"),
                sunsetIso = d.optString("sunsetIso"),
                feelsLikeHighC = d.optDouble("feelsLikeHighC", hi),
                feelsLikeLowC = d.optDouble("feelsLikeLowC", lo),
                uvIndexMax = d.optDouble("uvIndexMax", 0.0),
                windSpeedMaxKmh = wMax,
                windGustsMaxKmh = d.optDouble("windGustsMaxKmh", wMax),
                precipSumMm = d.optDouble("precipSumMm", 0.0),
            )
        }
        val aObj = root.optJSONObject("airQuality")
        val aq = aObj?.let {
            val ahArr = it.optJSONArray("hourly")
            val aqHourly = if (ahArr != null) {
                (0 until ahArr.length()).map { idx ->
                    val ha = ahArr.getJSONObject(idx)
                    HourlyAirQuality(
                        timeIso = ha.getString("timeIso"),
                        usAqi = if (ha.has("usAqi") && !ha.isNull("usAqi")) ha.optInt("usAqi") else null,
                        pm10 = if (ha.has("pm10") && !ha.isNull("pm10")) ha.optDouble("pm10") else null,
                        pm25 = if (ha.has("pm25") && !ha.isNull("pm25")) ha.optDouble("pm25") else null,
                        dust = if (ha.has("dust") && !ha.isNull("dust")) ha.optDouble("dust") else null,
                    )
                }
            } else emptyList()
            AirQuality(
                europeanAqi = if (it.has("europeanAqi") && !it.isNull("europeanAqi")) it.optInt("europeanAqi") else null,
                usAqi = if (it.has("usAqi") && !it.isNull("usAqi")) it.optInt("usAqi") else null,
                pm10 = if (it.has("pm10") && !it.isNull("pm10")) it.optDouble("pm10") else null,
                pm25 = if (it.has("pm25") && !it.isNull("pm25")) it.optDouble("pm25") else null,
                dust = if (it.has("dust") && !it.isNull("dust")) it.optDouble("dust") else null,
                ozone = if (it.has("ozone") && !it.isNull("ozone")) it.optDouble("ozone") else null,
                nitrogenDioxide = if (it.has("nitrogenDioxide") && !it.isNull("nitrogenDioxide")) it.optDouble("nitrogenDioxide") else null,
                hourly = aqHourly,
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
            utcOffsetSeconds = root.optInt("utcOffsetSeconds", 0),
            extendedHourly = extendedHourly,
        )
    }.getOrNull()
}
