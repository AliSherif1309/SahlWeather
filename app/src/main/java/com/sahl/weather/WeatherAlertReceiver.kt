package com.sahl.weather

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Reliable pure-platform AlarmManager scheduler & receiver for:
 * - Morning Weather Briefing (exact alarm when allowed + catch-up window)
 * - Evening Tomorrow Preview (exact alarm when allowed + tomorrow delta)
 * - Periodic Weather Alert checks (Dust, Rain/Thunderstorm, Heat, UV, Wind Gusts)
 * - Optional persistent silent Live Weather Bar
 * - 15-second Test Scheduled Alarm for instant verification
 * - Notification inline actions (Refresh, Mute 12h)
 */
class WeatherAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appCtx = context.applicationContext

        if (action == ACTION_NOTIF_MUTE_12H) {
            val type = intent.getStringExtra(EXTRA_ALERT_TYPE) ?: return
            val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
            SahlUi.setMutedAlertUntil(appCtx, type, System.currentTimeMillis() + TWELVE_HOURS_MS)
            if (notifId > 0) SahlNotif.cancel(appCtx, notifId)
            return
        }

        if (action !in ASYNC_ACTIONS) return

        val pendingResult = goAsync()
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sahlweather:bg_sync")?.apply {
                setReferenceCounted(false)
                acquire(25_000L)
            }
        }.getOrNull()

        val exec = Executors.newSingleThreadExecutor()
        exec.execute {
            try {
                when (action) {
                    ACTION_MORNING_BRIEFING -> handleMorningBriefing(appCtx)
                    ACTION_EVENING_PREVIEW -> handleEveningPreview(appCtx)
                    ACTION_ALERT_CHECK -> handleAlertCheck(appCtx)
                    ACTION_TEST_ALARM -> handleTestAlarm(appCtx)
                    ACTION_NOTIF_REFRESH -> handleNotifRefresh(appCtx, intent)
                }
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                exec.shutdown()
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MORNING_BRIEFING = "com.sahl.weather.action.MORNING_BRIEFING"
        const val ACTION_EVENING_PREVIEW = "com.sahl.weather.action.EVENING_PREVIEW"
        const val ACTION_ALERT_CHECK = "com.sahl.weather.action.ALERT_CHECK"
        const val ACTION_TEST_ALARM = "com.sahl.weather.action.TEST_ALARM"
        const val ACTION_NOTIF_REFRESH = "com.sahl.weather.action.NOTIF_REFRESH"
        const val ACTION_NOTIF_MUTE_12H = "com.sahl.weather.action.NOTIF_MUTE_12H"

        const val EXTRA_ALERT_TYPE = "extra_alert_type"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val EXTRA_CITY_ID = "extra_city_id"
        const val EXTRA_REFRESH_KIND = "extra_refresh_kind"

        private val ASYNC_ACTIONS = setOf(
            ACTION_MORNING_BRIEFING,
            ACTION_EVENING_PREVIEW,
            ACTION_ALERT_CHECK,
            ACTION_TEST_ALARM,
            ACTION_NOTIF_REFRESH,
        )

        private const val REQ_BRIEFING = 7201
        private const val REQ_EVENING = 7202
        private const val REQ_ALERT_CHECK = 7203
        private const val REQ_TEST_ALARM = 7204
        private const val REQ_REFRESH_BASE = 7210
        private const val REQ_MUTE_BASE = 7250

        private const val PREF_LAST_DUST_MS = "last_dust_alert_ms"
        private const val PREF_LAST_RAIN_MS = "last_rain_alert_ms"
        private const val PREF_LAST_HEAT_MS = "last_heat_alert_ms"
        private const val PREF_LAST_UV_MS = "last_uv_alert_ms"
        private const val PREF_LAST_WIND_MS = "last_wind_alert_ms"

        private const val TWELVE_HOURS_MS = 12L * 60L * 60L * 1000L
        private const val HOUR_MS = 60L * 60L * 1000L

        fun todayIso(nowMillis: Long = System.currentTimeMillis()): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))

        private fun activeCity(context: Context): SavedCity {
            val cities = WeatherRepository.loadCities(context)
            val activeId = WeatherRepository.activeCityId(context)
            return cities.firstOrNull { it.id == activeId } ?: cities.first()
        }

        private fun handleMorningBriefing(appCtx: Context) {
            // Always re-arm tomorrow's exact alarm FIRST so it is never lost on errors.
            scheduleBriefing(appCtx)
            if (!SahlUi.morningBriefingEnabled(appCtx)) return

            val city = activeCity(appCtx)
            val fresh = WeatherRepository.fetchWeatherQuick(appCtx, city).getOrNull()
            val wx = fresh ?: WeatherRepository.loadCachedWeather(appCtx, city.id)
            val now = System.currentTimeMillis()
            if (fresh != null) {
                SahlUi.setLastBgSyncMillis(appCtx, now)
                SahlUi.setLastBgSyncStatus(appCtx, "ok")
                WeatherWidgetProvider.updateAll(appCtx)
                updateOngoingLiveBar(appCtx, city, fresh)
                checkAndNotifyAlerts(appCtx, city, fresh)
            } else {
                SahlUi.setLastBgSyncStatus(appCtx, "offline")
                WeatherSyncJobService.scheduleOneShotRetry(appCtx)
            }
            if (wx != null) {
                postMorningBriefing(appCtx, city, wx, fromCache = fresh == null)
                SahlUi.setLastBriefingDate(appCtx, todayIso(now))
            }
        }

        private fun handleEveningPreview(appCtx: Context) {
            // Re-arm tomorrow's evening preview FIRST.
            scheduleEvening(appCtx)
            if (!SahlUi.eveningPreviewEnabled(appCtx)) return

            val city = activeCity(appCtx)
            val fresh = WeatherRepository.fetchWeatherQuick(appCtx, city).getOrNull()
            val wx = fresh ?: WeatherRepository.loadCachedWeather(appCtx, city.id)
            val now = System.currentTimeMillis()
            if (fresh != null) {
                SahlUi.setLastBgSyncMillis(appCtx, now)
                SahlUi.setLastBgSyncStatus(appCtx, "ok")
                WeatherWidgetProvider.updateAll(appCtx)
                updateOngoingLiveBar(appCtx, city, fresh)
            } else {
                SahlUi.setLastBgSyncStatus(appCtx, "offline")
                WeatherSyncJobService.scheduleOneShotRetry(appCtx)
            }
            if (wx != null) {
                postEveningPreview(appCtx, city, wx)
                SahlUi.setLastEveningDate(appCtx, todayIso(now))
            }
        }

        private fun handleAlertCheck(appCtx: Context) {
            // Re-arm next periodic alert check FIRST.
            scheduleAlertCheck(appCtx)
            if (!SahlUi.weatherAlertsEnabled(appCtx) && !SahlUi.ongoingWeatherNotifEnabled(appCtx)) return

            performBackgroundSync(appCtx)
        }

        private fun handleTestAlarm(appCtx: Context) {
            val city = activeCity(appCtx)
            val fresh = WeatherRepository.fetchWeatherQuick(appCtx, city).getOrNull()
            val wx = fresh ?: WeatherRepository.loadCachedWeather(appCtx, city.id)
            val localized = SahlUi.localize(appCtx)
            val numerals = SahlUi.numeralStyle(appCtx)
            val unit = SahlUi.tempUnit(appCtx)
            val now = System.currentTimeMillis()
            val timeStr = WeatherMath.formatNumerals(
                SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now)),
                numerals,
            )
            val pill = if (wx != null) {
                WeatherMath.formatTempValue(wx.current.tempC, unit, numerals)
            } else {
                timeStr
            }
            val iconRes = if (wx != null) {
                val cond = WeatherMath.mapWmoCode(wx.current.weatherCode, wx.airQuality?.dust)
                SahlUi.weatherIconRes(cond.iconKind, wx.current.isDay)
            } else {
                R.drawable.ic_check
            }
            SahlNotif.notifyRich(
                ctx = appCtx,
                id = SahlNotif.NOTIF_ID_TEST_ALARM,
                channelId = SahlNotif.CHANNEL_ALERTS,
                title = localized.getString(R.string.notif_test_alarm_title),
                body = localized.getString(R.string.notif_test_alarm_body, timeStr),
                subtitle = localized.getString(R.string.notif_test_alarm_body, timeStr),
                pillText = pill,
                amber = false,
                iconRes = iconRes,
                priorityHigh = true,
            )
            if (fresh != null) {
                SahlUi.setLastBgSyncMillis(appCtx, now)
                SahlUi.setLastBgSyncStatus(appCtx, "ok")
                WeatherWidgetProvider.updateAll(appCtx)
                updateOngoingLiveBar(appCtx, city, fresh)
            }
        }

        private fun handleNotifRefresh(appCtx: Context, intent: Intent) {
            val kind = intent.getStringExtra(EXTRA_REFRESH_KIND) ?: "briefing"
            val city = activeCity(appCtx)
            val fresh = WeatherRepository.fetchWeatherQuick(appCtx, city).getOrNull()
            val wx = fresh ?: WeatherRepository.loadCachedWeather(appCtx, city.id)
            if (fresh != null) {
                SahlUi.setLastBgSyncMillis(appCtx, System.currentTimeMillis())
                SahlUi.setLastBgSyncStatus(appCtx, "ok")
                WeatherWidgetProvider.updateAll(appCtx)
            }
            if (wx != null) {
                when (kind) {
                    "evening" -> postEveningPreview(appCtx, city, wx)
                    "ongoing" -> updateOngoingLiveBar(appCtx, city, wx)
                    else -> postMorningBriefing(appCtx, city, wx, fromCache = fresh == null)
                }
            }
        }

        /**
         * Shared background sync used by both AlarmManager periodic checks and WeatherSyncJobService.
         * Fetches active city (or up to 6 saved cities if monitorAllCities is enabled),
         * checks alerts, updates widgets & ongoing live bar, and catches up missed briefings.
         */
        fun performBackgroundSync(appCtx: Context): Boolean {
            val allCities = WeatherRepository.loadCities(appCtx)
            val active = activeCity(appCtx)
            val targets = if (SahlUi.monitorAllCities(appCtx)) {
                allCities.take(6)
            } else {
                listOf(active)
            }

            var anySuccess = false
            var activeWeather: CityWeather? = null
            for (c in targets) {
                val fresh = WeatherRepository.fetchWeatherQuick(appCtx, c).getOrNull()
                if (fresh != null) {
                    anySuccess = true
                    if (c.id == active.id) activeWeather = fresh
                    checkAndNotifyAlerts(
                        context = appCtx,
                        city = c,
                        weather = fresh,
                        cityIndexOffset = if (SahlUi.monitorAllCities(appCtx)) allCities.indexOfFirst { it.id == c.id }.coerceAtLeast(0) else 0,
                    )
                }
            }

            val now = System.currentTimeMillis()
            if (anySuccess) {
                SahlUi.setLastBgSyncMillis(appCtx, now)
                SahlUi.setLastBgSyncStatus(appCtx, "ok")
                WeatherWidgetProvider.updateAll(appCtx)
                if (activeWeather != null) {
                    updateOngoingLiveBar(appCtx, active, activeWeather)
                }
            } else {
                SahlUi.setLastBgSyncStatus(appCtx, "offline")
            }

            val wxForCatchUp = activeWeather ?: WeatherRepository.loadCachedWeather(appCtx, active.id)
            runCatchUpIfNeeded(appCtx, active, wxForCatchUp, fromCache = activeWeather == null)
            return anySuccess
        }

        fun runCatchUpIfNeeded(
            appCtx: Context,
            city: SavedCity,
            weather: CityWeather?,
            fromCache: Boolean,
        ) {
            val now = System.currentTimeMillis()
            val today = todayIso(now)
            if (SahlUi.morningBriefingEnabled(appCtx) && weather != null) {
                val due = WeatherAstronomy.shouldCatchUpDailyBriefing(
                    nowMillis = now,
                    targetHour = SahlUi.briefingHour(appCtx),
                    targetMinute = SahlUi.briefingMinute(appCtx),
                    lastSentDateIso = SahlUi.lastBriefingDate(appCtx),
                    todayDateIso = today,
                    maxCatchUpMinutes = 240,
                )
                if (due) {
                    postMorningBriefing(appCtx, city, weather, fromCache = fromCache)
                    SahlUi.setLastBriefingDate(appCtx, today)
                }
            }
            if (SahlUi.eveningPreviewEnabled(appCtx) && weather != null) {
                val dueEvening = WeatherAstronomy.shouldCatchUpDailyBriefing(
                    nowMillis = now,
                    targetHour = SahlUi.eveningHour(appCtx),
                    targetMinute = SahlUi.eveningMinute(appCtx),
                    lastSentDateIso = SahlUi.lastEveningDate(appCtx),
                    todayDateIso = today,
                    maxCatchUpMinutes = 180,
                )
                if (dueEvening) {
                    postEveningPreview(appCtx, city, weather)
                    SahlUi.setLastEveningDate(appCtx, today)
                }
            }
        }

        /**
         * Called by MainActivity and home screen widgets whenever fresh weather is fetched.
         */
        fun onFreshWeatherFetched(context: Context, city: SavedCity, weather: CityWeather) {
            val appCtx = context.applicationContext
            val activeId = WeatherRepository.activeCityId(appCtx)
            if (city.id == activeId) {
                updateOngoingLiveBar(appCtx, city, weather)
            }
            val cities = WeatherRepository.loadCities(appCtx)
            val idxOffset = if (SahlUi.monitorAllCities(appCtx)) {
                cities.indexOfFirst { it.id == city.id }.coerceAtLeast(0)
            } else 0
            checkAndNotifyAlerts(appCtx, city, weather, cityIndexOffset = idxOffset)
            syncSchedules(appCtx)
        }

        // ------------------------------------------------------------------ Alarm Scheduling

        fun syncSchedules(context: Context) {
            val appCtx = context.applicationContext
            scheduleBriefing(appCtx)
            scheduleEvening(appCtx)
            scheduleAlertCheck(appCtx)
            WeatherSyncJobService.syncPeriodicJob(appCtx)
            if (!SahlUi.ongoingWeatherNotifEnabled(appCtx)) {
                SahlNotif.cancel(appCtx, SahlNotif.NOTIF_ID_ONGOING)
            }
        }

        fun scheduleNextBriefing(context: Context) = scheduleBriefing(context)

        fun cancelBriefing(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(briefingPendingIntent(context))
            SahlUi.setNextBriefingMillis(context, 0L)
        }

        private fun scheduleBriefing(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = briefingPendingIntent(context)
            am.cancel(pi)
            if (!SahlUi.morningBriefingEnabled(context)) {
                SahlUi.setNextBriefingMillis(context, 0L)
                return
            }
            val triggerMs = WeatherAstronomy.computeNextDailyTriggerMillis(
                nowMillis = System.currentTimeMillis(),
                hour = SahlUi.briefingHour(context),
                minute = SahlUi.briefingMinute(context),
            )
            setAlarmSafe(context, am, triggerMs, pi)
            SahlUi.setNextBriefingMillis(context, triggerMs)
        }

        private fun scheduleEvening(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = eveningPendingIntent(context)
            am.cancel(pi)
            if (!SahlUi.eveningPreviewEnabled(context)) {
                SahlUi.setNextEveningMillis(context, 0L)
                return
            }
            val triggerMs = WeatherAstronomy.computeNextDailyTriggerMillis(
                nowMillis = System.currentTimeMillis(),
                hour = SahlUi.eveningHour(context),
                minute = SahlUi.eveningMinute(context),
            )
            setAlarmSafe(context, am, triggerMs, pi)
            SahlUi.setNextEveningMillis(context, triggerMs)
        }

        private fun scheduleAlertCheck(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = alertCheckPendingIntent(context)
            am.cancel(pi)
            val needed = SahlUi.weatherAlertsEnabled(context) || SahlUi.ongoingWeatherNotifEnabled(context)
            if (!needed) {
                SahlUi.setNextAlertCheckMillis(context, 0L)
                return
            }
            val intervalMs = SahlUi.alertIntervalHours(context) * HOUR_MS
            val triggerMs = System.currentTimeMillis() + intervalMs
            setAlarmSafe(context, am, triggerMs, pi)
            SahlUi.setNextAlertCheckMillis(context, triggerMs)
        }

        fun scheduleTestAlarmIn15s(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = testAlarmPendingIntent(context)
            am.cancel(pi)
            val triggerMs = System.currentTimeMillis() + 15_000L
            setAlarmSafe(context, am, triggerMs, pi)
        }

        private fun setAlarmSafe(context: Context, am: AlarmManager, triggerMs: Long, pi: PendingIntent) {
            val exactAllowed = SahlNotif.canScheduleExactAlarms(context)
            if (exactAllowed) {
                val ok = runCatching {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                }.isSuccess
                if (ok) return
            }
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        }

        private fun briefingPendingIntent(context: Context): PendingIntent {
            val i = Intent(context, WeatherAlertReceiver::class.java).apply {
                action = ACTION_MORNING_BRIEFING
            }
            return PendingIntent.getBroadcast(
                context, REQ_BRIEFING, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun eveningPendingIntent(context: Context): PendingIntent {
            val i = Intent(context, WeatherAlertReceiver::class.java).apply {
                action = ACTION_EVENING_PREVIEW
            }
            return PendingIntent.getBroadcast(
                context, REQ_EVENING, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun alertCheckPendingIntent(context: Context): PendingIntent {
            val i = Intent(context, WeatherAlertReceiver::class.java).apply {
                action = ACTION_ALERT_CHECK
            }
            return PendingIntent.getBroadcast(
                context, REQ_ALERT_CHECK, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun testAlarmPendingIntent(context: Context): PendingIntent {
            val i = Intent(context, WeatherAlertReceiver::class.java).apply {
                action = ACTION_TEST_ALARM
            }
            return PendingIntent.getBroadcast(
                context, REQ_TEST_ALARM, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun refreshActionPendingIntent(context: Context, reqOffset: Int, kind: String): PendingIntent {
            val i = Intent(context, WeatherAlertReceiver::class.java).apply {
                action = ACTION_NOTIF_REFRESH
                putExtra(EXTRA_REFRESH_KIND, kind)
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_REFRESH_BASE + reqOffset,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun muteActionPendingIntent(context: Context, reqOffset: Int, type: String, notifId: Int): PendingIntent {
            val i = Intent(context, WeatherAlertReceiver::class.java).apply {
                action = ACTION_NOTIF_MUTE_12H
                putExtra(EXTRA_ALERT_TYPE, type)
                putExtra(EXTRA_NOTIF_ID, notifId)
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_MUTE_BASE + reqOffset,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        // ------------------------------------------------------------------ Notification Builders

        private fun buildHourlySlots(
            localized: Context,
            weather: CityWeather,
            unit: TempUnit,
            numerals: NumeralStyle,
        ): List<SahlNotif.HourlySlot> {
            return weather.hourly.take(4).mapIndexed { i, h ->
                val hCond = WeatherMath.mapWmoCode(h.weatherCode, weather.airQuality?.dust)
                val tLabel = if (i == 0) localized.getString(R.string.now)
                else WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(h.timeIso), numerals)
                SahlNotif.HourlySlot(
                    timeLabel = tLabel,
                    iconRes = SahlUi.weatherIconRes(hCond.iconKind, h.isDay),
                    tempLabel = WeatherMath.formatTempValue(h.tempC, unit, numerals),
                )
            }
        }

        private fun buildFooter(
            localized: Context,
            weather: CityWeather,
            unit: TempUnit,
            numerals: NumeralStyle,
        ): String {
            val cur = weather.current
            val hi = WeatherMath.formatTempValue(cur.todayHighC, unit, numerals)
            val lo = WeatherMath.formatTempValue(cur.todayLowC, unit, numerals)
            val hiShort = localized.getString(R.string.high_short)
            val loShort = localized.getString(R.string.low_short)
            val rainMax = maxOf(
                weather.daily.firstOrNull()?.precipProbPercent ?: 0,
                weather.hourly.take(6).maxOfOrNull { it.precipProbPercent } ?: 0,
            )
            val rainStr = WeatherMath.formatNumerals("$rainMax%", numerals)
            val parts = mutableListOf("$hiShort $hi · $loShort $lo", "${localized.getString(R.string.mode_rain)} $rainStr")
            weather.airQuality?.let { aq ->
                parts.add("${localized.getString(R.string.aqi_us_label)} ${SahlUi.aqiLabel(localized, WeatherMath.aqiTierKey(aq))}")
            }
            return parts.joinToString(" · ")
        }

        fun postMorningBriefing(
            context: Context,
            city: SavedCity,
            weather: CityWeather,
            fromCache: Boolean = false,
        ) {
            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val unit = SahlUi.tempUnit(context)
            val numerals = SahlUi.numeralStyle(context)
            val cur = weather.current
            val cond = WeatherMath.mapWmoCode(cur.weatherCode, weather.airQuality?.dust)
            val hi = WeatherMath.formatTempValue(cur.todayHighC, unit, numerals)
            val lo = WeatherMath.formatTempValue(cur.todayLowC, unit, numerals)
            val nowTemp = WeatherMath.formatTempValue(cur.tempC, unit, numerals)
            val feels = WeatherMath.formatTempValue(cur.feelsLikeC, unit, numerals)

            val title = localized.getString(R.string.notif_briefing_title, city.displayName(arabic))
            val body = localized.getString(
                R.string.notif_briefing_body,
                SahlUi.weatherLabel(localized, cond.labelKey),
                hi,
                lo,
            ) + if (fromCache) " (${localized.getString(R.string.notif_cached_tag)})" else ""
            val subtitle = "${SahlUi.weatherLabel(localized, cond.labelKey)} · ${localized.getString(R.string.feels_like, feels)}"

            val advisory = WeatherAstronomy.computeComfortAdvisory(
                feelsLikeC = cur.feelsLikeC,
                uvIndex = cur.uvIndex,
                humidityPercent = cur.humidityPercent,
                pm10 = weather.airQuality?.pm10,
                dust = weather.airQuality?.dust,
                precipProbPercent = weather.daily.firstOrNull()?.precipProbPercent ?: 0,
            )
            val insight = SahlUi.advisoryTitle(localized, advisory.titleKey)
            val footer = buildFooter(localized, weather, unit, numerals)
            val slots = buildHourlySlots(localized, weather, unit, numerals)

            val actions = listOf(
                SahlNotif.NotifAction(
                    label = localized.getString(R.string.refresh),
                    iconRes = R.drawable.ic_refresh,
                    pendingIntent = refreshActionPendingIntent(context, 1, "briefing"),
                ),
            )

            SahlNotif.notifyRich(
                ctx = context,
                id = SahlNotif.NOTIF_ID_BRIEFING,
                channelId = SahlNotif.CHANNEL_BRIEFING,
                title = title,
                body = body,
                subtitle = subtitle,
                pillText = nowTemp,
                amber = advisory.severity >= 2,
                iconRes = SahlUi.weatherIconRes(cond.iconKind, cur.isDay),
                insight = insight,
                footer = footer,
                hourlySlots = slots,
                actions = actions,
            )
        }

        fun postEveningPreview(context: Context, city: SavedCity, weather: CityWeather) {
            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val unit = SahlUi.tempUnit(context)
            val numerals = SahlUi.numeralStyle(context)
            val tomorrow = weather.daily.getOrNull(1) ?: weather.daily.firstOrNull() ?: return
            val cond = WeatherMath.mapWmoCode(tomorrow.weatherCode, weather.airQuality?.dust)
            val hi = WeatherMath.formatTempValue(tomorrow.highC, unit, numerals)
            val lo = WeatherMath.formatTempValue(tomorrow.lowC, unit, numerals)
            val deltaC = WeatherAstronomy.computeTomorrowDeltaC(weather.daily)

            val deltaText = when {
                deltaC == null -> null
                deltaC >= 1.5 -> localized.getString(
                    R.string.notif_evening_warmer,
                    WeatherMath.formatTempValue(deltaC, unit, numerals),
                )
                deltaC <= -1.5 -> localized.getString(
                    R.string.notif_evening_cooler,
                    WeatherMath.formatTempValue(-deltaC, unit, numerals),
                )
                else -> localized.getString(R.string.notif_evening_same)
            }

            val rainStr = WeatherMath.formatNumerals("${tomorrow.precipProbPercent}%", numerals)
            val title = localized.getString(R.string.notif_evening_title, city.displayName(arabic))
            val body = localized.getString(
                R.string.notif_evening_body,
                SahlUi.weatherLabel(localized, cond.labelKey),
                hi,
                lo,
            )
            val subtitle = listOfNotNull(
                SahlUi.weatherLabel(localized, cond.labelKey),
                "${localized.getString(R.string.mode_rain)} $rainStr",
            ).joinToString(" · ")

            val footer = localized.getString(R.string.hi_lo, hi, lo) +
                " · ${localized.getString(R.string.max_uv)} ${WeatherMath.formatNumerals(String.format(Locale.US, "%.0f", tomorrow.uvIndexMax), numerals)}"

            val actions = listOf(
                SahlNotif.NotifAction(
                    label = localized.getString(R.string.refresh),
                    iconRes = R.drawable.ic_refresh,
                    pendingIntent = refreshActionPendingIntent(context, 2, "evening"),
                ),
            )

            SahlNotif.notifyRich(
                ctx = context,
                id = SahlNotif.NOTIF_ID_EVENING,
                channelId = SahlNotif.CHANNEL_BRIEFING,
                title = title,
                body = body,
                subtitle = subtitle,
                pillText = hi,
                amber = false,
                iconRes = SahlUi.weatherIconRes(cond.iconKind, true),
                insight = deltaText,
                footer = footer,
                hourlySlots = emptyList(),
                actions = actions,
            )
        }

        fun updateOngoingLiveBar(context: Context, city: SavedCity, weather: CityWeather) {
            if (!SahlUi.ongoingWeatherNotifEnabled(context)) {
                SahlNotif.cancel(context, SahlNotif.NOTIF_ID_ONGOING)
                return
            }
            if (!SahlNotif.areNotificationsEnabled(context)) return

            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val unit = SahlUi.tempUnit(context)
            val numerals = SahlUi.numeralStyle(context)
            val cur = weather.current
            val cond = WeatherMath.mapWmoCode(cur.weatherCode, weather.airQuality?.dust)
            val nowTemp = WeatherMath.formatTempValue(cur.tempC, unit, numerals)
            val feels = WeatherMath.formatTempValue(cur.feelsLikeC, unit, numerals)
            val hi = WeatherMath.formatTempValue(cur.todayHighC, unit, numerals)
            val lo = WeatherMath.formatTempValue(cur.todayLowC, unit, numerals)

            val title = "${city.displayName(arabic)} · ${SahlUi.weatherLabel(localized, cond.labelKey)}"
            val body = "${localized.getString(R.string.feels_like, feels)} · ${localized.getString(R.string.high_short)} $hi / ${localized.getString(R.string.low_short)} $lo"
            val footer = buildFooter(localized, weather, unit, numerals)
            val slots = buildHourlySlots(localized, weather, unit, numerals)

            val actions = listOf(
                SahlNotif.NotifAction(
                    label = localized.getString(R.string.refresh),
                    iconRes = R.drawable.ic_refresh,
                    pendingIntent = refreshActionPendingIntent(context, 3, "ongoing"),
                ),
            )

            SahlNotif.notifyRich(
                ctx = context,
                id = SahlNotif.NOTIF_ID_ONGOING,
                channelId = SahlNotif.CHANNEL_ONGOING,
                title = title,
                body = body,
                subtitle = localized.getString(R.string.feels_like, feels),
                pillText = nowTemp,
                amber = false,
                iconRes = SahlUi.weatherIconRes(cond.iconKind, cur.isDay),
                insight = null,
                footer = footer,
                hourlySlots = slots,
                ongoing = true,
                actions = actions,
            )
        }

        fun checkAndNotifyAlerts(
            context: Context,
            city: SavedCity,
            weather: CityWeather,
            cityIndexOffset: Int = 0,
        ) {
            if (!SahlUi.weatherAlertsEnabled(context)) return
            val p = SahlUi.prefs(context)
            val now = System.currentTimeMillis()
            val suffix = if (cityIndexOffset > 0) "_${city.id}" else ""
            val hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val inQuiet = SahlUi.quietHoursEnabled(context) && WeatherAstronomy.isInQuietHours(hourOfDay)

            val trigger = WeatherAstronomy.evaluateAlertTriggers(
                weather = weather,
                nowMillis = now,
                lastDustAlertMillis = p.getLong(PREF_LAST_DUST_MS + suffix, 0L),
                lastRainAlertMillis = p.getLong(PREF_LAST_RAIN_MS + suffix, 0L),
                lastHeatAlertMillis = p.getLong(PREF_LAST_HEAT_MS + suffix, 0L),
                lastUvAlertMillis = p.getLong(PREF_LAST_UV_MS + suffix, 0L),
                lastWindAlertMillis = p.getLong(PREF_LAST_WIND_MS + suffix, 0L),
                inQuietHours = inQuiet,
            )

            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val numerals = SahlUi.numeralStyle(context)
            val unit = SahlUi.tempUnit(context)
            val windUnit = SahlUi.windUnit(context)
            val cityLabel = city.displayName(arabic)
            val idOffset = cityIndexOffset * 20
            val muteLabel = localized.getString(R.string.notif_action_mute_12h)

            if (trigger.shouldNotifyDust && now >= SahlUi.mutedAlertUntil(context, "dust")) {
                val notifId = SahlNotif.NOTIF_ID_DUST + idOffset
                val pm10Str = WeatherMath.formatNumerals(trigger.peakPm10.roundToInt().toString(), numerals)
                val titleRes = if (trigger.isSevereDust) R.string.notif_dust_severe_title else R.string.notif_dust_title
                val peakTime = trigger.dustPeakTimeIso?.let {
                    WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(it), numerals)
                }
                val insight = peakTime?.let { localized.getString(R.string.notif_peak_time, it) }
                SahlNotif.notifyRich(
                    ctx = context,
                    id = notifId,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = localized.getString(titleRes, cityLabel),
                    body = localized.getString(R.string.notif_dust_body, pm10Str),
                    subtitle = localized.getString(R.string.notif_dust_body, pm10Str),
                    pillText = "PM10 $pm10Str",
                    amber = true,
                    iconRes = R.drawable.ic_wx_dust,
                    insight = insight,
                    priorityHigh = true,
                    actions = listOf(
                        SahlNotif.NotifAction(
                            label = muteLabel,
                            iconRes = R.drawable.ic_close,
                            pendingIntent = muteActionPendingIntent(context, 1 + idOffset, "dust", notifId),
                        ),
                    ),
                )
                p.edit().putLong(PREF_LAST_DUST_MS + suffix, now).apply()
            }

            if (trigger.shouldNotifyRain && now >= SahlUi.mutedAlertUntil(context, "rain")) {
                val notifId = SahlNotif.NOTIF_ID_RAIN + idOffset
                val probStr = WeatherMath.formatNumerals("${trigger.peakRainProb}%", numerals)
                val title = if (trigger.isThunderstorm) {
                    localized.getString(R.string.notif_storm_title, cityLabel)
                } else {
                    localized.getString(R.string.notif_rain_title, cityLabel)
                }
                val body = if (trigger.isThunderstorm) {
                    localized.getString(R.string.notif_storm_body, probStr)
                } else {
                    localized.getString(R.string.notif_rain_body, probStr)
                }
                val peakTime = trigger.rainPeakTimeIso?.let {
                    WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(it), numerals)
                }
                SahlNotif.notifyRich(
                    ctx = context,
                    id = notifId,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = title,
                    body = body,
                    subtitle = body,
                    pillText = probStr,
                    amber = trigger.isThunderstorm,
                    iconRes = if (trigger.isThunderstorm) R.drawable.ic_wx_storm else R.drawable.ic_wx_rain,
                    insight = peakTime?.let { localized.getString(R.string.notif_peak_time, it) },
                    priorityHigh = true,
                    actions = listOf(
                        SahlNotif.NotifAction(
                            label = muteLabel,
                            iconRes = R.drawable.ic_close,
                            pendingIntent = muteActionPendingIntent(context, 2 + idOffset, "rain", notifId),
                        ),
                    ),
                )
                p.edit().putLong(PREF_LAST_RAIN_MS + suffix, now).apply()
            }

            if (trigger.shouldNotifyHeat && now >= SahlUi.mutedAlertUntil(context, "heat")) {
                val notifId = SahlNotif.NOTIF_ID_HEAT + idOffset
                val feelsStr = WeatherMath.formatTempValue(trigger.peakFeelsLikeC, unit, numerals)
                val peakTime = trigger.heatPeakTimeIso?.let {
                    WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(it), numerals)
                }
                SahlNotif.notifyRich(
                    ctx = context,
                    id = notifId,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = localized.getString(R.string.notif_heat_title, cityLabel),
                    body = localized.getString(R.string.notif_heat_body, feelsStr),
                    subtitle = localized.getString(R.string.notif_heat_body, feelsStr),
                    pillText = feelsStr,
                    amber = true,
                    iconRes = R.drawable.ic_temp,
                    insight = peakTime?.let { localized.getString(R.string.notif_peak_time, it) },
                    priorityHigh = true,
                    actions = listOf(
                        SahlNotif.NotifAction(
                            label = muteLabel,
                            iconRes = R.drawable.ic_close,
                            pendingIntent = muteActionPendingIntent(context, 3 + idOffset, "heat", notifId),
                        ),
                    ),
                )
                p.edit().putLong(PREF_LAST_HEAT_MS + suffix, now).apply()
            }

            if (trigger.shouldNotifyUv && now >= SahlUi.mutedAlertUntil(context, "uv")) {
                val notifId = SahlNotif.NOTIF_ID_UV + idOffset
                val uvStr = WeatherMath.formatNumerals(String.format(Locale.US, "%.1f", trigger.peakUv), numerals)
                val peakTime = trigger.uvPeakTimeIso?.let {
                    WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(it), numerals)
                }
                SahlNotif.notifyRich(
                    ctx = context,
                    id = notifId,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = localized.getString(R.string.notif_uv_title, cityLabel),
                    body = localized.getString(R.string.notif_uv_body, uvStr),
                    subtitle = localized.getString(R.string.notif_uv_body, uvStr),
                    pillText = "UV $uvStr",
                    amber = true,
                    iconRes = R.drawable.ic_uv,
                    insight = peakTime?.let { localized.getString(R.string.notif_peak_time, it) },
                    priorityHigh = true,
                    actions = listOf(
                        SahlNotif.NotifAction(
                            label = muteLabel,
                            iconRes = R.drawable.ic_close,
                            pendingIntent = muteActionPendingIntent(context, 4 + idOffset, "uv", notifId),
                        ),
                    ),
                )
                p.edit().putLong(PREF_LAST_UV_MS + suffix, now).apply()
            }

            if (trigger.shouldNotifyWind && now >= SahlUi.mutedAlertUntil(context, "wind")) {
                val notifId = SahlNotif.NOTIF_ID_WIND + idOffset
                val windUnitStr = when (windUnit) {
                    WindUnit.MS -> localized.getString(R.string.ms_unit)
                    WindUnit.MPH -> localized.getString(R.string.mph_unit)
                    WindUnit.KMH -> localized.getString(R.string.kmh_unit)
                }
                val gustStr = "${WeatherMath.formatWindValue(trigger.peakWindGustsKmh, windUnit, numerals)} $windUnitStr"
                val peakTime = trigger.windPeakTimeIso?.let {
                    WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(it), numerals)
                }
                SahlNotif.notifyRich(
                    ctx = context,
                    id = notifId,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = localized.getString(R.string.notif_wind_title, cityLabel),
                    body = localized.getString(R.string.notif_wind_body, gustStr),
                    subtitle = localized.getString(R.string.notif_wind_body, gustStr),
                    pillText = gustStr,
                    amber = true,
                    iconRes = R.drawable.ic_wx_wind,
                    insight = peakTime?.let { localized.getString(R.string.notif_peak_time, it) },
                    priorityHigh = true,
                    actions = listOf(
                        SahlNotif.NotifAction(
                            label = muteLabel,
                            iconRes = R.drawable.ic_close,
                            pendingIntent = muteActionPendingIntent(context, 5 + idOffset, "wind", notifId),
                        ),
                    ),
                )
                p.edit().putLong(PREF_LAST_WIND_MS + suffix, now).apply()
            }
        }
    }
}
