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
}
