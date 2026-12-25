package com.sahl.weather

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val REQ_LOCATION = 401

    private lateinit var p: SahlUi.Palette
    private lateinit var root: LinearLayout
    private lateinit var cityTitleView: TextView
    private lateinit var gpsIconView: ImageView
    private lateinit var dotsView: PageDotsView
    private lateinit var statusBanner: TextView
    private lateinit var contentContainer: LinearLayout
    private lateinit var scrollView: ScrollView

    private var cities: List<SavedCity> = emptyList()
    private var currentCityIndex = 0
    private val weatherMap = HashMap<String, CityWeather>()
    private val offlineSet = HashSet<String>()
    private var isRefreshing = false

    private lateinit var swipeDetector: GestureDetector

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(SahlUi.localize(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SahlUi.edgeToEdge(this)
        p = SahlUi.palette(this)

        cities = WeatherRepository.loadCities(this)
        val activeId = WeatherRepository.activeCityId(this)
        currentCityIndex = cities.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
        for (c in cities) {
            WeatherRepository.loadCachedWeather(this, c.id)?.let { weatherMap[c.id] = it }
        }

        swipeDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null || cities.size <= 1) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > abs(dy) * 1.4f && abs(dx) > SahlUi.dp(this@MainActivity, 64) && abs(vx) > 220f) {
                    val rtl = SahlUi.isArabic(this@MainActivity)
                    val goNext = if (rtl) dx > 0 else dx < 0
                    val target = if (goNext) currentCityIndex + 1 else currentCityIndex - 1
                    if (target in cities.indices) {
                        selectCity(target)
                        return true
                    }
                }
                return false
            }
        })

        buildUi()
        setContentView(root)
        SahlUi.applySystemBarAppearance(this, p)
        SahlUi.applyInsets(root)
        SahlUi.applyFont(root)

        renderCurrentCity()

        // Silently try GPS city detection if permission already granted
        if (WeatherRepository.hasLocationPermission(this)) {
            refreshGpsAndFetch()
        } else {
            refreshCity(currentCity(), silent = false)
        }

        Updater.check(this, manual = false) { res ->
            res.getOrNull()?.let { showUpdateDialog(it) }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.bg)
            layoutDirection = if (SahlUi.isArabic(this@MainActivity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }

        // Top Header Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(SahlUi.dp(this@MainActivity, 14), SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 6))
        }

        val cityPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val r = SahlUi.dp(this@MainActivity, 22)
            background = SahlUi.ripple(SahlUi.shape(p.surface, r, SahlUi.dp(this@MainActivity, 1), p.ring), p.green, r)
            setPadding(SahlUi.dp(this@MainActivity, 14), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 16), SahlUi.dp(this@MainActivity, 8))
            isClickable = true
            isFocusable = true
            setOnClickListener { showCitiesSheet() }
        }
        gpsIconView = SahlUi.icon(this, R.drawable.ic_location, p.green, 18).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = SahlUi.dp(this@MainActivity, 8)
        }
        cityTitleView = SahlUi.label(this, "", p, 16.5f, bold = true, color = p.ink).apply {
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        cityPill.addView(gpsIconView)
        cityPill.addView(cityTitleView, SahlUi.lp(0, WRAP_CONTENT, 1f))

        topBar.addView(cityPill, SahlUi.lp(0, WRAP_CONTENT, 1f, end = SahlUi.dp(this, 6)))
        topBar.addView(SahlUi.iconButton(this, R.drawable.ic_search, getString(R.string.search), p, p.ink) { showCitiesSheet() })
        topBar.addView(SahlUi.iconButton(this, R.drawable.ic_refresh, getString(R.string.refresh), p, p.ink) {
            if (WeatherRepository.hasLocationPermission(this)) refreshGpsAndFetch()
            else refreshCity(currentCity(), silent = false)
        })
        topBar.addView(SahlUi.iconButton(this, R.drawable.ic_settings, getString(R.string.settings), p, p.ink) { showSettingsSheet() })
        root.addView(topBar, SahlUi.lp())

        // Page indicator dots for multi-city swipe
        dotsView = PageDotsView(this, p)
        val dotsWrap = FrameLayout(this).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 2), 0, SahlUi.dp(this@MainActivity, 6))
            addView(dotsView, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        }
        root.addView(dotsWrap, SahlUi.lp())

        // Subtle status / offline banner
        statusBanner = SahlUi.label(this, "", p, 12.5f, bold = true, color = p.gold).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(SahlUi.dp(this@MainActivity, 14), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 14), SahlUi.dp(this@MainActivity, 6))
            background = SahlUi.shape(p.goldSoft, SahlUi.dp(this@MainActivity, 14))
            visibility = View.GONE
        }
        root.addView(statusBanner, SahlUi.lp(MATCH_PARENT, WRAP_CONTENT, start = SahlUi.dp(this, 16), end = SahlUi.dp(this, 16), bottom = SahlUi.dp(this, 6)))

        // Main Scrollable Weather Content
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(SahlUi.dp(this@MainActivity, 16), SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 16), SahlUi.dp(this@MainActivity, 28))
        }
        scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(contentContainer, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            setOnTouchListener { _, ev ->
                swipeDetector.onTouchEvent(ev)
                false
            }
        }
        root.addView(scrollView, SahlUi.lp(MATCH_PARENT, 0, 1f))
    }

    private fun currentCity(): SavedCity = cities.getOrElse(currentCityIndex) { WeatherRepository.DEFAULT_CITY }

    private fun selectCity(index: Int) {
        if (index !in cities.indices) return
        currentCityIndex = index
        val city = currentCity()
        WeatherRepository.setActiveCityId(this, city.id)
        renderCurrentCity()
        WeatherWidgetProvider.updateAll(this)
        val cached = weatherMap[city.id]
        if (cached == null || System.currentTimeMillis() - cached.fetchedAtMillis > 10 * 60 * 1000L) {
            refreshCity(city, silent = cached != null)
        }
    }

    private fun refreshGpsAndFetch() {
        io.execute {
            val gpsCity = WeatherRepository.detectGpsCity(this)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (gpsCity != null) {
                    val prevActiveId = WeatherRepository.activeCityId(this)
                    cities = WeatherRepository.loadCities(this)
                    val newIdx = cities.indexOfFirst { it.id == prevActiveId }.takeIf { it >= 0 } ?: 0
                    currentCityIndex = newIdx
                    renderCurrentCity()
                }
                refreshCity(currentCity(), silent = weatherMap.containsKey(currentCity().id))
            }
        }
    }

    private fun refreshCity(city: SavedCity, silent: Boolean) {
        if (isRefreshing) return
        isRefreshing = true
        if (!silent) showBanner(getString(R.string.loading))
        io.execute {
            val result = WeatherRepository.fetchWeather(this, city)
            mainHandler.post {
                isRefreshing = false
                if (isFinishing || isDestroyed) return@post
                result.onSuccess { w ->
                    weatherMap[city.id] = w
                    offlineSet.remove(city.id)
                    hideBanner()
                    if (currentCity().id == city.id) renderCurrentCity()
                    WeatherWidgetProvider.updateAll(this)
                }.onFailure {
                    if (weatherMap.containsKey(city.id)) {
                        offlineSet.add(city.id)
                        showBanner(getString(R.string.offline_cached))
                    } else {
                        showBanner(getString(R.string.fetch_error))
                    }
                    if (currentCity().id == city.id) renderCurrentCity()
                }
            }
        }
    }

    private fun showBanner(msg: String) {
        statusBanner.text = msg
        statusBanner.visibility = View.VISIBLE
    }

    private fun hideBanner() {
        statusBanner.visibility = View.GONE
    }

    private fun renderCurrentCity() {
        val city = currentCity()
        val arabic = SahlUi.isArabic(this)
        val tempUnit = SahlUi.tempUnit(this)
        val windUnit = SahlUi.windUnit(this)
        val numerals = SahlUi.numeralStyle(this)

        cityTitleView.text = city.displayName(arabic)
        gpsIconView.imageTintList = android.content.res.ColorStateList.valueOf(if (city.isGps) p.green else p.muted)
        dotsView.count = cities.size
        dotsView.selected = currentCityIndex
        dotsView.visibility = if (cities.size > 1) View.VISIBLE else View.GONE

        contentContainer.removeAllViews()
        val wx = weatherMap[city.id]
        if (wx == null) {
            val emptyCard = SahlUi.card(this, p, 24, goldStroke = true).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            emptyCard.addView(SahlUi.icon(this, R.drawable.ic_wx_partly_cloudy_day, null, 72))
            emptyCard.addView(SahlUi.label(this, getString(R.string.no_data), p, 15f, color = p.muted).apply {
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                setPadding(0, SahlUi.dp(this@MainActivity, 14), 0, SahlUi.dp(this@MainActivity, 16))
            })
            emptyCard.addView(SahlUi.pillButton(this, getString(R.string.refresh), primary = true, p = p) {
                refreshCity(city, silent = false)
            })
            contentContainer.addView(emptyCard, SahlUi.lp(top = SahlUi.dp(this, 24)))
            return
        }

        val cur = wx.current
        val cond = WeatherMath.mapWmoCode(cur.weatherCode, wx.airQuality?.dust)

        // 1. Hero Card
        contentContainer.addView(buildHeroCard(cur, cond, wx.fetchedAtMillis, city.id in offlineSet, tempUnit, numerals), SahlUi.lp())

        // 2. 2x3 Current Metrics Grid
        contentContainer.addView(buildMetricsGrid(cur, windUnit, numerals), SahlUi.lp(top = SahlUi.dp(this, 14)))

        // 3. Dust & Air Quality Card
        wx.airQuality?.let { aqi ->
            contentContainer.addView(buildAirQualityCard(aqi, numerals), SahlUi.lp(top = SahlUi.dp(this, 14)))
        }

        // 4. 24-Hour Horizontal Strip
        if (wx.hourly.isNotEmpty()) {
            contentContainer.addView(buildHourlyCard(wx.hourly, tempUnit, numerals, wx.airQuality?.dust), SahlUi.lp(top = SahlUi.dp(this, 14)))
        }

        // 5. 7-Day Daily Forecast Card
        if (wx.daily.isNotEmpty()) {
            contentContainer.addView(buildDailyCard(wx.daily, tempUnit, numerals), SahlUi.lp(top = SahlUi.dp(this, 14)))
        }

        // GPS prompt hint if not yet granted
        if (!WeatherRepository.hasLocationPermission(this)) {
            val gpsCard = SahlUi.card(this, p, 14).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            gpsCard.addView(SahlUi.icon(this, R.drawable.ic_location, p.gold, 22))
            gpsCard.addView(SahlUi.label(this, getString(R.string.location_permission_hint), p, 13f, color = p.muted), SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this, 10), end = SahlUi.dp(this, 8)))
            gpsCard.addView(SahlUi.pillButton(this, getString(R.string.allow_location), primary = false, p = p) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
            })
            contentContainer.addView(gpsCard, SahlUi.lp(top = SahlUi.dp(this, 14)))
        }

        SahlUi.applyFont(contentContainer)
    }

    private fun buildHeroCard(
        cur: CurrentWeather,
        cond: WeatherCondition,
        fetchedAt: Long,
        isOffline: Boolean,
        tempUnit: TempUnit,
        numerals: NumeralStyle,
    ): View {
        val card = SahlUi.card(this, p, 22, goldStroke = true).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(SahlUi.icon(this, SahlUi.weatherIconRes(cond.iconKind, cur.isDay), null, 76))
        val tempCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            setPadding(SahlUi.dp(this@MainActivity, 18), 0, 0, 0)
        }
        tempCol.addView(SahlUi.label(this, WeatherMath.formatTempValue(cur.tempC, tempUnit, numerals), p, 58f, bold = true, color = p.ink).apply {
            includeFontPadding = false
        })
        tempCol.addView(SahlUi.label(this, SahlUi.weatherLabel(this, cond.labelKey), p, 16f, bold = true, color = p.gold).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 2), 0, 0)
        })
        topRow.addView(tempCol)
        card.addView(topRow)

        val feelsStr = WeatherMath.formatTempValue(cur.feelsLikeC, tempUnit, numerals)
        val hiStr = WeatherMath.formatTempValue(cur.todayHighC, tempUnit, numerals)
        val loStr = WeatherMath.formatTempValue(cur.todayLowC, tempUnit, numerals)

        val pillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, SahlUi.dp(this@MainActivity, 16), 0, 0)
        }
        pillRow.addView(miniBadge(getString(R.string.feels_like, feelsStr), p.surfaceAlt, p.ink))
        pillRow.addView(miniBadge(getString(R.string.hi_lo, hiStr, loStr), p.goldSoft, p.gold), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 8)))
        card.addView(pillRow)

        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).format(Date(fetchedAt))
        val timeText = WeatherMath.formatNumerals(timeFmt, numerals)
        val statusText = if (isOffline) getString(R.string.offline_cached) else getString(R.string.updated_at, timeText)
        card.addView(SahlUi.label(this, statusText, p, 11.5f, color = p.muted).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(0, SahlUi.dp(this@MainActivity, 10), 0, 0)
        })
        return card
    }

    private fun miniBadge(text: String, bg: Int, fg: Int) = TextView(this).apply {
        this.text = text
        textSize = 12.5f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(fg)
        background = SahlUi.shape(bg, SahlUi.dp(this@MainActivity, 16))
        setPadding(SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 6))
    }

    private fun buildMetricsGrid(cur: CurrentWeather, windUnit: WindUnit, numerals: NumeralStyle): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val gap = SahlUi.dp(this, 10)

        val humVal = WeatherMath.formatNumerals("${cur.humidityPercent}%", numerals)
        val windUnitStr = if (windUnit == WindUnit.MS) getString(R.string.ms_unit) else getString(R.string.kmh_unit)
        val windVal = "${WeatherMath.formatWindValue(cur.windSpeedKmh, windUnit, numerals)} $windUnitStr · ${SahlUi.compassLabel(this, cur.windDirectionDeg)}"
        val uvNum = WeatherMath.formatNumerals(String.format(Locale.US, "%.0f", cur.uvIndex), numerals)
        val uvVal = "$uvNum · ${SahlUi.uvLabel(this, cur.uvIndex)}"
        val visKm = (cur.visibilityMeters / 1000.0).coerceAtLeast(0.1)
        val visVal = "${WeatherMath.formatNumerals(String.format(Locale.US, "%.0f", visKm), numerals)} ${getString(R.string.km_unit)}"
        val sunrise = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(cur.sunriseIso), numerals)
        val sunset = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(cur.sunsetIso), numerals)

        fun row(a: View, b: View) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(a, SahlUi.lp(0, WRAP_CONTENT, 1f, end = gap / 2))
            addView(b, SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2))
        }

        col.addView(row(
            metricTile(R.drawable.ic_humidity, getString(R.string.humidity), humVal, p.blue),
            metricTile(R.drawable.ic_wx_wind, getString(R.string.wind), windVal, p.gold),
        ))
        col.addView(row(
            metricTile(R.drawable.ic_uv, getString(R.string.uv_index), uvVal, p.orange),
            metricTile(R.drawable.ic_eye, getString(R.string.visibility), visVal, p.green),
        ), SahlUi.lp(top = gap))
        col.addView(row(
            metricTile(R.drawable.ic_sunrise, getString(R.string.sunrise), sunrise, p.gold),
            metricTile(R.drawable.ic_sunset, getString(R.string.sunset), sunset, p.orange),
        ), SahlUi.lp(top = gap))

        return col
    }

    private fun metricTile(iconRes: Int, title: String, value: String, tint: Int): View {
        val card = SahlUi.card(this, p, 14)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(SahlUi.icon(this, iconRes, tint, 18))
        header.addView(SahlUi.label(this, title, p, 12f, color = p.muted), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 8)))
        card.addView(header)
        card.addView(SahlUi.label(this, value, p, 16f, bold = true, color = p.ink).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 6), 0, 0)
            isSingleLine = true
        })
        return card
    }

    private fun buildAirQualityCard(aqi: AirQuality, numerals: NumeralStyle): View {
        val tierKey = WeatherMath.aqiTierKey(aqi)
        val tierColor = SahlUi.aqiColor(p, tierKey)
        val risk = WeatherMath.dustRiskLevel(aqi.dust, aqi.pm10)
        val card = SahlUi.card(this, p, 16, goldStroke = risk >= 2)

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(SahlUi.icon(this, R.drawable.ic_aqi, p.green, 22))
        head.addView(SahlUi.label(this, getString(R.string.air_quality_title), p, 15.5f, bold = true, color = p.ink),
            SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this, 8)))
        head.addView(miniBadge(SahlUi.aqiLabel(this, tierKey), Color.argb(40, Color.red(tierColor), Color.green(tierColor), Color.blue(tierColor)), tierColor))
        card.addView(head)

        // US / EU AQI badges
        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, SahlUi.dp(this@MainActivity, 12), 0, SahlUi.dp(this@MainActivity, 10))
        }
        val mainScore = aqi.usAqi ?: aqi.europeanAqi ?: 0
        aqi.usAqi?.let {
            val v = WeatherMath.formatNumerals(it.toString(), numerals)
            badgeRow.addView(miniBadge("${getString(R.string.aqi_us_label)}  $v", p.surfaceAlt, p.ink))
        }
        aqi.europeanAqi?.let {
            val v = WeatherMath.formatNumerals(it.toString(), numerals)
            badgeRow.addView(miniBadge("${getString(R.string.aqi_eu_label)}  $v", p.surfaceAlt, p.ink),
                SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (badgeRow.childCount > 0) SahlUi.dp(this, 8) else 0))
        }
        card.addView(badgeRow)

        val barFrac = if (aqi.usAqi != null) (aqi.usAqi / 300f) else (mainScore / 120f)
        card.addView(AqiMeterBarView(this, p, barFrac, tierColor), SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 8)))

        // PM10 / PM2.5 / Dust pills
        val unitStr = getString(R.string.ug_m3)
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, SahlUi.dp(this@MainActivity, 12), 0, 0)
        }
        fun particleTile(label: String, value: Double?, highlight: Boolean = false) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = SahlUi.shape(if (highlight) p.goldSoft else p.surfaceAlt, SahlUi.dp(this@MainActivity, 14))
            setPadding(SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 8))
            addView(SahlUi.label(this@MainActivity, label, p, 11.5f, bold = highlight, color = if (highlight) p.gold else p.muted).apply {
                gravity = Gravity.CENTER
            })
            val formatted = value?.let { WeatherMath.formatNumerals(it.roundToInt().toString(), numerals) } ?: "—"
            addView(SahlUi.label(this@MainActivity, formatted, p, 16f, bold = true, color = p.ink).apply {
                gravity = Gravity.CENTER
            })
            addView(SahlUi.label(this@MainActivity, unitStr, p, 10f, color = p.muted).apply {
                gravity = Gravity.CENTER
            })
        }
        val gap = SahlUi.dp(this, 8)
        grid.addView(particleTile(getString(R.string.dust_label), aqi.dust, highlight = risk >= 1), SahlUi.lp(0, WRAP_CONTENT, 1f, end = gap / 2))
        grid.addView(particleTile(getString(R.string.pm10_label), aqi.pm10), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2, end = gap / 2))
        grid.addView(particleTile(getString(R.string.pm25_label), aqi.pm25), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2))
        card.addView(grid)

        card.addView(SahlUi.label(this, SahlUi.dustAdvisory(this, risk), p, 12.5f, color = p.muted).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 10), 0, 0)
        })
        return card
    }

    private fun buildHourlyCard(
        hourly: List<HourlyForecast>,
        tempUnit: TempUnit,
        numerals: NumeralStyle,
        dust: Double?,
    ): View {
        val card = SahlUi.card(this, p, 14)
        card.addView(SahlUi.label(this, getString(R.string.hourly_forecast), p, 15f, bold = true, color = p.ink).apply {
            setPadding(SahlUi.dp(this@MainActivity, 4), 0, SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 10))
        })

        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hourly.forEachIndexed { idx, h ->
            val cond = WeatherMath.mapWmoCode(h.weatherCode, dust)
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumWidth = SahlUi.dp(this@MainActivity, 62)
                setPadding(SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 10))
                if (idx == 0) background = SahlUi.shape(p.surfaceAlt, SahlUi.dp(this@MainActivity, 16), SahlUi.dp(this@MainActivity, 1), p.ring)
            }
            val timeStr = if (idx == 0) getString(R.string.now) else WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(h.timeIso), numerals)
            cell.addView(SahlUi.label(this, timeStr, p, 12f, bold = idx == 0, color = if (idx == 0) p.gold else p.muted).apply { gravity = Gravity.CENTER })
            cell.addView(SahlUi.icon(this, SahlUi.weatherIconRes(cond.iconKind, h.isDay), null, 30), SahlUi.lp(SahlUi.dp(this, 30), SahlUi.dp(this, 30), top = SahlUi.dp(this, 8), bottom = SahlUi.dp(this, 8)))
            cell.addView(SahlUi.label(this, WeatherMath.formatTempValue(h.tempC, tempUnit, numerals), p, 15f, bold = true).apply { gravity = Gravity.CENTER })
            if (h.precipProbPercent >= 10) {
                cell.addView(SahlUi.label(this, WeatherMath.formatNumerals("${h.precipProbPercent}%", numerals), p, 10.5f, color = p.blue).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, SahlUi.dp(this@MainActivity, 2), 0, 0)
                })
            }
            strip.addView(cell, SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, end = SahlUi.dp(this, 6)))
        }

        val hScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }
        card.addView(hScroll)
        return card
    }

    private fun buildDailyCard(daily: List<DailyForecast>, tempUnit: TempUnit, numerals: NumeralStyle): View {
        val card = SahlUi.card(this, p, 16)
        card.addView(SahlUi.label(this, getString(R.string.daily_forecast), p, 15f, bold = true, color = p.ink).apply {
            setPadding(0, 0, 0, SahlUi.dp(this@MainActivity, 8))
        })

        val weekMin = daily.minOf { it.lowC }
        val weekMax = daily.maxOf { it.highC }
        val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val outLocale = if (SahlUi.isArabic(this)) Locale("ar") else Locale.ENGLISH
        val outFmt = SimpleDateFormat("EEE", outLocale)

        daily.forEachIndexed { idx, d ->
            val cond = WeatherMath.mapWmoCode(d.weatherCode)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, SahlUi.dp(this@MainActivity, 10), 0, SahlUi.dp(this@MainActivity, 10))
            }
            val dayLabel = if (idx == 0) {
                getString(R.string.today)
            } else {
                runCatching { outFmt.format(inFmt.parse(d.dateIso)!!) }.getOrDefault(d.dateIso)
            }
            row.addView(SahlUi.label(this, dayLabel, p, 14f, bold = idx == 0, color = if (idx == 0) p.gold else p.ink),
                SahlUi.lp(SahlUi.dp(this, 64), WRAP_CONTENT))

            val iconCol = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            iconCol.addView(SahlUi.icon(this, SahlUi.weatherIconRes(cond.iconKind, true), null, 26))
            if (d.precipProbPercent >= 15) {
                iconCol.addView(SahlUi.label(this, WeatherMath.formatNumerals("${d.precipProbPercent}%", numerals), p, 10.5f, color = p.blue),
                    SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 4)))
            }
            row.addView(iconCol, SahlUi.lp(SahlUi.dp(this, 56), WRAP_CONTENT))

            row.addView(SahlUi.label(this, WeatherMath.formatTempValue(d.lowC, tempUnit, numerals), p, 13.5f, color = p.muted).apply {
                gravity = Gravity.END
            }, SahlUi.lp(SahlUi.dp(this, 36), WRAP_CONTENT, end = SahlUi.dp(this, 8)))

            val (startF, endF) = WeatherMath.rangeBarBounds(d.lowC, d.highC, weekMin, weekMax)
            row.addView(TempRangeBarView(this, p, startF, endF), SahlUi.lp(0, SahlUi.dp(this, 6), 1f))

            row.addView(SahlUi.label(this, WeatherMath.formatTempValue(d.highC, tempUnit, numerals), p, 14f, bold = true).apply {
                gravity = Gravity.END
            }, SahlUi.lp(SahlUi.dp(this, 38), WRAP_CONTENT, start = SahlUi.dp(this, 8)))

            card.addView(row)
            if (idx < daily.lastIndex) {
                card.addView(View(this).apply { setBackgroundColor(p.ring) }, SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 1)))
            }
        }
        return card
    }

    // ------------------------------------------------------------------ Cities Search & Manager Sheet

    private fun showCitiesSheet() {
        val arabic = SahlUi.isArabic(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val searchBox = SahlUi.field(this, getString(R.string.search_city_hint), p)
        col.addView(searchBox, SahlUi.lp(bottom = SahlUi.dp(this, 10)))

        val resultsHeader = SahlUi.label(this, getString(R.string.search_results), p, 12.5f, bold = true, color = p.muted).apply {
            visibility = View.GONE
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 4), 0, SahlUi.dp(this@MainActivity, 4))
        }
        val resultsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(resultsHeader)
        col.addView(resultsList)

        val savedHeader = SahlUi.label(this, getString(R.string.saved_cities), p, 12.5f, bold = true, color = p.muted).apply {
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 10), 0, SahlUi.dp(this@MainActivity, 4))
        }
        val savedList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(savedHeader)
        col.addView(savedList)

        lateinit var sheetDialog: android.app.Dialog

        fun populateSaved() {
            savedList.removeAllViews()
            cities.forEachIndexed { idx, c ->
                val row = SahlUi.sheetRow(this, p, c.displayName(arabic), if (c.isGps) R.drawable.ic_location else R.drawable.ic_wx_partly_cloudy_day, selected = idx == currentCityIndex) {
                    sheetDialog.dismiss()
                    selectCity(idx)
                }
                if (cities.size > 1 && !c.isGps) {
                    row.addView(SahlUi.iconButton(this, R.drawable.ic_delete, getString(R.string.delete), p, p.muted) {
                        cities = WeatherRepository.removeCity(this, c.id)
                        weatherMap.remove(c.id)
                        val activeId = WeatherRepository.activeCityId(this)
                        currentCityIndex = cities.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
                        populateSaved()
                        renderCurrentCity()
                        WeatherWidgetProvider.updateAll(this)
                    })
                }
                savedList.addView(row)
            }
            savedList.addView(SahlUi.sheetRow(this, p, getString(R.string.use_gps_city), R.drawable.ic_location) {
                sheetDialog.dismiss()
                if (WeatherRepository.hasLocationPermission(this)) {
                    refreshGpsAndFetch()
                } else {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
                }
            })
        }

        var searchRunnable: Runnable? = null
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                searchRunnable?.let { mainHandler.removeCallbacks(it) }
                val q = s?.toString()?.trim().orEmpty()
                if (q.length < 2) {
                    resultsHeader.visibility = View.GONE
                    resultsList.removeAllViews()
                    return
                }
                val r = Runnable {
                    io.execute {
                        val lang = if (q.any { it in '\u0600'..'\u06FF' } || arabic) "ar" else "en"
                        val res = WeatherRepository.searchCities(q, lang)
                        mainHandler.post {
                            if (!sheetDialog.isShowing) return@post
                            resultsHeader.visibility = View.VISIBLE
                            resultsList.removeAllViews()
                            res.onSuccess { list ->
                                if (list.isEmpty()) {
                                    resultsList.addView(SahlUi.label(this@MainActivity, getString(R.string.no_results), p, 13f, color = p.muted).apply {
                                        setPadding(SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 6), 0, SahlUi.dp(this@MainActivity, 6))
                                    })
                                } else {
                                    list.take(6).forEach { g ->
                                        val sub = listOf(g.admin1, g.country).filter { it.isNotBlank() }.joinToString(", ")
                                        val label = if (sub.isNotBlank()) "${g.name} · $sub" else g.name
                                        resultsList.addView(SahlUi.sheetRow(this@MainActivity, p, label, R.drawable.ic_add) {
                                            val newCity = SavedCity(
                                                id = "city_${System.currentTimeMillis()}_${g.latitude.roundToInt()}",
                                                nameEn = g.name,
                                                nameAr = g.name,
                                                country = g.country,
                                                latitude = g.latitude,
                                                longitude = g.longitude,
                                            )
                                            val (updated, _) = WeatherRepository.addOrSelectCity(this@MainActivity, newCity)
                                            cities = updated
                                            currentCityIndex = cities.indexOfFirst { it.id == WeatherRepository.activeCityId(this@MainActivity) }.coerceAtLeast(0)
                                            sheetDialog.dismiss()
                                            renderCurrentCity()
                                            refreshCity(currentCity(), silent = false)
                                        })
                                    }
                                }
                                SahlUi.applyFont(resultsList)
                            }.onFailure {
                                resultsList.addView(SahlUi.label(this@MainActivity, getString(R.string.search_error), p, 13f, color = p.red).apply {
                                    setPadding(SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 6), 0, SahlUi.dp(this@MainActivity, 6))
                                })
                            }
                        }
                    }
                }
                searchRunnable = r
                mainHandler.postDelayed(r, 380)
            }
        })

        populateSaved()
        sheetDialog = SahlUi.bottomSheet(this, getString(R.string.cities_title), col)
    }

    // ------------------------------------------------------------------ Settings Sheet

    private fun showSettingsSheet() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tempUnit = SahlUi.tempUnit(this)
        val windUnit = SahlUi.windUnit(this)
        val numerals = SahlUi.numeralStyle(this)

        lateinit var d: android.app.Dialog

        col.addView(SahlUi.sheetRow(this, p, getString(R.string.temp_unit), R.drawable.ic_temp,
            trailing = if (tempUnit == TempUnit.FAHRENHEIT) "°F" else "°C") {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.temp_unit), listOf(
                SahlUi.Option("Celsius (°C)", R.drawable.ic_temp, selected = tempUnit == TempUnit.CELSIUS) {
                    SahlUi.setTempUnit(this, TempUnit.CELSIUS); renderCurrentCity(); WeatherWidgetProvider.updateAll(this)
                },
                SahlUi.Option("Fahrenheit (°F)", R.drawable.ic_temp, selected = tempUnit == TempUnit.FAHRENHEIT) {
                    SahlUi.setTempUnit(this, TempUnit.FAHRENHEIT); renderCurrentCity(); WeatherWidgetProvider.updateAll(this)
                },
            ))
        })

        col.addView(SahlUi.sheetRow(this, p, getString(R.string.wind_unit), R.drawable.ic_wx_wind,
            trailing = if (windUnit == WindUnit.MS) getString(R.string.ms_unit) else getString(R.string.kmh_unit)) {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.wind_unit), listOf(
                SahlUi.Option(getString(R.string.kmh_unit), R.drawable.ic_wx_wind, selected = windUnit == WindUnit.KMH) {
                    SahlUi.setWindUnit(this, WindUnit.KMH); renderCurrentCity()
                },
                SahlUi.Option(getString(R.string.ms_unit), R.drawable.ic_wx_wind, selected = windUnit == WindUnit.MS) {
                    SahlUi.setWindUnit(this, WindUnit.MS); renderCurrentCity()
                },
            ))
        })

        col.addView(SahlUi.sheetRow(this, p, getString(R.string.numeral_style), R.drawable.ic_numerals,
            trailing = if (numerals == NumeralStyle.ARABIC_INDIC) "١٢٣" else "123") {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.numeral_style), listOf(
                SahlUi.Option(getString(R.string.numerals_western), R.drawable.ic_numerals, selected = numerals == NumeralStyle.WESTERN) {
                    SahlUi.setNumeralStyle(this, NumeralStyle.WESTERN); renderCurrentCity(); WeatherWidgetProvider.updateAll(this)
                },
                SahlUi.Option(getString(R.string.numerals_arabic), R.drawable.ic_numerals, selected = numerals == NumeralStyle.ARABIC_INDIC) {
                    SahlUi.setNumeralStyle(this, NumeralStyle.ARABIC_INDIC); renderCurrentCity(); WeatherWidgetProvider.updateAll(this)
                },
            ))
        })

        val lang = SahlUi.langPref(this)
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.language), R.drawable.ic_language,
            trailing = when (lang) { "ar" -> "العربية"; "en" -> "English"; else -> getString(R.string.lang_system) }) {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.language), listOf(
                SahlUi.Option(getString(R.string.lang_system), R.drawable.ic_language, selected = lang == "system") {
                    SahlUi.setLangPref(this, "system"); recreate(); WeatherWidgetProvider.updateAll(this)
                },
                SahlUi.Option(getString(R.string.lang_en), R.drawable.ic_language, selected = lang == "en") {
                    SahlUi.setLangPref(this, "en"); recreate(); WeatherWidgetProvider.updateAll(this)
                },
                SahlUi.Option(getString(R.string.lang_ar), R.drawable.ic_language, selected = lang == "ar") {
                    SahlUi.setLangPref(this, "ar"); recreate(); WeatherWidgetProvider.updateAll(this)
                },
            ))
        })

        val theme = SahlUi.themePref(this)
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.theme), R.drawable.ic_moon,
            trailing = when (theme) { "dark" -> getString(R.string.theme_dark); "light" -> getString(R.string.theme_light); else -> getString(R.string.theme_system) }) {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.theme), listOf(
                SahlUi.Option(getString(R.string.theme_dark), R.drawable.ic_moon, selected = theme == "dark") {
                    SahlUi.setThemePref(this, "dark"); recreate()
                },
                SahlUi.Option(getString(R.string.theme_light), R.drawable.ic_wx_sun, selected = theme == "light") {
                    SahlUi.setThemePref(this, "light"); recreate()
                },
                SahlUi.Option(getString(R.string.theme_system), R.drawable.ic_settings, selected = theme == "system") {
                    SahlUi.setThemePref(this, "system"); recreate()
                },
            ))
        })

        var autoUpdates = Updater.automatic(this)
        col.addView(SahlUi.toggleRow(this, p, getString(R.string.auto_updates), R.drawable.ic_download, autoUpdates) {
            autoUpdates = !autoUpdates
            Updater.setAutomatic(this, autoUpdates)
            d.dismiss()
            showSettingsSheet()
        })

        col.addView(SahlUi.sheetRow(this, p, getString(R.string.check_updates), R.drawable.ic_refresh) {
            d.dismiss()
            Updater.check(this, manual = true) { res ->
                res.onSuccess { rel ->
                    if (rel != null) showUpdateDialog(rel)
                    else SahlUi.dialog(this, getString(R.string.app_name), getString(R.string.up_to_date, BuildConfig.VERSION_NAME))
                }.onFailure {
                    SahlUi.dialog(this, getString(R.string.app_name), getString(R.string.update_check_failed))
                }
            }
        })

        col.addView(SahlUi.label(this, getString(R.string.version_label, BuildConfig.VERSION_NAME), p, 12f, color = p.muted).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(0, SahlUi.dp(this@MainActivity, 14), 0, SahlUi.dp(this@MainActivity, 4))
        })

        d = SahlUi.bottomSheet(this, getString(R.string.settings), col)
    }

    private fun showUpdateDialog(release: Updater.Release) {
        val msg = if (release.notes.isNotBlank()) "${getString(R.string.update_available, release.tag)}\n\n${release.notes}"
        else getString(R.string.update_available, release.tag)
        SahlUi.dialog(
            this,
            getString(R.string.update_available, release.tag),
            msg,
            actions = listOf(
                SahlUi.Action(getString(R.string.cancel)),
                SahlUi.Action(getString(R.string.update_open_release), primary = true) { Updater.openPage(this, release) },
            ),
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            refreshGpsAndFetch()
        }
    }
}
