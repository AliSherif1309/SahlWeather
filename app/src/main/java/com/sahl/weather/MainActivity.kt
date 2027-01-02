package com.sahl.weather

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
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
import android.widget.Toast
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
    private val REQ_NOTIFICATIONS = 402

    private lateinit var p: SahlUi.Palette
    private lateinit var root: LinearLayout
    private lateinit var cityTitleView: TextView
    private lateinit var cityClockView: TextView
    private lateinit var gpsIconView: ImageView
    private lateinit var dotsView: PageDotsView
    private lateinit var statusBanner: TextView
    private lateinit var contentContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var pullRefresh: PullToRefreshLayout
    private var activeHeroBackdrop: AtmosphericHeroView? = null

    private var cities: List<SavedCity> = emptyList()
    private var currentCityIndex = 0
    private val weatherMap = HashMap<String, CityWeather>()
    private val offlineSet = HashSet<String>()
    private val inFlightCities = HashSet<String>()
    private var selectedChartMode: HourlyChartMode = HourlyChartMode.TEMP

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
        SahlNotif.ensureChannels(this)
        WeatherAlertReceiver.syncSchedules(this)

        if (WeatherRepository.hasLocationPermission(this)) {
            refreshGpsAndFetch()
        } else {
            refreshCity(currentCity(), silent = weatherMap.containsKey(currentCity().id))
        }

        Updater.check(this, manual = false) { res ->
            res.getOrNull()?.let { showUpdateDialog(it) }
        }
    }

    override fun onPause() {
        super.onPause()
        activeHeroBackdrop?.setPaused(true)
    }

    override fun onResume() {
        super.onResume()
        activeHeroBackdrop?.setPaused(false)
        WeatherAlertReceiver.syncSchedules(this)
    }

    override fun onDestroy() {
        activeHeroBackdrop?.setPaused(true)
        mainHandler.removeCallbacksAndMessages(null)
        io.shutdownNow()
        super.onDestroy()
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
            setPadding(SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 14), SahlUi.dp(this@MainActivity, 8))
            isClickable = true
            isFocusable = true
            setOnClickListener { showCitiesSheet() }
        }
        gpsIconView = SahlUi.icon(this, R.drawable.ic_location, p.green, 17).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = SahlUi.dp(this@MainActivity, 7)
        }
        cityTitleView = SahlUi.label(this, "", p, 15.5f, bold = true, color = p.ink).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        cityClockView = SahlUi.label(this, "", p, 11.5f, color = p.gold).apply {
            setPadding(SahlUi.dp(this@MainActivity, 8), 0, 0, 0)
            isSingleLine = true
        }
        cityPill.addView(gpsIconView)
        cityPill.addView(cityTitleView, SahlUi.lp(0, WRAP_CONTENT, 1f))
        cityPill.addView(cityClockView, SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT))

        topBar.addView(cityPill, SahlUi.lp(0, WRAP_CONTENT, 1f, end = SahlUi.dp(this, 4)))
        topBar.addView(SahlUi.iconButton(this, R.drawable.ic_share, getString(R.string.share), p, p.ink, 40) { shareCurrentWeather() })
        topBar.addView(SahlUi.iconButton(this, R.drawable.ic_refresh, getString(R.string.refresh), p, p.ink, 40) {
            if (WeatherRepository.hasLocationPermission(this)) refreshGpsAndFetch()
            else refreshCity(currentCity(), silent = false)
        })
        topBar.addView(SahlUi.iconButton(this, R.drawable.ic_settings, getString(R.string.settings), p, p.ink, 40) { showSettingsSheet() })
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

        // Main Scrollable Weather Content wrapped in PullToRefreshLayout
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
        pullRefresh = PullToRefreshLayout(this, p, scrollView) {
            if (WeatherRepository.hasLocationPermission(this)) refreshGpsAndFetch()
            else refreshCity(currentCity(), silent = true)
        }
        root.addView(pullRefresh, SahlUi.lp(MATCH_PARENT, 0, 1f))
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
                    currentCityIndex = cities.indexOfFirst { it.id == prevActiveId }.takeIf { it >= 0 } ?: 0
                    renderCurrentCity()
                }
                refreshCity(currentCity(), silent = weatherMap.containsKey(currentCity().id))
            }
        }
    }

    private fun refreshCity(city: SavedCity, silent: Boolean, onDone: (() -> Unit)? = null) {
        if (!inFlightCities.add(city.id)) {
            onDone?.invoke()
            return
        }
        if (!silent && currentCity().id == city.id) showBanner(getString(R.string.loading))
        io.execute {
            val result = WeatherRepository.fetchWeather(this, city)
            mainHandler.post {
                inFlightCities.remove(city.id)
                if (isFinishing || isDestroyed) return@post
                if (currentCity().id == city.id) pullRefresh.isRefreshing = false
                result.onSuccess { w ->
                    weatherMap[city.id] = w
                    offlineSet.remove(city.id)
                    if (currentCity().id == city.id) {
                        hideBanner()
                        renderCurrentCity()
                    }
                    WeatherWidgetProvider.updateAll(this)
                    WeatherAlertReceiver.onFreshWeatherFetched(this, city, w)
                }.onFailure {
                    if (currentCity().id == city.id) {
                        if (weatherMap.containsKey(city.id)) {
                            offlineSet.add(city.id)
                            showBanner(getString(R.string.offline_cached))
                        } else {
                            showBanner(getString(R.string.fetch_error))
                        }
                        renderCurrentCity()
                    }
                }
                onDone?.invoke()
            }
        }
    }

    private fun shareCurrentWeather() {
        val city = currentCity()
        val wx = weatherMap[city.id] ?: return
        val arabic = SahlUi.isArabic(this)
        val tempUnit = SahlUi.tempUnit(this)
        val windUnit = SahlUi.windUnit(this)
        val numerals = SahlUi.numeralStyle(this)
        val cur = wx.current
        val cond = WeatherMath.mapWmoCode(cur.weatherCode, wx.airQuality?.dust)
        val windUnitStr = windUnitLabel(windUnit)
        val aqiStr = wx.airQuality?.let { aqi ->
            val tier = SahlUi.aqiLabel(this, WeatherMath.aqiTierKey(aqi))
            val score = aqi.usAqi ?: aqi.europeanAqi
            if (score != null) "$tier (${WeatherMath.formatNumerals(score.toString(), numerals)})" else tier
        }
        val summary = WeatherMath.formatShareSummary(
            cityName = city.displayName(arabic),
            conditionLabel = SahlUi.weatherLabel(this, cond.labelKey),
            tempStr = WeatherMath.formatTempWithUnit(cur.tempC, tempUnit, numerals),
            feelsStr = WeatherMath.formatTempValue(cur.feelsLikeC, tempUnit, numerals),
            hiStr = WeatherMath.formatTempValue(cur.todayHighC, tempUnit, numerals),
            loStr = WeatherMath.formatTempValue(cur.todayLowC, tempUnit, numerals),
            humidityStr = WeatherMath.formatNumerals("${cur.humidityPercent}%", numerals),
            windStr = "${WeatherMath.formatWindValue(cur.windSpeedKmh, windUnit, numerals)} $windUnitStr",
            aqiSummary = aqiStr,
            arabic = arabic,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        runCatching { startActivity(Intent.createChooser(shareIntent, getString(R.string.share))) }
    }

    private fun windUnitLabel(unit: WindUnit): String = when (unit) {
        WindUnit.MS -> getString(R.string.ms_unit)
        WindUnit.MPH -> getString(R.string.mph_unit)
        WindUnit.KMH -> getString(R.string.kmh_unit)
    }

    private fun pressureUnitLabel(unit: PressureUnit): String =
        if (unit == PressureUnit.INHG) getString(R.string.inhg_unit) else getString(R.string.hpa_unit)

    private fun showBanner(msg: String) {
        statusBanner.text = msg
        statusBanner.visibility = View.VISIBLE
    }

    private fun hideBanner() {
        statusBanner.visibility = View.GONE
    }

    private fun renderCurrentCity() {
        activeHeroBackdrop?.setPaused(true)
        activeHeroBackdrop = null

        val city = currentCity()
        val arabic = SahlUi.isArabic(this)
        val tempUnit = SahlUi.tempUnit(this)
        val windUnit = SahlUi.windUnit(this)
        val pressureUnit = SahlUi.pressureUnit(this)
        val numerals = SahlUi.numeralStyle(this)

        cityTitleView.text = city.displayName(arabic)
        gpsIconView.imageTintList = android.content.res.ColorStateList.valueOf(if (city.isGps) p.green else p.muted)
        val wx = weatherMap[city.id]
        if (wx != null && wx.utcOffsetSeconds != 0) {
            cityClockView.text = WeatherMath.formatCityLocalTime(System.currentTimeMillis(), wx.utcOffsetSeconds, numerals)
            cityClockView.visibility = View.VISIBLE
        } else {
            cityClockView.visibility = View.GONE
        }

        dotsView.count = cities.size
        dotsView.selected = currentCityIndex
        dotsView.visibility = if (cities.size > 1) View.VISIBLE else View.GONE

        contentContainer.removeAllViews()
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

        // 1. Animated Atmospheric Hero Card
        contentContainer.addView(buildHeroCard(cur, cond, wx.fetchedAtMillis, city.id in offlineSet, tempUnit, numerals), SahlUi.lp())

        // 2. Smart Comfort Advisory + Today's Activity Windows
        contentContainer.addView(buildAdvisoryAndActivitiesCard(wx, numerals), SahlUi.lp(top = SahlUi.dp(this, 12)))

        // 3. Interactive Multi-Layer 24-Hour Card
        if (wx.hourly.isNotEmpty()) {
            contentContainer.addView(
                buildHourlyCard(wx, tempUnit, windUnit, numerals),
                SahlUi.lp(top = SahlUi.dp(this, 14)),
            )
        }

        // 4. Upgraded 2x3 Interactive Metrics Grid (no Sunrise/Sunset duplication)
        contentContainer.addView(buildMetricsGrid(wx, windUnit, pressureUnit, tempUnit, numerals), SahlUi.lp(top = SahlUi.dp(this, 14)))

        // 5. Sun Arc & Live Moon Phase Astronomy Card
        contentContainer.addView(buildAstronomyCard(cur, numerals), SahlUi.lp(top = SahlUi.dp(this, 14)))

        // 6. Dust & Air Quality Card (with 24h Dust Outlook sparkline)
        wx.airQuality?.let { aqi ->
            contentContainer.addView(buildAirQualityCard(aqi, numerals), SahlUi.lp(top = SahlUi.dp(this, 14)))
        }

        // 7. Interactive 7-Day Forecast Card
        if (wx.daily.isNotEmpty()) {
            contentContainer.addView(buildDailyCard(wx, tempUnit, windUnit, numerals), SahlUi.lp(top = SahlUi.dp(this, 14)))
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
        val radius = SahlUi.dp(this, 22)
        val strokeColor = Color.argb(78, Color.red(p.gold), Color.green(p.gold), Color.blue(p.gold))
        val frame = FrameLayout(this).apply {
            background = SahlUi.shape(p.surface, radius, SahlUi.dp(this@MainActivity, 1), strokeColor)
            clipToOutline = true
        }
        val backdrop = AtmosphericHeroView(this, p, cond.iconKind, cur.isDay)
        activeHeroBackdrop = backdrop
        frame.addView(backdrop, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(SahlUi.dp(this@MainActivity, 22), SahlUi.dp(this@MainActivity, 22), SahlUi.dp(this@MainActivity, 22), SahlUi.dp(this@MainActivity, 18))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(SahlUi.icon(this, SahlUi.weatherIconRes(cond.iconKind, cur.isDay), null, 78))
        val tempCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            setPadding(SahlUi.dp(this@MainActivity, 18), 0, 0, 0)
        }
        tempCol.addView(SahlUi.label(this, WeatherMath.formatTempValue(cur.tempC, tempUnit, numerals), p, 60f, bold = true, color = p.ink).apply {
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
            setPadding(0, SahlUi.dp(this@MainActivity, 14), 0, 0)
        }
        pillRow.addView(miniBadge(getString(R.string.feels_like, feelsStr), Color.argb(175, Color.red(p.surfaceAlt), Color.green(p.surfaceAlt), Color.blue(p.surfaceAlt)), p.ink))
        pillRow.addView(miniBadge(getString(R.string.hi_lo, hiStr, loStr), p.goldSoft, p.gold), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 8)))
        card.addView(pillRow)

        // Smart Yesterday Delta Pill
        cur.yesterdayTempDeltaC?.let { deltaC ->
            val diffDisplay = if (tempUnit == TempUnit.FAHRENHEIT) abs(deltaC * 9.0 / 5.0).roundToInt() else abs(deltaC).roundToInt()
            val diffStr = WeatherMath.formatNumerals("$diffDisplay°", numerals)
            val deltaText = when {
                deltaC >= 0.8 -> getString(R.string.yesterday_warmer, diffStr)
                deltaC <= -0.8 -> getString(R.string.yesterday_cooler, diffStr)
                else -> getString(R.string.yesterday_same)
            }
            val deltaColor = when {
                deltaC >= 0.8 -> p.orange
                deltaC <= -0.8 -> p.blue
                else -> p.muted
            }
            val deltaBg = Color.argb(40, Color.red(deltaColor), Color.green(deltaColor), Color.blue(deltaColor))
            card.addView(miniBadge(deltaText, deltaBg, deltaColor), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = SahlUi.dp(this, 8)))
        }

        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).format(Date(fetchedAt))
        val timeText = WeatherMath.formatNumerals(timeFmt, numerals)
        val statusText = if (isOffline) getString(R.string.offline_cached) else getString(R.string.updated_at, timeText)
        card.addView(SahlUi.label(this, statusText, p, 11.5f, color = p.muted).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(0, SahlUi.dp(this@MainActivity, 9), 0, 0)
        })

        frame.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return frame
    }

    private fun miniBadge(text: String, bg: Int, fg: Int) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(fg)
        background = SahlUi.shape(bg, SahlUi.dp(this@MainActivity, 16))
        setPadding(SahlUi.dp(this@MainActivity, 11), SahlUi.dp(this@MainActivity, 5), SahlUi.dp(this@MainActivity, 11), SahlUi.dp(this@MainActivity, 5))
    }

    private fun buildAdvisoryAndActivitiesCard(wx: CityWeather, numerals: NumeralStyle): View {
        val cur = wx.current
        val peakRain = maxOf(
            wx.hourly.take(6).maxOfOrNull { it.precipProbPercent } ?: 0,
            wx.daily.firstOrNull()?.precipProbPercent ?: 0,
        )
        val adv = WeatherAstronomy.computeComfortAdvisory(
            feelsLikeC = cur.feelsLikeC,
            uvIndex = cur.uvIndex,
            humidityPercent = cur.humidityPercent,
            pm10 = wx.airQuality?.pm10,
            dust = wx.airQuality?.dust,
            precipProbPercent = peakRain,
        )
        val fg = SahlUi.advisoryColor(p, adv.severity)
        val bg = SahlUi.advisorySoftBg(p, adv.severity)
        val border = Color.argb(95, Color.red(fg), Color.green(fg), Color.blue(fg))

        val outer = SahlUi.card(this, p, 14)

        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SahlUi.shape(bg, SahlUi.dp(this@MainActivity, 15), SahlUi.dp(this@MainActivity, 1), border)
            setPadding(SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 10))

            val iconWrap = FrameLayout(this@MainActivity).apply {
                background = SahlUi.oval(Color.argb(45, Color.red(fg), Color.green(fg), Color.blue(fg)))
                addView(
                    SahlUi.icon(this@MainActivity, SahlUi.advisoryIconRes(adv.iconKind), fg, 19),
                    FrameLayout.LayoutParams(SahlUi.dp(this@MainActivity, 19), SahlUi.dp(this@MainActivity, 19), Gravity.CENTER),
                )
            }
            addView(iconWrap, SahlUi.lp(SahlUi.dp(this@MainActivity, 36), SahlUi.dp(this@MainActivity, 36)))

            val textCol = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(SahlUi.label(this@MainActivity, getString(R.string.comfort_advisory_kicker), p, 10f, bold = true, color = p.muted))
            textCol.addView(SahlUi.label(this@MainActivity, SahlUi.advisoryTitle(this@MainActivity, adv.titleKey), p, 13.5f, bold = true, color = fg).apply {
                setPadding(0, SahlUi.dp(this@MainActivity, 1), 0, SahlUi.dp(this@MainActivity, 1))
            })
            textCol.addView(SahlUi.label(this@MainActivity, SahlUi.advisoryBody(this@MainActivity, adv.bodyKey), p, 11.5f, color = p.ink))
            addView(textCol, SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this@MainActivity, 11)))
        }
        outer.addView(banner)

        // Best Outdoor Window badge
        WeatherAstronomy.computeBestOutdoorWindow(wx.hourly, wx.airQuality?.hourly.orEmpty())?.let { win ->
            val s = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(win.startIso), numerals)
            val e = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(win.endIso), numerals)
            outer.addView(
                miniBadge(getString(R.string.best_outdoor_window, s, e), p.greenSoft, p.green),
                SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, top = SahlUi.dp(this, 10)),
            )
        }

        // 4 Activity Chips
        val outlooks = WeatherAstronomy.computeActivityOutlooks(wx)
        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, SahlUi.dp(this@MainActivity, 10), 0, 0)
        }
        val gap = SahlUi.dp(this, 6)
        outlooks.forEachIndexed { idx, act ->
            val color = when (act.rating) {
                ActivityRating.GOOD -> p.green
                ActivityRating.FAIR -> p.gold
                ActivityRating.POOR -> p.red
            }
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = SahlUi.shape(p.surfaceAlt, SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 1), Color.argb(65, Color.red(color), Color.green(color), Color.blue(color)))
                setPadding(SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 7), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 7))
                addView(View(this@MainActivity).apply { background = SahlUi.oval(color) }, SahlUi.lp(SahlUi.dp(this@MainActivity, 7), SahlUi.dp(this@MainActivity, 7)))
                addView(SahlUi.label(this@MainActivity, SahlUi.activityTitle(this@MainActivity, act.kind), p, 11f, bold = true, color = p.ink).apply {
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, SahlUi.dp(this@MainActivity, 3), 0, 0)
                })
                addView(SahlUi.label(this@MainActivity, SahlUi.activityReason(this@MainActivity, act.reasonKey), p, 9.5f, color = color).apply {
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            chipRow.addView(chip, SahlUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) gap / 2 else 0, end = if (idx < outlooks.lastIndex) gap / 2 else 0))
        }
        outer.addView(chipRow)
        return outer
    }

    private fun buildMetricsGrid(
        wx: CityWeather,
        windUnit: WindUnit,
        pressureUnit: PressureUnit,
        tempUnit: TempUnit,
        numerals: NumeralStyle,
    ): View {
        val cur = wx.current
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val gap = SahlUi.dp(this, 10)

        val humVal = WeatherMath.formatNumerals("${cur.humidityPercent}%", numerals)
        val dpVal = WeatherMath.formatTempValue(cur.dewPointC, tempUnit, numerals)
        val dpSub = "${getString(R.string.dew_point, dpVal)} · ${SahlUi.dewPointComfortLabel(this, cur.dewPointC)}"

        val windUnitStr = windUnitLabel(windUnit)
        val windVal = "${WeatherMath.formatWindValue(cur.windSpeedKmh, windUnit, numerals)} $windUnitStr"
        val gustStr = "${WeatherMath.formatWindValue(cur.windGustsKmh, windUnit, numerals)} $windUnitStr"
        val windSub = "${SahlUi.beaufortLabel(this, cur.windSpeedKmh)} · ${getString(R.string.gusts_label, gustStr)}"

        val uvNum = WeatherMath.formatNumerals(String.format(Locale.US, "%.0f", cur.uvIndex), numerals)
        val uvVal = "$uvNum · ${SahlUi.uvLabel(this, cur.uvIndex)}"

        val presUnitStr = pressureUnitLabel(pressureUnit)
        val presVal = "${WeatherMath.formatPressureValue(cur.pressureMslHpa, pressureUnit, numerals)} $presUnitStr"
        val presSub = SahlUi.pressureTrendLabel(this, cur.pressureTrend)

        val visKm = (cur.visibilityMeters / 1000.0).coerceAtLeast(0.1)
        val visVal = "${WeatherMath.formatNumerals(String.format(Locale.US, "%.0f", visKm), numerals)} ${getString(R.string.km_unit)}"
        val visSub = SahlUi.visibilityStatusLabel(this, cur.visibilityMeters)

        val cloudVal = WeatherMath.formatNumerals("${cur.cloudCoverPercent}%", numerals)
        val rainSub = getString(R.string.rain_mm_label, WeatherMath.formatPrecipMm(cur.precipMm, numerals))

        fun row(a: View, b: View) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(a, SahlUi.lp(0, WRAP_CONTENT, 1f, end = gap / 2))
            addView(b, SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2))
        }

        val h = wx.hourly
        col.addView(row(
            metricTile(R.drawable.ic_humidity, getString(R.string.humidity), humVal, dpSub, p.blue) {
                showMetricDetailSheet(
                    title = getString(R.string.humidity),
                    currentValue = humVal,
                    subtitle = dpSub,
                    hint = getString(R.string.metric_hint_humidity),
                    values = h.map { it.humidityPercent.toFloat() },
                    lineColor = p.blue,
                    formatter = { v -> WeatherMath.formatNumerals("${v.roundToInt()}%", numerals) },
                    numerals = numerals,
                )
            },
            windMetricTile(getString(R.string.wind), windVal, windSub, cur.windDirectionDeg) {
                showMetricDetailSheet(
                    title = getString(R.string.wind),
                    currentValue = windVal,
                    subtitle = "$windSub · ${SahlUi.compassLabel(this, cur.windDirectionDeg)}",
                    hint = getString(R.string.metric_hint_wind),
                    values = h.map { it.windSpeedKmh.toFloat() },
                    lineColor = p.green,
                    formatter = { v -> "${WeatherMath.formatWindValue(v.toDouble(), windUnit, numerals)} $windUnitStr" },
                    numerals = numerals,
                )
            },
        ))

        val uvTile = metricTile(R.drawable.ic_uv, getString(R.string.uv_index), uvVal, null, p.orange) {
            showMetricDetailSheet(
                title = getString(R.string.uv_index),
                currentValue = uvVal,
                subtitle = SahlUi.uvLabel(this, cur.uvIndex),
                hint = getString(R.string.metric_hint_uv),
                values = h.map { it.uvIndex.toFloat() },
                lineColor = p.orange,
                formatter = { v -> WeatherMath.formatNumerals(String.format(Locale.US, "%.1f", v), numerals) },
                numerals = numerals,
            )
        }.apply {
            addView(UvSpectrumBarView(this@MainActivity, p, cur.uvIndex), SahlUi.lp(MATCH_PARENT, SahlUi.dp(this@MainActivity, 10), top = SahlUi.dp(this@MainActivity, 8)))
        }

        val pressureTile = pressureMetricTile(getString(R.string.pressure), presVal, presSub, cur.pressureMslHpa) {
            showMetricDetailSheet(
                title = getString(R.string.pressure),
                currentValue = presVal,
                subtitle = presSub,
                hint = getString(R.string.metric_hint_pressure),
                values = h.map { it.pressureHpa.toFloat() },
                lineColor = p.gold,
                formatter = { v -> "${WeatherMath.formatPressureValue(v.toDouble(), pressureUnit, numerals)} $presUnitStr" },
                numerals = numerals,
            )
        }
        col.addView(row(uvTile, pressureTile), SahlUi.lp(top = gap))

        col.addView(row(
            metricTile(R.drawable.ic_eye, getString(R.string.visibility), visVal, visSub, p.green) {
                showMetricDetailSheet(
                    title = getString(R.string.visibility),
                    currentValue = visVal,
                    subtitle = visSub,
                    hint = getString(R.string.metric_hint_visibility),
                    values = emptyList(),
                    lineColor = p.green,
                    formatter = { it.toString() },
                    numerals = numerals,
                )
            },
            metricTile(R.drawable.ic_cloud, getString(R.string.cloud_cover), cloudVal, rainSub, p.muted) {
                showMetricDetailSheet(
                    title = getString(R.string.cloud_cover),
                    currentValue = cloudVal,
                    subtitle = rainSub,
                    hint = getString(R.string.metric_hint_clouds),
                    values = h.map { it.cloudCoverPercent.toFloat() },
                    lineColor = p.blue,
                    formatter = { v -> WeatherMath.formatNumerals("${v.roundToInt()}%", numerals) },
                    numerals = numerals,
                )
            },
        ), SahlUi.lp(top = gap))

        return col
    }

    private fun metricTile(
        iconRes: Int,
        title: String,
        value: String,
        subtitle: String?,
        tint: Int,
        onClick: () -> Unit,
    ): LinearLayout {
        val card = SahlUi.card(this, p, 14).apply {
            val r = SahlUi.dp(this@MainActivity, 20)
            background = SahlUi.ripple(SahlUi.shape(p.surface, r, SahlUi.dp(this@MainActivity, 1), p.ring), p.green, r)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(SahlUi.icon(this, iconRes, tint, 18))
        header.addView(SahlUi.label(this, title, p, 12f, color = p.muted), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 7)))
        card.addView(header)
        card.addView(SahlUi.label(this, value, p, 16.5f, bold = true, color = p.ink).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 5), 0, 0)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        })
        if (!subtitle.isNullOrBlank()) {
            card.addView(SahlUi.label(this, subtitle, p, 11f, color = p.muted).apply {
                setPadding(0, SahlUi.dp(this@MainActivity, 2), 0, 0)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        return card
    }

    private fun windMetricTile(title: String, value: String, subtitle: String, directionDeg: Int, onClick: () -> Unit): View {
        val card = SahlUi.card(this, p, 14).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val r = SahlUi.dp(this@MainActivity, 20)
            background = SahlUi.ripple(SahlUi.shape(p.surface, r, SahlUi.dp(this@MainActivity, 1), p.ring), p.green, r)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(SahlUi.icon(this, R.drawable.ic_wx_wind, p.gold, 18))
        header.addView(SahlUi.label(this, title, p, 12f, color = p.muted), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 7)))
        left.addView(header)
        left.addView(SahlUi.label(this, value, p, 16.5f, bold = true, color = p.ink).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 5), 0, 0)
            isSingleLine = true
        })
        left.addView(SahlUi.label(this, subtitle, p, 11f, color = p.muted).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 2), 0, 0)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        })
        card.addView(left, SahlUi.lp(0, WRAP_CONTENT, 1f))
        card.addView(CompassRoseView(this, p, directionDeg), SahlUi.lp(SahlUi.dp(this, 38), SahlUi.dp(this, 38), start = SahlUi.dp(this, 4)))
        return card
    }

    private fun pressureMetricTile(title: String, value: String, subtitle: String, pressureHpa: Double, onClick: () -> Unit): View {
        val card = SahlUi.card(this, p, 14).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val r = SahlUi.dp(this@MainActivity, 20)
            background = SahlUi.ripple(SahlUi.shape(p.surface, r, SahlUi.dp(this@MainActivity, 1), p.ring), p.green, r)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(SahlUi.icon(this, R.drawable.ic_pressure, p.gold, 18))
        header.addView(SahlUi.label(this, title, p, 12f, color = p.muted), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 7)))
        left.addView(header)
        left.addView(SahlUi.label(this, value, p, 15.5f, bold = true, color = p.ink).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 5), 0, 0)
            isSingleLine = true
        })
        left.addView(SahlUi.label(this, subtitle, p, 11f, color = p.muted).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 2), 0, 0)
            isSingleLine = true
        })
        card.addView(left, SahlUi.lp(0, WRAP_CONTENT, 1f))
        card.addView(PressureGaugeView(this, p, pressureHpa), SahlUi.lp(SahlUi.dp(this, 42), SahlUi.dp(this, 42), start = SahlUi.dp(this, 4)))
        return card
    }

    private fun showMetricDetailSheet(
        title: String,
        currentValue: String,
        subtitle: String,
        hint: String,
        values: List<Float>,
        lineColor: Int,
        formatter: (Float) -> String,
        numerals: NumeralStyle,
    ) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(SahlUi.label(this, currentValue, p, 32f, bold = true, color = p.ink))
        col.addView(SahlUi.label(this, subtitle, p, 13.5f, bold = true, color = p.gold).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 2), 0, SahlUi.dp(this@MainActivity, 12))
        })

        if (values.size >= 2) {
            col.addView(SahlUi.label(this, getString(R.string.detail_trend_24h), p, 12f, bold = true, color = p.muted))
            col.addView(SparklineView(this, p, values, lineColor), SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 88), top = SahlUi.dp(this, 6), bottom = SahlUi.dp(this, 10)))

            val minV = values.min()
            val maxV = values.max()
            val avgV = values.average().toFloat()
            val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun statBox(lbl: String, valStr: String) = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = SahlUi.shape(p.surfaceAlt, SahlUi.dp(this@MainActivity, 12))
                setPadding(SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 8))
                addView(SahlUi.label(this@MainActivity, lbl, p, 11f, color = p.muted).apply { gravity = Gravity.CENTER })
                addView(SahlUi.label(this@MainActivity, valStr, p, 14f, bold = true, color = p.ink).apply { gravity = Gravity.CENTER })
            }
            val gap = SahlUi.dp(this, 6)
            stats.addView(statBox(getString(R.string.detail_min), formatter(minV)), SahlUi.lp(0, WRAP_CONTENT, 1f, end = gap / 2))
            stats.addView(statBox(getString(R.string.detail_avg), formatter(avgV)), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2, end = gap / 2))
            stats.addView(statBox(getString(R.string.detail_max), formatter(maxV)), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2))
            col.addView(stats, SahlUi.lp(bottom = SahlUi.dp(this, 12)))
        }

        col.addView(SahlUi.label(this, hint, p, 13f, color = p.muted))
        SahlUi.bottomSheet(this, title, col, actions = listOf(SahlUi.Action(getString(R.string.close), primary = true)))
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
        head.addView(
            SahlUi.label(this, getString(R.string.air_quality_title), p, 15.5f, bold = true, color = p.ink),
            SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this, 8)),
        )
        head.addView(miniBadge(SahlUi.aqiLabel(this, tierKey), Color.argb(40, Color.red(tierColor), Color.green(tierColor), Color.blue(tierColor)), tierColor))
        card.addView(head)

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
            badgeRow.addView(
                miniBadge("${getString(R.string.aqi_eu_label)}  $v", p.surfaceAlt, p.ink),
                SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (badgeRow.childCount > 0) SahlUi.dp(this, 8) else 0),
            )
        }
        card.addView(badgeRow)

        val barFrac = if (aqi.usAqi != null) (aqi.usAqi / 300f) else (mainScore / 120f)
        card.addView(AqiMeterBarView(this, p, barFrac, tierColor), SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 8)))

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
            addView(SahlUi.label(this@MainActivity, label, p, 11.5f, bold = highlight, color = if (highlight) p.gold else p.muted).apply { gravity = Gravity.CENTER })
            val formatted = value?.let { WeatherMath.formatNumerals(it.roundToInt().toString(), numerals) } ?: "—"
            addView(SahlUi.label(this@MainActivity, formatted, p, 16f, bold = true, color = p.ink).apply { gravity = Gravity.CENTER })
            addView(SahlUi.label(this@MainActivity, unitStr, p, 10f, color = p.muted).apply { gravity = Gravity.CENTER })
        }
        val gap = SahlUi.dp(this, 8)
        grid.addView(particleTile(getString(R.string.dust_label), aqi.dust, highlight = risk >= 1), SahlUi.lp(0, WRAP_CONTENT, 1f, end = gap / 2))
        grid.addView(particleTile(getString(R.string.pm10_label), aqi.pm10), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2, end = gap / 2))
        grid.addView(particleTile(getString(R.string.pm25_label), aqi.pm25), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2))
        card.addView(grid)

        // Optional O3 / NO2 mini-row
        if (aqi.ozone != null || aqi.nitrogenDioxide != null) {
            val gasRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, SahlUi.dp(this@MainActivity, 8), 0, 0)
            }
            aqi.ozone?.let {
                val v = WeatherMath.formatNumerals(it.roundToInt().toString(), numerals)
                gasRow.addView(miniBadge("${getString(R.string.ozone_label)} $v $unitStr", p.surfaceAlt, p.muted))
            }
            aqi.nitrogenDioxide?.let {
                val v = WeatherMath.formatNumerals(it.roundToInt().toString(), numerals)
                gasRow.addView(
                    miniBadge("${getString(R.string.no2_label)} $v $unitStr", p.surfaceAlt, p.muted),
                    SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (gasRow.childCount > 0) SahlUi.dp(this, 8) else 0),
                )
            }
            card.addView(gasRow)
        }

        // 24-Hour Dust Outlook Sparkline
        if (aqi.hourly.size >= 3) {
            val dustSeries = aqi.hourly.map { maxOf(it.dust ?: 0.0, it.pm10 ?: 0.0).toFloat() }
            val dustHead = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, SahlUi.dp(this@MainActivity, 12), 0, SahlUi.dp(this@MainActivity, 4))
            }
            dustHead.addView(SahlUi.label(this, getString(R.string.dust_forecast_24h), p, 12f, bold = true, color = p.muted), SahlUi.lp(0, WRAP_CONTENT, 1f))
            WeatherAstronomy.computeDustPeak(aqi)?.let { peak ->
                val peakVal = WeatherMath.formatNumerals(maxOf(peak.peakDust, peak.peakPm10).roundToInt().toString(), numerals)
                val peakTime = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(peak.timeIso), numerals)
                dustHead.addView(SahlUi.label(this, getString(R.string.dust_peak_at, peakVal, peakTime), p, 11f, bold = peak.isElevated, color = if (peak.isElevated) p.orange else p.gold))
            }
            card.addView(dustHead)
            card.addView(SparklineView(this, p, dustSeries, p.orange, thresholdValue = 150f), SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 56)))
        }

        card.addView(SahlUi.label(this, SahlUi.dustAdvisory(this, risk), p, 12.5f, color = p.muted).apply {
            setPadding(0, SahlUi.dp(this@MainActivity, 10), 0, 0)
        })
        return card
    }

    private fun buildAstronomyCard(cur: CurrentWeather, numerals: NumeralStyle): View {
        val sunArc = WeatherAstronomy.computeSunArc(cur.sunriseIso, cur.sunsetIso, cur.timeIso)
        val moon = WeatherAstronomy.computeMoonPhase(System.currentTimeMillis())

        val card = SahlUi.card(this, p, 16)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(SahlUi.icon(this, R.drawable.ic_sunrise, p.gold, 20))
        head.addView(
            SahlUi.label(this, getString(R.string.astronomy_title), p, 15f, bold = true, color = p.ink),
            SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this, 8)),
        )
        if (sunArc.daylightMinutes > 0) {
            val durStr = WeatherAstronomy.formatDuration(sunArc.daylightMinutes, getString(R.string.hour_short), getString(R.string.min_short), numerals)
            head.addView(miniBadge(getString(R.string.daylight_length, durStr), p.surfaceAlt, p.gold))
        }
        card.addView(head)

        card.addView(SunArcView(this, p, sunArc), SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 96), top = SahlUi.dp(this, 8)))

        val srText = WeatherMath.formatNumerals(sunArc.sunriseTime, numerals)
        val ssText = WeatherMath.formatNumerals(sunArc.sunsetTime, numerals)
        val sunTimesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 2), SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 10))
        }
        sunTimesRow.addView(SahlUi.label(this, "${getString(R.string.sunrise)}  $srText", p, 12f, bold = true, color = p.gold), SahlUi.lp(0, WRAP_CONTENT, 1f))
        val midStatus = if (sunArc.isDaylight && sunArc.remainingMinutes > 0) {
            val rem = WeatherAstronomy.formatDuration(sunArc.remainingMinutes, getString(R.string.hour_short), getString(R.string.min_short), numerals)
            getString(R.string.daylight_remaining, rem)
        } else getString(R.string.night_time)
        sunTimesRow.addView(SahlUi.label(this, midStatus, p, 11f, color = p.muted).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
        }, SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT))
        sunTimesRow.addView(SahlUi.label(this, "${getString(R.string.sunset)}  $ssText", p, 12f, bold = true, color = p.orange).apply {
            gravity = Gravity.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_END
        }, SahlUi.lp(0, WRAP_CONTENT, 1f))
        card.addView(sunTimesRow)

        // 3-column solar mini-stats: First Light, Solar Noon, Golden Hour
        val solarStats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, SahlUi.dp(this@MainActivity, 12))
        }
        fun miniStat(title: String, valStr: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = SahlUi.shape(p.surfaceAlt, SahlUi.dp(this@MainActivity, 12))
            setPadding(SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 6))
            addView(SahlUi.label(this@MainActivity, title, p, 10f, color = p.muted).apply { gravity = Gravity.CENTER })
            addView(SahlUi.label(this@MainActivity, WeatherMath.formatNumerals(valStr, numerals), p, 12.5f, bold = true, color = p.ink).apply { gravity = Gravity.CENTER })
        }
        val gap = SahlUi.dp(this, 6)
        solarStats.addView(miniStat(getString(R.string.first_light), sunArc.firstLightTime), SahlUi.lp(0, WRAP_CONTENT, 1f, end = gap / 2))
        solarStats.addView(miniStat(getString(R.string.solar_noon), sunArc.solarNoonTime), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2, end = gap / 2))
        solarStats.addView(miniStat(getString(R.string.golden_hour), sunArc.goldenHourTime), SahlUi.lp(0, WRAP_CONTENT, 1f, start = gap / 2))
        card.addView(solarStats)

        card.addView(View(this).apply { setBackgroundColor(p.ring) }, SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 1)))

        val moonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, SahlUi.dp(this@MainActivity, 12), 0, SahlUi.dp(this@MainActivity, 2))
        }
        moonRow.addView(MoonPhaseView(this, p, moon), SahlUi.lp(SahlUi.dp(this, 52), SahlUi.dp(this, 52)))

        val moonCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        moonCol.addView(SahlUi.label(this, getString(R.string.moon_phase_label), p, 11.5f, color = p.muted))
        moonCol.addView(SahlUi.label(this, SahlUi.moonPhaseLabel(this, moon.phaseKey), p, 15.5f, bold = true, color = p.ink))
        val illumStr = WeatherMath.formatNumerals("${moon.illuminationPercent}%", numerals)
        val ageStr = WeatherMath.formatNumerals("${moon.lunarAgeDays.roundToInt().coerceAtLeast(1)}", numerals)
        val fullStr = WeatherMath.formatNumerals("${moon.daysToFullMoon}", numerals)
        moonCol.addView(
            SahlUi.label(
                this,
                "${getString(R.string.moon_illumination, illumStr)} · ${getString(R.string.moon_age_days, ageStr)} · ${getString(R.string.next_full_moon, fullStr)}",
                p, 11.5f, color = p.gold,
            )
        )
        moonRow.addView(moonCol, SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this, 14)))
        card.addView(moonRow)

        return card
    }

    private fun buildHourlyCard(
        wx: CityWeather,
        tempUnit: TempUnit,
        windUnit: WindUnit,
        numerals: NumeralStyle,
    ): View {
        val hourly = wx.hourly
        val daily = wx.daily
        val dust = wx.airQuality?.dust
        val aqiHourly = wx.airQuality?.hourly.orEmpty()
        val card = SahlUi.card(this, p, 14)

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(SahlUi.dp(this@MainActivity, 4), 0, SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 8))
        }
        head.addView(SahlUi.label(this, getString(R.string.hourly_forecast), p, 15f, bold = true, color = p.ink), SahlUi.lp(0, WRAP_CONTENT, 1f))
        val inspectBadge = miniBadge("", p.surfaceAlt, p.gold)
        head.addView(inspectBadge)
        card.addView(head)

        // Mode selector tabs
        val modeTabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, SahlUi.dp(this@MainActivity, 6))
        }
        val modeButtons = HashMap<HourlyChartMode, TextView>()

        val stripCells = ArrayList<LinearLayout>(hourly.size)
        val stripReadouts = ArrayList<TextView>(hourly.size)
        val hScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }

        fun readoutFor(idx: Int, h: HourlyForecast): String = when (selectedChartMode) {
            HourlyChartMode.TEMP -> WeatherMath.formatTempValue(h.tempC, tempUnit, numerals)
            HourlyChartMode.RAIN -> WeatherMath.formatNumerals("${h.precipProbPercent}%", numerals)
            HourlyChartMode.WIND -> WeatherMath.formatWindValue(h.windSpeedKmh, windUnit, numerals)
            HourlyChartMode.UV -> WeatherMath.formatNumerals(String.format(Locale.US, "%.0f", h.uvIndex), numerals)
            HourlyChartMode.DUST -> {
                val pref = if (h.timeIso.length >= 13) h.timeIso.substring(0, 13) else ""
                val item = aqiHourly.firstOrNull { pref.isNotEmpty() && it.timeIso.startsWith(pref) } ?: aqiHourly.getOrNull(idx)
                val v = maxOf(item?.dust ?: 0.0, item?.pm10 ?: 0.0)
                WeatherMath.formatNumerals(v.roundToInt().toString(), numerals)
            }
        }

        fun highlightCell(selectedIdx: Int) {
            stripCells.forEachIndexed { idx, cell ->
                cell.background = if (idx == selectedIdx) {
                    SahlUi.shape(p.surfaceAlt, SahlUi.dp(this, 14), SahlUi.dp(this, 1), p.gold)
                } else null
            }
            val target = stripCells.getOrNull(selectedIdx)
            if (target != null) hScroll.smoothScrollTo((target.left - SahlUi.dp(this, 48)).coerceAtLeast(0), 0)
        }

        fun updateInspect(idx: Int, h: HourlyForecast) {
            val t = if (idx == 0) getString(R.string.now) else WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(h.timeIso), numerals)
            val valStr = readoutFor(idx, h)
            val extra = when (selectedChartMode) {
                HourlyChartMode.TEMP -> SahlUi.weatherLabel(this, WeatherMath.mapWmoCode(h.weatherCode, dust).labelKey)
                HourlyChartMode.RAIN -> getString(R.string.rain_mm_label, WeatherMath.formatPrecipMm(h.precipMm, numerals))
                HourlyChartMode.WIND -> windUnitLabel(windUnit)
                HourlyChartMode.UV -> SahlUi.uvLabel(this, h.uvIndex)
                HourlyChartMode.DUST -> getString(R.string.ug_m3)
            }
            inspectBadge.text = "$t · $valStr · $extra"
            highlightCell(idx)
        }

        val sunriseFrac = daily.firstNotNullOfOrNull { WeatherAstronomy.markerFractionInHourly(it.sunriseIso, hourly) }
        val sunsetFrac = daily.firstNotNullOfOrNull { WeatherAstronomy.markerFractionInHourly(it.sunsetIso, hourly) }

        val chart = HourlyChartView(this, p, hourly, tempUnit, windUnit, numerals, sunriseFrac, sunsetFrac, aqiHourly) { idx, h ->
            updateInspect(idx, h)
        }.apply { mode = selectedChartMode }

        fun styleModeTabs() {
            modeButtons.forEach { (m, tv) ->
                val active = m == selectedChartMode
                tv.setTextColor(if (active) Color.WHITE else p.muted)
                tv.background = SahlUi.shape(
                    if (active) p.green else p.surfaceAlt,
                    SahlUi.dp(this, 14),
                    if (active) SahlUi.dp(this, 1) else 0,
                    if (active) p.gold else Color.TRANSPARENT,
                )
            }
        }

        val modes = HourlyChartMode.values()
        modes.forEachIndexed { idx, m ->
            val tv = TextView(this).apply {
                text = SahlUi.chartModeLabel(this@MainActivity, m)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 6))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedChartMode = m
                    chart.mode = m
                    styleModeTabs()
                    stripReadouts.forEachIndexed { i, rtv -> rtv.text = readoutFor(i, hourly[i]) }
                    updateInspect(chart.selectedIndex, hourly[chart.selectedIndex])
                }
            }
            modeButtons[m] = tv
            modeTabs.addView(tv, SahlUi.lp(0, WRAP_CONTENT, 1f, start = if (idx > 0) SahlUi.dp(this, 4) else 0))
        }
        styleModeTabs()
        card.addView(modeTabs)

        card.addView(chart, SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 152)))

        val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hourly.forEachIndexed { idx, h ->
            val cond = WeatherMath.mapWmoCode(h.weatherCode, dust)
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumWidth = SahlUi.dp(this@MainActivity, 58)
                setPadding(SahlUi.dp(this@MainActivity, 7), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 7), SahlUi.dp(this@MainActivity, 8))
                isClickable = true
                isFocusable = true
                setOnClickListener { chart.selectedIndex = idx }
            }
            val timeStr = if (idx == 0) getString(R.string.now) else WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(h.timeIso), numerals)
            cell.addView(SahlUi.label(this, timeStr, p, 11.5f, bold = idx == 0, color = if (idx == 0) p.gold else p.muted).apply { gravity = Gravity.CENTER })
            cell.addView(SahlUi.icon(this, SahlUi.weatherIconRes(cond.iconKind, h.isDay), null, 26), SahlUi.lp(SahlUi.dp(this, 26), SahlUi.dp(this, 26), top = SahlUi.dp(this, 5), bottom = SahlUi.dp(this, 5)))
            val rtv = SahlUi.label(this, readoutFor(idx, h), p, 13.5f, bold = true).apply { gravity = Gravity.CENTER }
            stripReadouts.add(rtv)
            cell.addView(rtv)
            stripCells.add(cell)
            strip.addView(cell, SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, end = SahlUi.dp(this, 6)))
        }

        hScroll.addView(strip)
        updateInspect(0, hourly.first())
        card.addView(hScroll)
        return card
    }

    private fun buildDailyCard(
        wx: CityWeather,
        tempUnit: TempUnit,
        windUnit: WindUnit,
        numerals: NumeralStyle,
    ): View {
        val daily = wx.daily
        val currentTempC = wx.current.tempC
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
            val dayLabel = if (idx == 0) getString(R.string.today) else runCatching { outFmt.format(inFmt.parse(d.dateIso)!!) }.getOrDefault(d.dateIso)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 10))
                background = SahlUi.ripple(null, p.green, SahlUi.dp(this@MainActivity, 12))
                isClickable = true
                isFocusable = true
                setOnClickListener { showDayDetailSheet(dayLabel, d, wx, tempUnit, windUnit, numerals) }
            }
            row.addView(SahlUi.label(this, dayLabel, p, 14f, bold = idx == 0, color = if (idx == 0) p.gold else p.ink), SahlUi.lp(SahlUi.dp(this, 62), WRAP_CONTENT))

            val iconCol = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            iconCol.addView(SahlUi.icon(this, SahlUi.weatherIconRes(cond.iconKind, true), null, 25))
            if (d.precipProbPercent >= 15) {
                iconCol.addView(SahlUi.label(this, WeatherMath.formatNumerals("${d.precipProbPercent}%", numerals), p, 10.5f, color = p.blue), SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = SahlUi.dp(this, 4)))
            }
            row.addView(iconCol, SahlUi.lp(SahlUi.dp(this, 56), WRAP_CONTENT))

            row.addView(SahlUi.label(this, WeatherMath.formatTempValue(d.lowC, tempUnit, numerals), p, 13.5f, color = p.muted).apply { gravity = Gravity.END }, SahlUi.lp(SahlUi.dp(this, 36), WRAP_CONTENT, end = SahlUi.dp(this, 8)))

            val (startF, endF) = WeatherMath.rangeBarBounds(d.lowC, d.highC, weekMin, weekMax)
            val nowDotF = if (idx == 0) {
                val span = (weekMax - weekMin).coerceAtLeast(0.5)
                ((currentTempC - weekMin) / span).toFloat().coerceIn(startF, endF)
            } else null
            row.addView(TempRangeBarView(this, p, startF, endF, nowDotF), SahlUi.lp(0, SahlUi.dp(this, 6), 1f))

            row.addView(SahlUi.label(this, WeatherMath.formatTempValue(d.highC, tempUnit, numerals), p, 14f, bold = true).apply { gravity = Gravity.END }, SahlUi.lp(SahlUi.dp(this, 38), WRAP_CONTENT, start = SahlUi.dp(this, 8)))

            card.addView(row)
            if (idx < daily.lastIndex) {
                card.addView(View(this).apply { setBackgroundColor(p.ring) }, SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 1)))
            }
        }
        return card
    }

    private fun showDayDetailSheet(
        dayLabel: String,
        d: DailyForecast,
        wx: CityWeather,
        tempUnit: TempUnit,
        windUnit: WindUnit,
        numerals: NumeralStyle,
    ) {
        val cond = WeatherMath.mapWmoCode(d.weatherCode)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, SahlUi.dp(this@MainActivity, 10))
        }
        topRow.addView(SahlUi.icon(this, SahlUi.weatherIconRes(cond.iconKind, true), null, 46))
        val infoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        infoCol.addView(SahlUi.label(this, SahlUi.weatherLabel(this, cond.labelKey), p, 16f, bold = true, color = p.gold))
        val hiStr = WeatherMath.formatTempValue(d.highC, tempUnit, numerals)
        val loStr = WeatherMath.formatTempValue(d.lowC, tempUnit, numerals)
        val fHi = WeatherMath.formatTempValue(d.feelsLikeHighC, tempUnit, numerals)
        val fLo = WeatherMath.formatTempValue(d.feelsLikeLowC, tempUnit, numerals)
        infoCol.addView(SahlUi.label(this, "${getString(R.string.hi_lo, hiStr, loStr)}  ·  ${getString(R.string.feels_like, "$fHi / $fLo")}", p, 12f, color = p.muted))
        topRow.addView(infoCol, SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this, 12)))
        col.addView(topRow)

        val dayHours = wx.extendedHourly.filter { it.timeIso.startsWith(d.dateIso) }
        if (dayHours.size >= 2) {
            col.addView(SahlUi.label(this, getString(R.string.day_hourly_curve), p, 12f, bold = true, color = p.muted))
            col.addView(
                SparklineView(this, p, dayHours.map { it.tempC.toFloat() }, p.gold),
                SahlUi.lp(MATCH_PARENT, SahlUi.dp(this, 76), top = SahlUi.dp(this, 6), bottom = SahlUi.dp(this, 10)),
            )

            // Morning / Afternoon / Evening / Night strip
            fun avgTemp(hours: IntRange): String {
                val subset = dayHours.filter { (WeatherAstronomy.parseMinutesOfDay(it.timeIso)?.div(60) ?: -1) in hours }
                val avg = if (subset.isNotEmpty()) subset.map { it.tempC }.average() else (d.highC + d.lowC) / 2.0
                return WeatherMath.formatTempValue(avg, tempUnit, numerals)
            }
            val partRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val parts = listOf(
                getString(R.string.day_part_morning) to avgTemp(6..11),
                getString(R.string.day_part_afternoon) to avgTemp(12..16),
                getString(R.string.day_part_evening) to avgTemp(17..20),
                getString(R.string.day_part_night) to avgTemp(21..23),
            )
            parts.forEachIndexed { i, (lbl, tStr) ->
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = SahlUi.shape(p.surfaceAlt, SahlUi.dp(this@MainActivity, 12))
                    setPadding(SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 8))
                    addView(SahlUi.label(this@MainActivity, lbl, p, 10.5f, color = p.muted).apply { gravity = Gravity.CENTER })
                    addView(SahlUi.label(this@MainActivity, tStr, p, 14f, bold = true, color = p.ink).apply { gravity = Gravity.CENTER })
                }
                partRow.addView(box, SahlUi.lp(0, WRAP_CONTENT, 1f, start = if (i > 0) SahlUi.dp(this, 6) else 0))
            }
            col.addView(partRow, SahlUi.lp(bottom = SahlUi.dp(this, 10)))
        }

        val rainVal = "${WeatherMath.formatNumerals("${d.precipProbPercent}%", numerals)} · ${getString(R.string.rain_mm_label, WeatherMath.formatPrecipMm(d.precipSumMm, numerals))}"
        val uvVal = "${WeatherMath.formatNumerals(String.format(Locale.US, "%.0f", d.uvIndexMax), numerals)} · ${SahlUi.uvLabel(this, d.uvIndexMax)}"
        val wUnit = windUnitLabel(windUnit)
        val windVal = "${WeatherMath.formatWindValue(d.windSpeedMaxKmh, windUnit, numerals)} $wUnit (${getString(R.string.gusts_label, WeatherMath.formatWindValue(d.windGustsMaxKmh, windUnit, numerals))})"
        val sr = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(d.sunriseIso), numerals)
        val ss = WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(d.sunsetIso), numerals)

        col.addView(SahlUi.sheetRow(this, p, getString(R.string.rain_chance), R.drawable.ic_wx_rain, trailing = rainVal) {})
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.max_uv), R.drawable.ic_uv, trailing = uvVal) {})
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.max_wind), R.drawable.ic_wx_wind, trailing = windVal) {})
        col.addView(SahlUi.sheetRow(this, p, "${getString(R.string.sunrise)} / ${getString(R.string.sunset)}", R.drawable.ic_sunrise, trailing = "$sr · $ss") {})

        SahlUi.bottomSheet(this, "$dayLabel · ${WeatherMath.formatNumerals(d.dateIso, numerals)}", col, actions = listOf(SahlUi.Action(getString(R.string.close), primary = true)))
    }

    // ------------------------------------------------------------------ World Weather Dashboard (Cities Sheet)

    private fun showCitiesSheet() {
        val arabic = SahlUi.isArabic(this)
        val tempUnit = SahlUi.tempUnit(this)
        val numerals = SahlUi.numeralStyle(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val searchBox = SahlUi.field(this, getString(R.string.search_city_hint), p)
        col.addView(searchBox, SahlUi.lp(bottom = SahlUi.dp(this, 8)))

        val popularHeader = SahlUi.label(this, getString(R.string.popular_cities), p, 12f, bold = true, color = p.muted).apply {
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 4), 0, SahlUi.dp(this@MainActivity, 4))
        }
        val popularScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val popularRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        popularScroll.addView(popularRow)
        col.addView(popularHeader)
        col.addView(popularScroll, SahlUi.lp(bottom = SahlUi.dp(this, 8)))

        val resultsHeader = SahlUi.label(this, getString(R.string.search_results), p, 12.5f, bold = true, color = p.muted).apply {
            visibility = View.GONE
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 4), 0, SahlUi.dp(this@MainActivity, 4))
        }
        val resultsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(resultsHeader)
        col.addView(resultsList)

        val savedHeader = SahlUi.label(this, getString(R.string.saved_cities), p, 12.5f, bold = true, color = p.muted).apply {
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 6), 0, SahlUi.dp(this@MainActivity, 6))
        }
        val savedList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(savedHeader)
        col.addView(savedList)

        lateinit var sheetDialog: android.app.Dialog

        fun populatePopular() {
            popularRow.removeAllViews()
            val savedIds = cities.map { it.id }.toSet()
            val quick = WeatherRepository.POPULAR_CITIES.filter { pop ->
                pop.id !in savedIds && cities.none { !it.isGps && WeatherMath.haversineKm(it.latitude, it.longitude, pop.latitude, pop.longitude) < 15.0 }
            }
            if (quick.isEmpty()) {
                popularHeader.visibility = View.GONE
                popularScroll.visibility = View.GONE
                return
            }
            popularHeader.visibility = View.VISIBLE
            popularScroll.visibility = View.VISIBLE
            quick.forEachIndexed { idx, pop ->
                val pill = TextView(this).apply {
                    text = "+ ${pop.displayName(arabic)}"
                    textSize = 12f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(p.green)
                    background = SahlUi.ripple(SahlUi.shape(p.greenSoft, SahlUi.dp(this@MainActivity, 16)), p.green, SahlUi.dp(this@MainActivity, 16))
                    setPadding(SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 7), SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 7))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val (updated, _) = WeatherRepository.addOrSelectCity(this@MainActivity, pop)
                        cities = updated
                        currentCityIndex = cities.indexOfFirst { it.id == WeatherRepository.activeCityId(this@MainActivity) }.coerceAtLeast(0)
                        sheetDialog.dismiss()
                        renderCurrentCity()
                        refreshCity(currentCity(), silent = false)
                    }
                }
                popularRow.addView(pill, SahlUi.lp(WRAP_CONTENT, WRAP_CONTENT, start = if (idx > 0) SahlUi.dp(this, 6) else 0))
            }
        }

        fun populateSaved() {
            savedList.removeAllViews()
            val minMoveIdx = if (cities.firstOrNull()?.isGps == true) 1 else 0
            cities.forEachIndexed { idx, c ->
                val wx = weatherMap[c.id]
                val isSelected = idx == currentCityIndex
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val r = SahlUi.dp(this@MainActivity, 16)
                    background = SahlUi.ripple(
                        SahlUi.shape(if (isSelected) p.greenSoft else p.surfaceAlt, r, SahlUi.dp(this@MainActivity, 1), if (isSelected) p.gold else p.ring),
                        p.green, r,
                    )
                    setPadding(SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 10), SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 10))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        sheetDialog.dismiss()
                        selectCity(idx)
                    }
                }

                val iconRes = if (wx != null) {
                    val cond = WeatherMath.mapWmoCode(wx.current.weatherCode, wx.airQuality?.dust)
                    SahlUi.weatherIconRes(cond.iconKind, wx.current.isDay)
                } else if (c.isGps) R.drawable.ic_location else R.drawable.ic_wx_partly_cloudy_day
                card.addView(SahlUi.icon(this, iconRes, null, 30))

                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val titleRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                if (c.isGps) {
                    titleRow.addView(SahlUi.icon(this, R.drawable.ic_location, p.green, 13).apply {
                        (layoutParams as LinearLayout.LayoutParams).marginEnd = SahlUi.dp(this@MainActivity, 4)
                    })
                }
                titleRow.addView(SahlUi.label(this, c.displayName(arabic), p, 14.5f, bold = true, color = p.ink).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
                info.addView(titleRow)

                val subParts = ArrayList<String>()
                if (wx != null) {
                    val cond = WeatherMath.mapWmoCode(wx.current.weatherCode, wx.airQuality?.dust)
                    subParts.add(SahlUi.weatherLabel(this, cond.labelKey))
                    if (wx.utcOffsetSeconds != 0) {
                        subParts.add(WeatherMath.formatCityLocalTime(System.currentTimeMillis(), wx.utcOffsetSeconds, numerals))
                    }
                    val hi = WeatherMath.formatTempValue(wx.current.todayHighC, tempUnit, numerals)
                    val lo = WeatherMath.formatTempValue(wx.current.todayLowC, tempUnit, numerals)
                    subParts.add("$hi/$lo")
                } else if (c.country.isNotBlank()) {
                    subParts.add(c.country)
                }
                info.addView(SahlUi.label(this, subParts.joinToString(" · "), p, 11f, color = p.muted).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
                card.addView(info, SahlUi.lp(0, WRAP_CONTENT, 1f, start = SahlUi.dp(this, 10), end = SahlUi.dp(this, 6)))

                if (wx != null) {
                    wx.airQuality?.let { aqi ->
                        val aqiColor = SahlUi.aqiColor(p, WeatherMath.aqiTierKey(aqi))
                        card.addView(View(this).apply { background = SahlUi.oval(aqiColor) }, SahlUi.lp(SahlUi.dp(this, 7), SahlUi.dp(this, 7), end = SahlUi.dp(this, 6)))
                    }
                    card.addView(SahlUi.label(this, WeatherMath.formatTempValue(wx.current.tempC, tempUnit, numerals), p, 18f, bold = true, color = p.ink))
                }

                if (!c.isGps && idx > minMoveIdx) {
                    card.addView(SahlUi.iconButton(this, R.drawable.ic_arrow_up, getString(R.string.move_up), p, p.muted, 34) {
                        val activeId = currentCity().id
                        cities = WeatherRepository.moveCityUp(this, c.id)
                        currentCityIndex = cities.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
                        populateSaved()
                        renderCurrentCity()
                    })
                }
                if (cities.size > 1 && !c.isGps) {
                    card.addView(SahlUi.iconButton(this, R.drawable.ic_delete, getString(R.string.delete), p, p.muted, 34) {
                        cities = WeatherRepository.removeCity(this, c.id)
                        weatherMap.remove(c.id)
                        val activeId = WeatherRepository.activeCityId(this)
                        currentCityIndex = cities.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
                        populateSaved()
                        populatePopular()
                        renderCurrentCity()
                        WeatherWidgetProvider.updateAll(this)
                    })
                }
                savedList.addView(card, SahlUi.lp(bottom = SahlUi.dp(this, 8)))
            }
            savedList.addView(SahlUi.sheetRow(this, p, getString(R.string.use_gps_city), R.drawable.ic_location) {
                sheetDialog.dismiss()
                if (WeatherRepository.hasLocationPermission(this)) refreshGpsAndFetch()
                else requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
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
                    populatePopular()
                    return
                }
                popularHeader.visibility = View.GONE
                popularScroll.visibility = View.GONE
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
                                            val matchedPop = WeatherRepository.POPULAR_CITIES.firstOrNull {
                                                WeatherMath.haversineKm(it.latitude, it.longitude, g.latitude, g.longitude) < 25.0
                                            }
                                            val newCity = matchedPop ?: SavedCity(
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

        populatePopular()
        populateSaved()
        sheetDialog = SahlUi.bottomSheet(this, getString(R.string.cities_title), col)

        // Silently refresh any saved city cache older than 15 minutes
        val now = System.currentTimeMillis()
        cities.forEach { c ->
            val cached = weatherMap[c.id]
            if (cached == null || now - cached.fetchedAtMillis > 15L * 60L * 1000L) {
                refreshCity(c, silent = true) {
                    if (sheetDialog.isShowing) {
                        populateSaved()
                        SahlUi.applyFont(savedList)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ Upgraded Settings Sheet

    private fun showSettingsSheet() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tempUnit = SahlUi.tempUnit(this)
        val windUnit = SahlUi.windUnit(this)
        val pressureUnit = SahlUi.pressureUnit(this)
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
            trailing = windUnitLabel(windUnit)) {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.wind_unit), listOf(
                SahlUi.Option(getString(R.string.kmh_unit), R.drawable.ic_wx_wind, selected = windUnit == WindUnit.KMH) {
                    SahlUi.setWindUnit(this, WindUnit.KMH); renderCurrentCity()
                },
                SahlUi.Option(getString(R.string.ms_unit), R.drawable.ic_wx_wind, selected = windUnit == WindUnit.MS) {
                    SahlUi.setWindUnit(this, WindUnit.MS); renderCurrentCity()
                },
                SahlUi.Option(getString(R.string.mph_unit), R.drawable.ic_wx_wind, selected = windUnit == WindUnit.MPH) {
                    SahlUi.setWindUnit(this, WindUnit.MPH); renderCurrentCity()
                },
            ))
        })

        col.addView(SahlUi.sheetRow(this, p, getString(R.string.pressure_unit), R.drawable.ic_pressure,
            trailing = pressureUnitLabel(pressureUnit)) {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.pressure_unit), listOf(
                SahlUi.Option(getString(R.string.hpa_unit), R.drawable.ic_pressure, selected = pressureUnit == PressureUnit.HPA) {
                    SahlUi.setPressureUnit(this, PressureUnit.HPA); renderCurrentCity()
                },
                SahlUi.Option(getString(R.string.inhg_unit), R.drawable.ic_pressure, selected = pressureUnit == PressureUnit.INHG) {
                    SahlUi.setPressureUnit(this, PressureUnit.INHG); renderCurrentCity()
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

        val notifTrailing = notifStatusSummary(numerals)
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.notif_hub_title), R.drawable.ic_aqi,
            trailing = notifTrailing) {
            d.dismiss()
            showNotificationsSheet()
        })

        col.addView(SahlUi.toggleRowInPlace(this, p, getString(R.string.auto_updates), R.drawable.ic_download, Updater.automatic(this)) { on ->
            Updater.setAutomatic(this, on)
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

    private fun notifStatusSummary(numerals: NumeralStyle): String {
        val briefingOn = SahlUi.morningBriefingEnabled(this)
        val eveningOn = SahlUi.eveningPreviewEnabled(this)
        val alertsOn = SahlUi.weatherAlertsEnabled(this)
        val liveOn = SahlUi.ongoingWeatherNotifEnabled(this)
        val anyOn = briefingOn || eveningOn || alertsOn || liveOn
        if (!anyOn) return getString(R.string.notif_status_off)

        val healthy = SahlNotif.areNotificationsEnabled(this) && SahlNotif.canScheduleExactAlarms(this)
        if (!healthy) return getString(R.string.notif_status_fix)

        if (briefingOn) {
            val t = WeatherMath.formatNumerals(
                String.format(Locale.US, "%02d:%02d", SahlUi.briefingHour(this), SahlUi.briefingMinute(this)),
                numerals,
            )
            return "$t · ${getString(R.string.notif_status_active)}"
        }
        return getString(R.string.notif_status_active)
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        runCatching { startActivity(intent) }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { startActivity(intent) }.onFailure {
                runCatching {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }
            }
        }
    }

    private fun openBatteryOptimizationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
    }

    private fun formatShortTime(millis: Long, numerals: NumeralStyle): String {
        if (millis <= 0L) return "—"
        val fmt = SimpleDateFormat("EEE HH:mm", Locale.getDefault())
        return WeatherMath.formatNumerals(fmt.format(Date(millis)), numerals)
    }

    private fun showNotificationsSheet() {
        val numerals = SahlUi.numeralStyle(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var d: android.app.Dialog

        val notifOk = SahlNotif.areNotificationsEnabled(this)
        val exactOk = SahlNotif.canScheduleExactAlarms(this)
        val batteryOk = SahlNotif.isIgnoringBatteryOptimizations(this)
        val allGood = notifOk && exactOk && batteryOk

        // Delivery Health Card
        val healthCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val stroke = if (allGood) p.green else p.gold
            background = SahlUi.shape(p.surfaceAlt, SahlUi.dp(this@MainActivity, 18), SahlUi.dp(this@MainActivity, 1), stroke)
            setPadding(SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 12), SahlUi.dp(this@MainActivity, 10))
        }
        healthCard.addView(SahlUi.label(this, getString(R.string.notif_health_title), p, 13f, bold = true, color = if (allGood) p.green else p.gold))

        fun healthRow(label: String, ok: Boolean, onTap: () -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = SahlUi.dp(this@MainActivity, 38)
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 4))
            addView(View(this@MainActivity).apply {
                background = SahlUi.oval(if (ok) p.green else p.gold)
            }, SahlUi.lp(SahlUi.dp(this@MainActivity, 8), SahlUi.dp(this@MainActivity, 8), end = SahlUi.dp(this@MainActivity, 10)))
            addView(SahlUi.label(this@MainActivity, label, p, 13f, color = p.ink), SahlUi.lp(0, WRAP_CONTENT, 1f))
            addView(SahlUi.label(
                this@MainActivity,
                getString(if (ok) R.string.notif_health_ok else R.string.notif_health_fix),
                p,
                11.5f,
                bold = !ok,
                color = if (ok) p.green else p.gold,
            ))
            isClickable = true
            isFocusable = true
            setOnClickListener { onTap() }
        }

        healthCard.addView(healthRow(getString(R.string.notif_perm_notifications), notifOk) {
            if (!SahlNotif.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            } else {
                openNotificationSettings()
            }
        }, SahlUi.lp(top = SahlUi.dp(this, 6)))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            healthCard.addView(healthRow(getString(R.string.notif_perm_exact_alarms), exactOk) {
                openExactAlarmSettings()
            })
        }

        healthCard.addView(healthRow(getString(R.string.notif_perm_battery), batteryOk) {
            openBatteryOptimizationSettings()
        })

        // Schedule & sync telemetry footer
        val nextBriefingMs = SahlUi.nextBriefingMillis(this)
        val nextCheckMs = SahlUi.nextAlertCheckMillis(this)
        val lastSyncMs = SahlUi.lastBgSyncMillis(this)
        val telemetryParts = mutableListOf<String>()
        if (nextBriefingMs > 0L) {
            telemetryParts.add(getString(R.string.notif_next_briefing, formatShortTime(nextBriefingMs, numerals)))
        }
        if (nextCheckMs > 0L) {
            telemetryParts.add(getString(R.string.notif_next_check, formatShortTime(nextCheckMs, numerals)))
        }
        telemetryParts.add(getString(R.string.notif_last_sync, formatShortTime(lastSyncMs, numerals)))
        healthCard.addView(SahlUi.label(this, telemetryParts.joinToString("\n"), p, 11f, color = p.muted).apply {
            setPadding(SahlUi.dp(this@MainActivity, 4), SahlUi.dp(this@MainActivity, 6), SahlUi.dp(this@MainActivity, 4), 0)
        })
        col.addView(healthCard, SahlUi.lp(bottom = SahlUi.dp(this, 10)))

        // Morning Briefing toggle + time picker
        col.addView(SahlUi.toggleRowInPlace(this, p, getString(R.string.morning_briefing_toggle), R.drawable.ic_sunrise, SahlUi.morningBriefingEnabled(this)) { on ->
            SahlUi.setMorningBriefingEnabled(this, on)
            if (on && !SahlNotif.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
            WeatherAlertReceiver.syncSchedules(this)
        })

        val curBriefH = SahlUi.briefingHour(this)
        val curBriefM = SahlUi.briefingMinute(this)
        val curBriefLabel = WeatherMath.formatNumerals(String.format(Locale.US, "%02d:%02d", curBriefH, curBriefM), numerals)
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.briefing_time), R.drawable.ic_sunrise, trailing = curBriefLabel) {
            d.dismiss()
            val times = listOf(5 to 30, 6 to 0, 6 to 30, 7 to 0, 7 to 30, 8 to 0, 8 to 30, 9 to 0, 10 to 0)
            SahlUi.optionsSheet(this, getString(R.string.briefing_time), times.map { (hr, min) ->
                val lbl = WeatherMath.formatNumerals(String.format(Locale.US, "%02d:%02d", hr, min), numerals)
                SahlUi.Option(lbl, R.drawable.ic_sunrise, selected = curBriefH == hr && curBriefM == min) {
                    SahlUi.setBriefingHour(this, hr)
                    SahlUi.setBriefingMinute(this, min)
                    WeatherAlertReceiver.syncSchedules(this)
                }
            })
        })

        // Evening Tomorrow Preview toggle + time picker
        col.addView(SahlUi.toggleRowInPlace(this, p, getString(R.string.evening_preview_toggle), R.drawable.ic_moon, SahlUi.eveningPreviewEnabled(this)) { on ->
            SahlUi.setEveningPreviewEnabled(this, on)
            if (on && !SahlNotif.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
            WeatherAlertReceiver.syncSchedules(this)
        })

        val curEveH = SahlUi.eveningHour(this)
        val curEveM = SahlUi.eveningMinute(this)
        val curEveLabel = WeatherMath.formatNumerals(String.format(Locale.US, "%02d:%02d", curEveH, curEveM), numerals)
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.evening_preview_time), R.drawable.ic_moon, trailing = curEveLabel) {
            d.dismiss()
            val times = listOf(19, 20, 21, 22)
            SahlUi.optionsSheet(this, getString(R.string.evening_preview_time), times.map { hr ->
                val lbl = WeatherMath.formatNumerals(String.format(Locale.US, "%02d:00", hr), numerals)
                SahlUi.Option(lbl, R.drawable.ic_moon, selected = curEveH == hr) {
                    SahlUi.setEveningHour(this, hr)
                    SahlUi.setEveningMinute(this, 0)
                    WeatherAlertReceiver.syncSchedules(this)
                }
            })
        })

        // Severe Weather Alerts
        col.addView(SahlUi.toggleRowInPlace(this, p, getString(R.string.weather_alerts_toggle), R.drawable.ic_wx_dust, SahlUi.weatherAlertsEnabled(this)) { on ->
            SahlUi.setWeatherAlertsEnabled(this, on)
            if (on && !SahlNotif.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
            WeatherAlertReceiver.syncSchedules(this)
        })

        val curInterval = SahlUi.alertIntervalHours(this)
        val curIntervalLabel = WeatherMath.formatNumerals("${curInterval}${getString(R.string.hour_short)}", numerals)
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.alert_interval_label), R.drawable.ic_refresh, trailing = curIntervalLabel) {
            d.dismiss()
            SahlUi.optionsSheet(this, getString(R.string.alert_interval_label), listOf(1, 2, 3, 6).map { hrs ->
                val lbl = WeatherMath.formatNumerals("${hrs}${getString(R.string.hour_short)}", numerals)
                SahlUi.Option(lbl, R.drawable.ic_refresh, selected = curInterval == hrs) {
                    SahlUi.setAlertIntervalHours(this, hrs)
                    WeatherAlertReceiver.syncSchedules(this)
                }
            })
        })

        col.addView(SahlUi.toggleRowInPlace(this, p, getString(R.string.quiet_hours_toggle), R.drawable.ic_moon, SahlUi.quietHoursEnabled(this)) { on ->
            SahlUi.setQuietHoursEnabled(this, on)
        })

        col.addView(SahlUi.toggleRowInPlace(this, p, getString(R.string.monitor_all_cities_toggle), R.drawable.ic_location, SahlUi.monitorAllCities(this)) { on ->
            SahlUi.setMonitorAllCities(this, on)
        })

        // Live Weather Bar (persistent silent notification)
        col.addView(SahlUi.toggleRowInPlace(this, p, getString(R.string.live_weather_bar_toggle), R.drawable.ic_temp, SahlUi.ongoingWeatherNotifEnabled(this)) { on ->
            SahlUi.setOngoingWeatherNotifEnabled(this, on)
            if (on) {
                if (!SahlNotif.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
                } else {
                    weatherMap[currentCity().id]?.let { wx ->
                        WeatherAlertReceiver.updateOngoingLiveBar(this, currentCity(), wx)
                    }
                }
            } else {
                SahlNotif.cancel(this, SahlNotif.NOTIF_ID_ONGOING)
            }
            WeatherAlertReceiver.syncSchedules(this)
        })

        // Test & Verify actions
        col.addView(SahlUi.sheetRow(this, p, getString(R.string.send_test_briefing), R.drawable.ic_aqi) {
            if (!SahlNotif.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            } else {
                weatherMap[currentCity().id]?.let { wx ->
                    WeatherAlertReceiver.postMorningBriefing(this, currentCity(), wx)
                    Toast.makeText(this, getString(R.string.test_briefing_sent), Toast.LENGTH_SHORT).show()
                }
            }
        })

        col.addView(SahlUi.sheetRow(this, p, getString(R.string.test_scheduled_alarm), R.drawable.ic_sunrise) {
            if (!SahlNotif.hasPermission(this) && Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            } else {
                WeatherAlertReceiver.scheduleTestAlarmIn15s(this)
                Toast.makeText(this, getString(R.string.test_alarm_scheduled), Toast.LENGTH_LONG).show()
            }
        })

        d = SahlUi.bottomSheet(this, getString(R.string.notif_hub_title), col)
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
        } else if (requestCode == REQ_NOTIFICATIONS && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            WeatherAlertReceiver.syncSchedules(this)
            if (SahlUi.ongoingWeatherNotifEnabled(this)) {
                weatherMap[currentCity().id]?.let { wx ->
                    WeatherAlertReceiver.updateOngoingLiveBar(this, currentCity(), wx)
                }
            }
        }
    }
}
