package com.sahl.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class SahlWeatherTest {

    private val sampleForecastJson = """
        {
          "timezone": "Asia/Riyadh",
          "current": {
            "time": "2026-06-20T14:00",
            "temperature_2m": 42.3,
            "relative_humidity_2m": 16,
            "apparent_temperature": 44.1,
            "is_day": 1,
            "weather_code": 0,
            "wind_speed_10m": 21.6,
            "wind_direction_10m": 315
          },
          "hourly": {
            "time": ["2026-06-20T13:00", "2026-06-20T14:00", "2026-06-20T15:00", "2026-06-20T16:00"],
            "temperature_2m": [41.0, 42.3, 43.2, 42.8],
            "weather_code": [0, 0, 2, 2],
            "is_day": [1, 1, 1, 1],
            "precipitation_probability": [0, 0, 5, 10],
            "visibility": [10000, 8000, 6000, 6000],
            "uv_index": [9.5, 10.2, 8.1, 5.4]
          },
          "daily": {
            "time": ["2026-06-20", "2026-06-21"],
            "weather_code": [0, 2],
            "temperature_2m_max": [44.0, 45.2],
            "temperature_2m_min": [29.1, 30.0],
            "sunrise": ["2026-06-20T05:05", "2026-06-21T05:05"],
            "sunset": ["2026-06-20T18:45", "2026-06-21T18:45"],
            "precipitation_probability_max": [0, 5]
          }
        }
    """.trimIndent()

    private val sampleAqiJson = """
        {
          "current": {
            "european_aqi": 68,
            "us_aqi": 112,
            "pm10": 145.6,
            "pm2_5": 38.2,
            "dust": 190.4
          }
        }
    """.trimIndent()

    private val sampleGeoJson = """
        {
          "results": [
            { "name": "Riyadh", "admin1": "Riyadh Region", "country": "Saudi Arabia", "latitude": 24.6877, "longitude": 46.7219 },
            { "name": "Jeddah", "admin1": "Makkah Region", "country": "Saudi Arabia", "latitude": 21.4858, "longitude": 39.1925 }
          ]
        }
    """.trimIndent()

    @Test
    fun parseForecastAndAqiAndRoundTrip() {
        val aqi = OpenMeteoParser.parseAirQuality(sampleAqiJson)
        assertNotNull(aqi)
        assertEquals(68, aqi!!.europeanAqi)
        assertEquals(112, aqi.usAqi)
        assertEquals(145.6, aqi.pm10!!, 0.01)
        assertEquals(38.2, aqi.pm25!!, 0.01)
        assertEquals(190.4, aqi.dust!!, 0.01)

        val wx = OpenMeteoParser.parseForecast("riyadh", sampleForecastJson, aqi, fetchedAtMillis = 12345L)
        assertEquals("Asia/Riyadh", wx.timezone)
        assertEquals(42.3, wx.current.tempC, 0.01)
        assertEquals(44.1, wx.current.feelsLikeC, 0.01)
        assertEquals(16, wx.current.humidityPercent)
        assertEquals(21.6, wx.current.windSpeedKmh, 0.01)
        assertEquals(315, wx.current.windDirectionDeg)
        assertEquals(10.2, wx.current.uvIndex, 0.01)
        assertEquals(8000.0, wx.current.visibilityMeters, 0.1)
        assertEquals("2026-06-20T05:05", wx.current.sunriseIso)
        assertEquals("2026-06-20T18:45", wx.current.sunsetIso)
        assertEquals(3, wx.hourly.size) // starts at 14:00
        assertEquals("2026-06-20T14:00", wx.hourly.first().timeIso)
        assertEquals(2, wx.daily.size)

        val json = OpenMeteoParser.serializeWeather(wx)
        val restored = OpenMeteoParser.deserializeWeather(json)
        assertNotNull(restored)
        assertEquals(wx.cityId, restored!!.cityId)
        assertEquals(wx.current.tempC, restored.current.tempC, 0.001)
        assertEquals(wx.airQuality?.dust, restored.airQuality?.dust)
        assertEquals(wx.hourly.size, restored.hourly.size)
        assertEquals(wx.daily.size, restored.daily.size)
    }

    @Test
    fun parseGeocodingResults() {
        val list = OpenMeteoParser.parseGeocoding(sampleGeoJson)
        assertEquals(2, list.size)
        assertEquals("Riyadh", list[0].name)
        assertEquals("Saudi Arabia", list[0].country)
        assertEquals("Jeddah", list[1].name)
        assertTrue(OpenMeteoParser.parseGeocoding("{}").isEmpty())
    }

    @Test
    fun parseAirQualityReturnsNullWhenEmpty() {
        assertNull(OpenMeteoParser.parseAirQuality("""{"current":{}}"""))
    }

    @Test
    fun wmoCodeMappingAndDustOverride() {
        assertEquals(WeatherIconKind.CLEAR, WeatherMath.mapWmoCode(0).iconKind)
        assertEquals(WeatherIconKind.PARTLY_CLOUDY, WeatherMath.mapWmoCode(2).iconKind)
        assertEquals(WeatherIconKind.CLOUDY, WeatherMath.mapWmoCode(3).iconKind)
        assertEquals(WeatherIconKind.FOG, WeatherMath.mapWmoCode(45).iconKind)
        assertEquals(WeatherIconKind.RAIN, WeatherMath.mapWmoCode(61).iconKind)
        assertEquals(WeatherIconKind.SNOW, WeatherMath.mapWmoCode(73).iconKind)
        assertEquals(WeatherIconKind.STORM, WeatherMath.mapWmoCode(95).iconKind)
        // High airborne dust overrides dry clear/cloudy sky
        val dusty = WeatherMath.mapWmoCode(0, dustUgM3 = 180.0)
        assertEquals(WeatherIconKind.DUST, dusty.iconKind)
        assertEquals("wx_dust", dusty.labelKey)
        // Storm stays storm even if dust is high
        assertEquals(WeatherIconKind.STORM, WeatherMath.mapWmoCode(95, dustUgM3 = 180.0).iconKind)
    }

    @Test
    fun cityNameFallbackGuardWithin25Km() {
        // Geocoder fails (null) within ~5 km -> MUST preserve cached city name
        val near = WeatherMath.resolveCityName(
            geocodedName = null,
            cachedName = "Riyadh",
            cachedLat = 24.7136,
            cachedLon = 46.6753,
            newLat = 24.7500,
            newLon = 46.7000,
        )
        assertEquals("Riyadh", near)

        // Geocoder returns raw coordinates within 25 km -> MUST preserve cached city name
        val coordsReturn = WeatherMath.resolveCityName(
            geocodedName = "24.75, 46.70",
            cachedName = "الرياض",
            cachedLat = 24.7136,
            cachedLon = 46.6753,
            newLat = 24.7500,
            newLon = 46.7000,
        )
        assertEquals("الرياض", coordsReturn)

        // Valid geocode name always wins
        val fresh = WeatherMath.resolveCityName(
            geocodedName = "Diriyah",
            cachedName = "Riyadh",
            cachedLat = 24.7136,
            cachedLon = 46.6753,
            newLat = 24.7500,
            newLon = 46.7000,
        )
        assertEquals("Diriyah", fresh)

        // Beyond 25 km and Geocoder failed -> falls back to formatted coordinates
        val far = WeatherMath.resolveCityName(
            geocodedName = null,
            cachedName = "Riyadh",
            cachedLat = 24.7136,
            cachedLon = 46.6753,
            newLat = 21.4858,
            newLon = 39.1925,
        )
        assertTrue(WeatherMath.looksLikeCoordinates(far))
        assertFalse(far == "Riyadh")
    }

    @Test
    fun unitConversionsCompassAndNumerals() {
        assertEquals(32.0, WeatherMath.celsiusToFahrenheit(0.0), 0.01)
        assertEquals(104.0, WeatherMath.celsiusToFahrenheit(40.0), 0.01)
        assertEquals("40°", WeatherMath.formatTempValue(40.0, TempUnit.CELSIUS, NumeralStyle.WESTERN))
        assertEquals("٤٠°", WeatherMath.formatTempValue(40.0, TempUnit.CELSIUS, NumeralStyle.ARABIC_INDIC))
        assertEquals("104°F", WeatherMath.formatTempWithUnit(40.0, TempUnit.FAHRENHEIT, NumeralStyle.WESTERN))

        assertEquals(10.0, WeatherMath.kmhToMs(36.0), 0.01)
        assertEquals("36", WeatherMath.formatWindValue(36.0, WindUnit.KMH, NumeralStyle.WESTERN))
        assertEquals("١٠.٠", WeatherMath.formatWindValue(36.0, WindUnit.MS, NumeralStyle.ARABIC_INDIC))

        assertEquals(0, WeatherMath.compassIndex(0))
        assertEquals(0, WeatherMath.compassIndex(355))
        assertEquals(2, WeatherMath.compassIndex(90))
        assertEquals(4, WeatherMath.compassIndex(180))
        assertEquals(7, WeatherMath.compassIndex(315))

        assertEquals(3, WeatherMath.dustRiskLevel(350.0, 100.0))
        assertEquals(2, WeatherMath.dustRiskLevel(140.0, 80.0))
        assertEquals(1, WeatherMath.dustRiskLevel(50.0, 40.0))
        assertEquals(0, WeatherMath.dustRiskLevel(10.0, 15.0))

        val (s, e) = WeatherMath.rangeBarBounds(25.0, 35.0, 20.0, 40.0)
        assertEquals(0.25f, s, 0.001f)
        assertEquals(0.75f, e, 0.001f)
    }

    @Test
    fun englishAndArabicStringsParity() {
        fun readKeys(path: String): Set<String> {
            val file = File(path)
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            val keys = mutableSetOf<String>()
            for (i in 0 until nodes.length) {
                val el = nodes.item(i)
                keys.add(el.attributes.getNamedItem("name").nodeValue)
            }
            return keys
        }

        val enPath = if (File("src/main/res/values/strings.xml").exists()) "src/main/res/values/strings.xml" else "app/src/main/res/values/strings.xml"
        val arPath = if (File("src/main/res/values-ar/strings.xml").exists()) "src/main/res/values-ar/strings.xml" else "app/src/main/res/values-ar/strings.xml"

        val enKeys = readKeys(enPath)
        val arKeys = readKeys(arPath)
        val missingInAr = enKeys - arKeys
        val extraInAr = arKeys - enKeys
        assertTrue("Missing in values-ar/strings.xml: $missingInAr", missingInAr.isEmpty())
        assertTrue("Extra in values-ar/strings.xml: $extraInAr", extraInAr.isEmpty())
    }

    @Test
    fun comfortAdvisoryThresholds() {
        val severeDust = WeatherAstronomy.computeComfortAdvisory(feelsLikeC = 45.0, uvIndex = 11.0, humidityPercent = 20, pm10 = 280.0)
        assertEquals("adv_severe_dust_title", severeDust.titleKey)
        assertEquals(3, severeDust.severity)

        val highDust = WeatherAstronomy.computeComfortAdvisory(feelsLikeC = 32.0, uvIndex = 5.0, humidityPercent = 25, pm10 = 165.0)
        assertEquals("adv_high_dust_title", highDust.titleKey)
        assertEquals(2, highDust.severity)

        val extremeHeat = WeatherAstronomy.computeComfortAdvisory(feelsLikeC = 44.5, uvIndex = 9.0, humidityPercent = 18, pm10 = 20.0)
        assertEquals("adv_extreme_heat_title", extremeHeat.titleKey)
        assertEquals(3, extremeHeat.severity)

        val highHeat = WeatherAstronomy.computeComfortAdvisory(feelsLikeC = 39.0, uvIndex = 7.0, humidityPercent = 25, pm10 = 15.0)
        assertEquals("adv_high_heat_title", highHeat.titleKey)
        assertEquals(2, highHeat.severity)

        val extremeUv = WeatherAstronomy.computeComfortAdvisory(feelsLikeC = 31.0, uvIndex = 10.5, humidityPercent = 30, pm10 = 10.0)
        assertEquals("adv_extreme_uv_title", extremeUv.titleKey)

        val rain = WeatherAstronomy.computeComfortAdvisory(feelsLikeC = 22.0, uvIndex = 3.0, humidityPercent = 80, pm10 = 10.0, precipProbPercent = 75)
        assertEquals("adv_rain_title", rain.titleKey)

        val pleasant = WeatherAstronomy.computeComfortAdvisory(feelsLikeC = 24.0, uvIndex = 4.0, humidityPercent = 40, pm10 = 18.0, dust = 10.0)
        assertEquals("adv_pleasant_title", pleasant.titleKey)
        assertEquals(0, pleasant.severity)
    }

    @Test
    fun sunArcProgressClampingAndDaylight() {
        val before = WeatherAstronomy.computeSunArc("2026-06-20T05:00", "2026-06-20T19:00", "2026-06-20T03:00")
        assertEquals(0f, before.progress, 0.001f)
        assertFalse(before.isDaylight)
        assertEquals(840, before.daylightMinutes)

        val midday = WeatherAstronomy.computeSunArc("2026-06-20T05:00", "2026-06-20T19:00", "2026-06-20T12:00")
        assertEquals(0.5f, midday.progress, 0.001f)
        assertTrue(midday.isDaylight)
        assertEquals(420, midday.remainingMinutes)

        val after = WeatherAstronomy.computeSunArc("2026-06-20T05:00", "2026-06-20T19:00", "2026-06-20T22:30")
        assertEquals(1f, after.progress, 0.001f)
        assertFalse(after.isDaylight)
        assertEquals(0, after.remainingMinutes)

        assertEquals("14h 0m", WeatherAstronomy.formatDuration(840, "h", "m", NumeralStyle.WESTERN))
        assertEquals("١٤س ٠د", WeatherAstronomy.formatDuration(840, "س", "د", NumeralStyle.ARABIC_INDIC))
    }

    @Test
    fun moonPhaseCalculation() {
        // Exact reference new moon: 2000-01-06T18:14:00Z
        val newMoon = WeatherAstronomy.computeMoonPhase(947182440000L)
        assertEquals("moon_new", newMoon.phaseKey)
        assertEquals(0, newMoon.illuminationPercent)
        assertTrue(newMoon.isWaxing)

        // Half a synodic month later (~14.765 days) -> Full Moon
        val fullMoonMs = 947182440000L + (29.53058867 * 0.5 * 86_400_000.0).toLong()
        val fullMoon = WeatherAstronomy.computeMoonPhase(fullMoonMs)
        assertEquals("moon_full", fullMoon.phaseKey)
        assertEquals(100, fullMoon.illuminationPercent)

        // Quarter synodic month later -> First Quarter (~50%)
        val firstQMs = 947182440000L + (29.53058867 * 0.25 * 86_400_000.0).toLong()
        val firstQ = WeatherAstronomy.computeMoonPhase(firstQMs)
        assertEquals("moon_first_quarter", firstQ.phaseKey)
        assertTrue(firstQ.illuminationPercent in 48..52)
    }

    @Test
    fun alertTriggersAndCooldown() {
        val wx = CityWeather(
            cityId = "riyadh",
            fetchedAtMillis = 1000L,
            timezone = "Asia/Riyadh",
            current = CurrentWeather(35.0, 38.0, 25, 18.0, 315, 0, true, 8.0, 5000.0, "2026-06-20T05:05", "2026-06-20T18:45", 40.0, 28.0, "2026-06-20T12:00"),
            hourly = listOf(
                HourlyForecast("2026-06-20T12:00", 35.0, 0, true, 10),
                HourlyForecast("2026-06-20T13:00", 36.0, 61, true, 72),
            ),
            daily = listOf(DailyForecast("2026-06-20", 61, 40.0, 28.0, 72, "2026-06-20T05:05", "2026-06-20T18:45")),
            airQuality = AirQuality(70, 130, 180.0, 42.0, 200.0),
        )
        val now = 10_000_000L
        val fired = WeatherAstronomy.evaluateAlertTriggers(wx, now, lastDustAlertMillis = 0L, lastRainAlertMillis = 0L)
        assertTrue(fired.shouldNotifyDust)
        assertTrue(fired.shouldNotifyRain)

        // Within 6-hour cooldown -> suppressed
        val recent = now - 60_000L
        val cooled = WeatherAstronomy.evaluateAlertTriggers(wx, now, lastDustAlertMillis = recent, lastRainAlertMillis = recent)
        assertFalse(cooled.shouldNotifyDust)
        assertFalse(cooled.shouldNotifyRain)
    }

    @Test
    fun hourlyMarkerFraction() {
        val hourly = listOf(
            HourlyForecast("2026-06-20T04:00", 28.0, 0, false, 0),
            HourlyForecast("2026-06-20T05:00", 29.0, 0, false, 0),
            HourlyForecast("2026-06-20T06:00", 30.0, 0, true, 0),
            HourlyForecast("2026-06-20T07:00", 32.0, 0, true, 0),
        )
        val frac = WeatherAstronomy.markerFractionInHourly("2026-06-20T05:30", hourly)
        assertNotNull(frac)
        assertEquals(0.5f, frac!!, 0.01f)
        assertNull(WeatherAstronomy.markerFractionInHourly("2026-06-20T18:30", hourly))
    }

    @Test
    fun parsePastDaysYesterdayDeltaAndPressureTrend() {
        val json = """
            {
              "timezone": "Asia/Riyadh",
              "utc_offset_seconds": 10800,
              "current": {
                "time": "2026-06-20T14:00",
                "temperature_2m": 40.0,
                "relative_humidity_2m": 20,
                "apparent_temperature": 42.0,
                "is_day": 1,
                "weather_code": 0,
                "wind_speed_10m": 18.0,
                "wind_direction_10m": 300,
                "wind_gusts_10m": 31.0,
                "dew_point_2m": 12.5,
                "pressure_msl": 1010.0,
                "cloud_cover": 15,
                "precipitation": 0.4
              },
              "hourly": {
                "time": ["2026-06-19T14:00", "2026-06-20T11:00", "2026-06-20T12:00", "2026-06-20T13:00", "2026-06-20T14:00", "2026-06-20T15:00"],
                "temperature_2m": [43.0, 36.0, 37.5, 39.0, 40.0, 41.0],
                "apparent_temperature": [45.0, 37.0, 39.0, 41.0, 42.0, 43.0],
                "relative_humidity_2m": [18, 25, 22, 21, 20, 19],
                "weather_code": [0, 0, 0, 0, 0, 2],
                "is_day": [1, 1, 1, 1, 1, 1],
                "precipitation_probability": [0, 0, 0, 0, 10, 20],
                "precipitation": [0.0, 0.0, 0.0, 0.0, 0.4, 0.8],
                "uv_index": [9.0, 7.0, 8.5, 9.5, 10.0, 8.0],
                "wind_speed_10m": [15.0, 14.0, 16.0, 17.0, 18.0, 20.0],
                "wind_gusts_10m": [25.0, 22.0, 26.0, 29.0, 31.0, 34.0],
                "cloud_cover": [5, 10, 10, 12, 15, 30],
                "pressure_msl": [1011.0, 1012.5, 1011.8, 1011.0, 1010.0, 1009.5]
              },
              "daily": {
                "time": ["2026-06-19", "2026-06-20", "2026-06-21"],
                "weather_code": [0, 0, 2],
                "temperature_2m_max": [44.0, 41.5, 42.0],
                "temperature_2m_min": [28.0, 27.0, 28.0],
                "apparent_temperature_max": [45.0, 43.0, 43.5],
                "apparent_temperature_min": [27.0, 26.0, 27.0],
                "uv_index_max": [11.0, 10.5, 10.0],
                "wind_speed_10m_max": [22.0, 24.0, 20.0],
                "wind_gusts_10m_max": [36.0, 38.0, 32.0],
                "precipitation_sum": [0.0, 1.2, 0.0],
                "sunrise": ["2026-06-19T05:05", "2026-06-20T05:05", "2026-06-21T05:05"],
                "sunset": ["2026-06-19T18:45", "2026-06-20T18:45", "2026-06-21T18:45"],
                "precipitation_probability_max": [0, 20, 5]
              }
            }
        """.trimIndent()

        val wx = OpenMeteoParser.parseForecast("riyadh", json)
        assertEquals(10800, wx.utcOffsetSeconds)
        assertEquals(2, wx.daily.size) // past day filtered out
        assertEquals("2026-06-20", wx.daily.first().dateIso)
        assertEquals(-3.0, wx.current.yesterdayTempDeltaC!!, 0.01) // 40 - 43
        assertEquals(PressureTrend.FALLING, wx.current.pressureTrend) // 1010 - 1012.5 = -2.5
        assertEquals(12.5, wx.current.dewPointC, 0.01)
        assertEquals(31.0, wx.current.windGustsKmh, 0.01)
        assertEquals(15, wx.current.cloudCoverPercent)
        assertEquals(0.4, wx.current.precipMm, 0.01)
        assertEquals(2, wx.extendedHourly.size)
        assertEquals(1.2, wx.daily.first().precipSumMm, 0.01)
    }

    @Test
    fun parseHourlyAqiAndLegacyCacheCompatibility() {
        val aqiJson = """
            {
              "current": { "european_aqi": 40, "us_aqi": 80, "pm10": 60.0, "pm2_5": 20.0, "dust": 55.0, "ozone": 92.4, "nitrogen_dioxide": 18.2, "time": "2026-06-20T12:00" },
              "hourly": {
                "time": ["2026-06-20T11:00", "2026-06-20T12:00", "2026-06-20T13:00"],
                "us_aqi": [70, 80, 120],
                "pm10": [50.0, 60.0, 140.0],
                "pm2_5": [18.0, 20.0, 35.0],
                "dust": [40.0, 55.0, 165.0]
              }
            }
        """.trimIndent()
        val aqi = OpenMeteoParser.parseAirQuality(aqiJson)
        assertNotNull(aqi)
        assertEquals(92.4, aqi!!.ozone!!, 0.01)
        assertEquals(18.2, aqi.nitrogenDioxide!!, 0.01)
        assertEquals(2, aqi.hourly.size)
        val peak = WeatherAstronomy.computeDustPeak(aqi)
        assertNotNull(peak)
        assertTrue(peak!!.isElevated)
        assertEquals("2026-06-20T13:00", peak.timeIso)

        // Legacy v0.2.0 cached JSON without any new fields must still deserialize cleanly
        val legacyJson = """
            {
              "cityId": "riyadh",
              "fetchedAtMillis": 1000,
              "timezone": "Asia/Riyadh",
              "current": {
                "tempC": 38.0, "feelsLikeC": 40.0, "humidityPercent": 20, "windSpeedKmh": 15.0,
                "windDirectionDeg": 180, "weatherCode": 0, "isDay": true, "uvIndex": 9.0,
                "visibilityMeters": 10000.0, "sunriseIso": "05:05", "sunsetIso": "18:45",
                "todayHighC": 42.0, "todayLowC": 27.0, "timeIso": "2026-06-20T12:00"
              },
              "hourly": [
                {"timeIso": "2026-06-20T12:00", "tempC": 38.0, "weatherCode": 0, "isDay": true, "precipProbPercent": 0}
              ],
              "daily": [
                {"dateIso": "2026-06-20", "weatherCode": 0, "highC": 42.0, "lowC": 27.0, "precipProbPercent": 0}
              ]
            }
        """.trimIndent()
        val restored = OpenMeteoParser.deserializeWeather(legacyJson)
        assertNotNull(restored)
        assertEquals(38.0, restored!!.current.tempC, 0.01)
        assertEquals(PressureTrend.STEADY, restored.current.pressureTrend)
        assertNull(restored.current.yesterdayTempDeltaC)
        assertEquals(1, restored.extendedHourly.size)
    }

    @Test
    fun v030MathAndFormattingHelpers() {
        assertEquals(62.14, WeatherMath.kmhToMph(100.0), 0.05)
        assertEquals("62", WeatherMath.formatWindValue(100.0, WindUnit.MPH, NumeralStyle.WESTERN))
        assertEquals(29.92, WeatherMath.hpaToInHg(1013.2), 0.02)
        assertEquals("1013", WeatherMath.formatPressureValue(1013.2, PressureUnit.HPA, NumeralStyle.WESTERN))
        assertEquals("29.92", WeatherMath.formatPressureValue(1013.2, PressureUnit.INHG, NumeralStyle.WESTERN))
        assertEquals("0", WeatherMath.formatPrecipMm(0.0, NumeralStyle.WESTERN))
        assertEquals("1.5", WeatherMath.formatPrecipMm(1.5, NumeralStyle.WESTERN))
        assertEquals("dp_dry", WeatherMath.dewPointComfortKey(8.0))
        assertEquals("dp_muggy", WeatherMath.dewPointComfortKey(23.0))
        assertEquals("wind_calm", WeatherMath.beaufortKey(2.0))
        assertEquals("wind_strong", WeatherMath.beaufortKey(55.0))
        assertEquals("vis_excellent", WeatherMath.visibilityStatusKey(12000.0))
        assertEquals("vis_poor", WeatherMath.visibilityStatusKey(1500.0))
        // 12:00 UTC + 3h (10800s) = 15:00
        assertEquals("15:00", WeatherMath.formatCityLocalTime(12L * 3600L * 1000L, 10800, NumeralStyle.WESTERN))
        val share = WeatherMath.formatShareSummary("Riyadh", "Clear", "38°C", "40°", "42°", "28°", "18%", "15 km/h", "Good (30)", false)
        assertTrue(share.contains("Riyadh"))
        assertTrue(share.contains("Sahl Weather"))
    }

    @Test
    fun activityAdvisorBestWindowSolarAndHeatAlert() {
        val hours = listOf(
            HourlyForecast("2026-06-20T12:00", 42.0, 0, true, 0, feelsLikeC = 45.0, uvIndex = 11.0, windSpeedKmh = 20.0),
            HourlyForecast("2026-06-20T13:00", 43.0, 0, true, 0, feelsLikeC = 46.0, uvIndex = 10.5, windSpeedKmh = 22.0),
            HourlyForecast("2026-06-20T14:00", 43.0, 0, true, 0, feelsLikeC = 45.5, uvIndex = 9.0, windSpeedKmh = 24.0),
            HourlyForecast("2026-06-20T19:00", 30.0, 0, false, 0, feelsLikeC = 30.0, uvIndex = 0.0, windSpeedKmh = 10.0, cloudCoverPercent = 10),
            HourlyForecast("2026-06-20T20:00", 28.0, 0, false, 0, feelsLikeC = 28.0, uvIndex = 0.0, windSpeedKmh = 8.0, cloudCoverPercent = 10),
            HourlyForecast("2026-06-20T21:00", 27.0, 0, false, 0, feelsLikeC = 27.0, uvIndex = 0.0, windSpeedKmh = 8.0, cloudCoverPercent = 10),
        )
        val best = WeatherAstronomy.computeBestOutdoorWindow(hours)
        assertNotNull(best)
        assertEquals("2026-06-20T19:00", best!!.startIso)
        assertEquals("2026-06-20T21:00", best.endIso)

        val wx = CityWeather(
            cityId = "riyadh",
            fetchedAtMillis = 947182440000L, // new moon
            timezone = "Asia/Riyadh",
            current = CurrentWeather(42.0, 45.0, 18, 12.0, 315, 0, true, 10.0, 12000.0, "2026-06-20T05:00", "2026-06-20T19:00", 43.0, 27.0, "2026-06-20T12:00"),
            hourly = hours,
            daily = listOf(DailyForecast("2026-06-20", 0, 43.0, 27.0, 0, "2026-06-20T05:00", "2026-06-20T19:00")),
            airQuality = AirQuality(25, 45, 25.0, 10.0, 15.0),
        )
        val outlooks = WeatherAstronomy.computeActivityOutlooks(wx)
        assertEquals(4, outlooks.size)
        assertEquals(ActivityRating.POOR, outlooks.first { it.kind == "exercise" }.rating)
        assertEquals(ActivityRating.GOOD, outlooks.first { it.kind == "car_wash" }.rating)
        assertEquals(ActivityRating.GOOD, outlooks.first { it.kind == "stargazing" }.rating)

        val sun = WeatherAstronomy.computeSunArc("2026-06-20T05:00", "2026-06-20T19:00", "2026-06-20T12:00")
        assertEquals("12:00", sun.solarNoonTime)
        assertEquals("18:10", sun.goldenHourTime)
        assertEquals("04:34", sun.firstLightTime)
        assertEquals("19:26", sun.lastLightTime)

        val heat = WeatherAstronomy.evaluateAlertTriggers(wx, 10_000_000L, 0L, 0L, lastHeatAlertMillis = 0L)
        assertTrue(heat.shouldNotifyHeat)
        val heatCooled = WeatherAstronomy.evaluateAlertTriggers(wx, 10_000_000L, 0L, 0L, lastHeatAlertMillis = 9_990_000L)
        assertFalse(heatCooled.shouldNotifyHeat)
    }

    @Test
    fun schedulingHelpersAndQuietHours() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val base = java.util.Calendar.getInstance(utc).apply {
            set(2026, java.util.Calendar.JUNE, 20, 6, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Same-day future (07:00)
        val sameDay = WeatherAstronomy.computeNextDailyTriggerMillis(base, 7, 0, utc)
        assertEquals(base + 30L * 60L * 1000L, sameDay)

        // Half-hour precision (07:30)
        val halfHour = WeatherAstronomy.computeNextDailyTriggerMillis(base, 7, 30, utc)
        assertEquals(base + 60L * 60L * 1000L, halfHour)

        // Past-time -> next day (06:00)
        val nextDay = WeatherAstronomy.computeNextDailyTriggerMillis(base, 6, 0, utc)
        assertEquals(base + (23L * 60L + 30L) * 60L * 1000L, nextDay)

        // 30s grace boundary (at 06:29:40 targeting 06:30:00 -> only 20s away -> advances to tomorrow)
        val withinGrace = base - 20_000L
        val graceTrigger = WeatherAstronomy.computeNextDailyTriggerMillis(withinGrace, 6, 30, utc)
        assertEquals(base + 24L * 60L * 60L * 1000L, graceTrigger)

        // Catch-up checks
        val at0800 = base + 90L * 60L * 1000L
        assertTrue(WeatherAstronomy.shouldCatchUpDailyBriefing(at0800, 7, 0, null, "2026-06-20", 240, utc))
        assertFalse(WeatherAstronomy.shouldCatchUpDailyBriefing(at0800, 7, 0, "2026-06-20", "2026-06-20", 240, utc))
        assertFalse(WeatherAstronomy.shouldCatchUpDailyBriefing(base, 7, 0, null, "2026-06-20", 240, utc))
        val tooLate = base + 6L * 60L * 60L * 1000L
        assertFalse(WeatherAstronomy.shouldCatchUpDailyBriefing(tooLate, 7, 0, null, "2026-06-20", 240, utc))

        // Quiet hours (23:00 .. 06:00)
        assertTrue(WeatherAstronomy.isInQuietHours(23))
        assertTrue(WeatherAstronomy.isInQuietHours(0))
        assertTrue(WeatherAstronomy.isInQuietHours(2))
        assertTrue(WeatherAstronomy.isInQuietHours(5))
        assertFalse(WeatherAstronomy.isInQuietHours(6))
        assertFalse(WeatherAstronomy.isInQuietHours(14))
        assertFalse(WeatherAstronomy.isInQuietHours(22))

        // Tomorrow delta
        val days = listOf(
            DailyForecast("2026-06-20", 0, 42.0, 28.0, 0, "05:00", "19:00"),
            DailyForecast("2026-06-21", 0, 39.5, 27.0, 0, "05:00", "19:00"),
        )
        assertEquals(-2.5, WeatherAstronomy.computeTomorrowDeltaC(days)!!, 0.01)
        assertNull(WeatherAstronomy.computeTomorrowDeltaC(days.take(1)))
    }

    @Test
    fun expandedAlertTriggersDustStormUvWindAndQuietHours() {
        val wx = CityWeather(
            cityId = "riyadh",
            fetchedAtMillis = 1000L,
            timezone = "Asia/Riyadh",
            current = CurrentWeather(
                tempC = 34.0, feelsLikeC = 45.0, humidityPercent = 20, windSpeedKmh = 25.0,
                windDirectionDeg = 315, weatherCode = 0, isDay = true, uvIndex = 9.0,
                visibilityMeters = 5000.0, sunriseIso = "2026-06-20T05:00", sunsetIso = "2026-06-20T19:00",
                todayHighC = 40.0, todayLowC = 28.0, timeIso = "2026-06-20T12:00", windGustsKmh = 35.0,
            ),
            hourly = listOf(
                HourlyForecast("2026-06-20T12:00", 34.0, 0, true, 10, uvIndex = 9.0, windGustsKmh = 40.0),
                HourlyForecast("2026-06-20T13:00", 35.0, 95, true, 25, uvIndex = 11.2, windGustsKmh = 62.0),
            ),
            daily = listOf(DailyForecast("2026-06-20", 0, 40.0, 28.0, 20, "05:00", "19:00")),
            airQuality = AirQuality(
                europeanAqi = 80, usAqi = 150, pm10 = 100.0, pm25 = 40.0, dust = 135.0,
                hourly = listOf(
                    HourlyAirQuality("2026-06-20T12:00", 150, 100.0, 40.0, 135.0),
                    HourlyAirQuality("2026-06-20T14:00", 220, 260.0, 70.0, 320.0),
                ),
            ),
        )
        val now = 20_000_000L

        // Active daytime: all 5 trigger
        val day = WeatherAstronomy.evaluateAlertTriggers(wx, now, 0L, 0L, inQuietHours = false)
        assertTrue(day.shouldNotifyDust)
        assertTrue(day.isSevereDust)
        assertEquals("2026-06-20T14:00", day.dustPeakTimeIso)
        assertTrue(day.shouldNotifyRain)
        assertTrue(day.isThunderstorm)
        assertEquals("2026-06-20T13:00", day.rainPeakTimeIso)
        assertTrue(day.shouldNotifyHeat)
        assertTrue(day.shouldNotifyUv)
        assertEquals("2026-06-20T13:00", day.uvPeakTimeIso)
        assertTrue(day.shouldNotifyWind)
        assertEquals("2026-06-20T13:00", day.windPeakTimeIso)

        // Quiet hours: severe dust and thunderstorm bypass, heat/UV/wind suppressed
        val quiet = WeatherAstronomy.evaluateAlertTriggers(wx, now, 0L, 0L, inQuietHours = true)
        assertTrue(quiet.shouldNotifyDust)
        assertTrue(quiet.shouldNotifyRain)
        assertFalse(quiet.shouldNotifyHeat)
        assertFalse(quiet.shouldNotifyUv)
        assertFalse(quiet.shouldNotifyWind)

        // Non-severe dust + non-storm rain during quiet hours -> suppressed
        val mildWx = wx.copy(
            hourly = listOf(HourlyForecast("2026-06-20T13:00", 35.0, 61, true, 70)),
            airQuality = AirQuality(70, 120, 160.0, 35.0, 140.0),
        )
        val mildQuiet = WeatherAstronomy.evaluateAlertTriggers(mildWx, now, 0L, 0L, inQuietHours = true)
        assertFalse(mildQuiet.shouldNotifyDust)
        assertFalse(mildQuiet.shouldNotifyRain)

        // Independent cooldowns for UV and Wind
        val cooledUvWind = WeatherAstronomy.evaluateAlertTriggers(
            wx, now, 0L, 0L, lastUvAlertMillis = now - 60_000L, lastWindAlertMillis = now - 60_000L,
        )
        assertFalse(cooledUvWind.shouldNotifyUv)
        assertFalse(cooledUvWind.shouldNotifyWind)
        assertTrue(cooledUvWind.shouldNotifyHeat)
    }
}
