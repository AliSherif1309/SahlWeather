package com.sahl.weather

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Pure platform networking (HttpURLConnection + org.json), offline forecast caching,
 * multi-city storage, popular bilingual Gulf/World cities, and optional GPS detection.
 */
object WeatherRepository {
    private const val PREFS_DATA = "sahl_weather_data"
    private const val KEY_CITIES = "saved_cities"
    private const val KEY_ACTIVE_CITY = "active_city_id"
    private const val KEY_CACHE_PREFIX = "cache_wx_"
    private const val KEY_GPS_CACHE_NAME_EN = "gps_name_en"
    private const val KEY_GPS_CACHE_NAME_AR = "gps_name_ar"
    private const val KEY_GPS_CACHE_LAT = "gps_lat"
    private const val KEY_GPS_CACHE_LON = "gps_lon"
    private const val MAX_BYTES = 2 * 1024 * 1024

    val DEFAULT_CITY = SavedCity(
        id = "riyadh_default",
        nameEn = "Riyadh",
        nameAr = "الرياض",
        country = "Saudi Arabia",
        latitude = 24.7136,
        longitude = 46.6753,
        isGps = false,
    )

    val POPULAR_CITIES: List<SavedCity> = listOf(
        DEFAULT_CITY,
        SavedCity("pop_jeddah", "Jeddah", "جدة", "Saudi Arabia", 21.4858, 39.1925),
        SavedCity("pop_makkah", "Makkah", "مكة المكرمة", "Saudi Arabia", 21.3891, 39.8579),
        SavedCity("pop_madinah", "Madinah", "المدينة المنورة", "Saudi Arabia", 24.5247, 39.5692),
        SavedCity("pop_dammam", "Dammam", "الدمام", "Saudi Arabia", 26.4207, 50.0888),
        SavedCity("pop_abha", "Abha", "أبها", "Saudi Arabia", 18.2164, 42.5053),
        SavedCity("pop_dubai", "Dubai", "دبي", "UAE", 25.2048, 55.2708),
        SavedCity("pop_doha", "Doha", "الدوحة", "Qatar", 25.2854, 51.5310),
        SavedCity("pop_kuwait", "Kuwait City", "الكويت", "Kuwait", 29.3759, 47.9774),
        SavedCity("pop_muscat", "Muscat", "مسقط", "Oman", 23.5880, 58.3829),
        SavedCity("pop_manama", "Manama", "المنامة", "Bahrain", 26.2285, 50.5860),
        SavedCity("pop_cairo", "Cairo", "القاهرة", "Egypt", 30.0444, 31.2357),
        SavedCity("pop_amman", "Amman", "عمّان", "Jordan", 31.9454, 35.9284),
        SavedCity("pop_istanbul", "Istanbul", "إسطنبول", "Turkey", 41.0082, 28.9784),
        SavedCity("pop_london", "London", "لندن", "UK", 51.5072, -0.1276),
        SavedCity("pop_tokyo", "Tokyo", "طوكيو", "Japan", 35.6762, 139.6503),
    )

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS_DATA, Context.MODE_PRIVATE)

    fun loadCities(c: Context): List<SavedCity> {
        val raw = prefs(c).getString(KEY_CITIES, null) ?: return listOf(DEFAULT_CITY)
        return runCatching {
            val arr = JSONArray(raw)
            val list = (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                SavedCity(
                    id = o.getString("id"),
                    nameEn = o.optString("nameEn"),
                    nameAr = o.optString("nameAr"),
                    country = o.optString("country"),
                    latitude = o.getDouble("latitude"),
                    longitude = o.getDouble("longitude"),
                    isGps = o.optBoolean("isGps", false),
                )
            }
            if (list.isEmpty()) listOf(DEFAULT_CITY) else list
        }.getOrDefault(listOf(DEFAULT_CITY))
    }

    fun saveCities(c: Context, cities: List<SavedCity>) {
        val arr = JSONArray()
        for (city in cities) {
            arr.put(JSONObject().apply {
                put("id", city.id)
                put("nameEn", city.nameEn)
                put("nameAr", city.nameAr)
                put("country", city.country)
                put("latitude", city.latitude)
                put("longitude", city.longitude)
                put("isGps", city.isGps)
            })
        }
        prefs(c).edit().putString(KEY_CITIES, arr.toString()).apply()
    }

    fun activeCityId(c: Context): String {
        val cities = loadCities(c)
        val stored = prefs(c).getString(KEY_ACTIVE_CITY, null)
        return if (stored != null && cities.any { it.id == stored }) stored else cities.first().id
    }

    fun setActiveCityId(c: Context, id: String) {
        prefs(c).edit().putString(KEY_ACTIVE_CITY, id).apply()
    }

    fun loadCachedWeather(c: Context, cityId: String): CityWeather? {
        val raw = prefs(c).getString(KEY_CACHE_PREFIX + cityId, null) ?: return null
        return OpenMeteoParser.deserializeWeather(raw)
    }

    fun saveCachedWeather(c: Context, weather: CityWeather) {
        val json = OpenMeteoParser.serializeWeather(weather)
        prefs(c).edit().putString(KEY_CACHE_PREFIX + weather.cityId, json).apply()
    }

    fun removeCity(c: Context, cityId: String): List<SavedCity> {
        val remaining = loadCities(c).filterNot { it.id == cityId }
        val finalList = if (remaining.isEmpty()) listOf(DEFAULT_CITY) else remaining
        saveCities(c, finalList)
        prefs(c).edit().remove(KEY_CACHE_PREFIX + cityId).apply()
        if (activeCityId(c) !in finalList.map { it.id }) {
            setActiveCityId(c, finalList.first().id)
        }
        return finalList
    }

    /** Moves a city one slot upward in saved order, keeping GPS pinned at index 0 if present. */
    fun moveCityUp(c: Context, cityId: String): List<SavedCity> {
        val list = loadCities(c).toMutableList()
        val idx = list.indexOfFirst { it.id == cityId }
        val minIdx = if (list.firstOrNull()?.isGps == true) 1 else 0
        if (idx > minIdx) {
            val item = list.removeAt(idx)
            list.add(idx - 1, item)
            saveCities(c, list)
        }
        return list
    }

    fun addOrSelectCity(c: Context, city: SavedCity): Pair<List<SavedCity>, Boolean> {
        val current = loadCities(c).toMutableList()
        val existing = current.firstOrNull {
            !it.isGps && WeatherMath.haversineKm(it.latitude, it.longitude, city.latitude, city.longitude) < 5.0
        }
        if (existing != null) {
            setActiveCityId(c, existing.id)
            return current to false
        }
        current.add(city)
        saveCities(c, current)
        setActiveCityId(c, city.id)
        return current to true
    }

    fun hasLocationPermission(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Reads best cached/last-known device location and resolves city name in EN and AR
     * using the 25 km fallback guard so a failed Geocoder NEVER overwrites a valid city name.
     */
    @Suppress("MissingPermission")
    fun detectGpsCity(c: Context): SavedCity? {
        if (!hasLocationPermission(c)) return null
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        val loc = best ?: return null
        val lat = loc.latitude
        val lon = loc.longitude

        val p = prefs(c)
        val cachedNameEn = p.getString(KEY_GPS_CACHE_NAME_EN, null)
        val cachedNameAr = p.getString(KEY_GPS_CACHE_NAME_AR, null)
        val cachedLat = if (p.contains(KEY_GPS_CACHE_LAT)) p.getString(KEY_GPS_CACHE_LAT, null)?.toDoubleOrNull() else null
        val cachedLon = if (p.contains(KEY_GPS_CACHE_LON)) p.getString(KEY_GPS_CACHE_LON, null)?.toDoubleOrNull() else null

        val geoEn = reverseGeocodeCity(c, lat, lon, Locale.ENGLISH)
        val geoAr = reverseGeocodeCity(c, lat, lon, Locale("ar"))

        val resolvedEn = WeatherMath.resolveCityName(geoEn, cachedNameEn, cachedLat, cachedLon, lat, lon)
        val resolvedAr = WeatherMath.resolveCityName(geoAr, cachedNameAr, cachedLat, cachedLon, lat, lon, fallbackCoordsLabel = resolvedEn)

        if (!WeatherMath.looksLikeCoordinates(resolvedEn) || !WeatherMath.looksLikeCoordinates(resolvedAr)) {
            p.edit()
                .putString(KEY_GPS_CACHE_NAME_EN, resolvedEn)
                .putString(KEY_GPS_CACHE_NAME_AR, resolvedAr)
                .putString(KEY_GPS_CACHE_LAT, lat.toString())
                .putString(KEY_GPS_CACHE_LON, lon.toString())
                .apply()
        }

        val gpsCity = SavedCity(
            id = "gps_current",
            nameEn = resolvedEn,
            nameAr = resolvedAr,
            country = "",
            latitude = lat,
            longitude = lon,
            isGps = true,
        )

        val existing = loadCities(c).toMutableList()
        val idx = existing.indexOfFirst { it.isGps }
        if (idx >= 0) {
            existing[idx] = gpsCity
        } else {
            existing.add(0, gpsCity)
        }
        saveCities(c, existing)
        return gpsCity
    }

    @Suppress("DEPRECATION")
    private fun reverseGeocodeCity(c: Context, lat: Double, lon: Double, locale: Locale): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(c, locale)
        val addresses = if (Build.VERSION.SDK_INT >= 33) {
            var result: List<android.location.Address>? = null
            val latch = java.util.concurrent.CountDownLatch(1)
            geocoder.getFromLocation(lat, lon, 1) { list ->
                result = list
                latch.countDown()
            }
            latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
            result
        } else {
            geocoder.getFromLocation(lat, lon, 1)
        }
        val a = addresses?.firstOrNull() ?: return null
        a.locality?.takeIf { it.isNotBlank() }
            ?: a.subAdminArea?.takeIf { it.isNotBlank() }
            ?: a.adminArea?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun fetchWeather(c: Context, city: SavedCity): Result<CityWeather> = fetchWeatherInternal(c, city, 9000, parallel = false)

    fun fetchWeatherQuick(c: Context, city: SavedCity): Result<CityWeather> = fetchWeatherInternal(c, city, 4500, parallel = true)

    private fun fetchWeatherInternal(c: Context, city: SavedCity, timeoutMs: Int, parallel: Boolean): Result<CityWeather> = runCatching {
        val lat = String.format(Locale.US, "%.4f", city.latitude)
        val lon = String.format(Locale.US, "%.4f", city.longitude)

        val forecastUrl = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m,wind_direction_10m,wind_gusts_10m,dew_point_2m,pressure_msl,cloud_cover,precipitation" +
            "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,precipitation_probability,precipitation,visibility,uv_index,wind_speed_10m,wind_direction_10m,wind_gusts_10m,cloud_cover,pressure_msl" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min,sunrise,sunset,precipitation_probability_max,precipitation_sum,uv_index_max,wind_speed_10m_max,wind_gusts_10m_max" +
            "&timezone=auto&forecast_days=7&past_days=1"

        val aqiUrl = "https://air-quality-api.open-meteo.com/v1/air-quality" +
            "?latitude=$lat&longitude=$lon" +
            "&current=european_aqi,us_aqi,pm10,pm2_5,dust,ozone,nitrogen_dioxide" +
            "&hourly=us_aqi,pm10,pm2_5,dust" +
            "&timezone=auto&forecast_days=2"

        val forecastJson: String
        val aqi: AirQuality?
        if (parallel) {
            var fResult: Result<String>? = null
            var aResult: AirQuality? = null
            val latch = java.util.concurrent.CountDownLatch(2)
            val tForecast = Thread {
                try {
                    fResult = runCatching { httpGet(forecastUrl, timeoutMs) }
                } finally {
                    latch.countDown()
                }
            }
            val tAqi = Thread {
                try {
                    aResult = runCatching { OpenMeteoParser.parseAirQuality(httpGet(aqiUrl, timeoutMs)) }.getOrNull()
                } finally {
                    latch.countDown()
                }
            }
            tForecast.start()
            tAqi.start()
            latch.await((timeoutMs + 1500).toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
            forecastJson = fResult?.getOrThrow() ?: throw java.io.IOException("Forecast timeout")
            aqi = aResult
        } else {
            forecastJson = httpGet(forecastUrl, timeoutMs)
            aqi = runCatching { OpenMeteoParser.parseAirQuality(httpGet(aqiUrl, timeoutMs)) }.getOrNull()
        }
        val parsed = OpenMeteoParser.parseForecast(city.id, forecastJson, aqi)
        saveCachedWeather(c, parsed)
        parsed
    }

    fun searchCities(query: String, lang: String): Result<List<GeocodingResult>> = runCatching {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=10&language=$lang&format=json"
        OpenMeteoParser.parseGeocoding(httpGet(url, 9000))
    }

    private fun httpGet(url: String, timeoutMs: Int): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "SahlWeather-Android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > MAX_BYTES) throw java.io.IOException("Response too large")
                    out.write(buf, 0, n)
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } finally {
            conn.disconnect()
        }
    }
}
