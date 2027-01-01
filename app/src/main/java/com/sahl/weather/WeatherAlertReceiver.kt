package com.sahl.weather

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Pure-platform AlarmManager scheduler & receiver for optional:
 * 1) Daily Morning Weather Briefing at user's chosen hour (OFF by default)
 * 2) High-Dust (PM10 > 150), Rain (> 60%), & Extreme Heat (>= 44°C feels-like) Alerts (OFF by default)
 */
class WeatherAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MORNING_BRIEFING) return
        if (!SahlUi.morningBriefingEnabled(context)) return

        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        Executors.newSingleThreadExecutor().execute {
            try {
                val cities = WeatherRepository.loadCities(appCtx)
                val activeId = WeatherRepository.activeCityId(appCtx)
                val city = cities.firstOrNull { it.id == activeId } ?: cities.first()
                val fresh = WeatherRepository.fetchWeatherQuick(appCtx, city).getOrNull()
                val wx = fresh ?: WeatherRepository.loadCachedWeather(appCtx, city.id)
                if (wx != null) {
                    postMorningBriefing(appCtx, city, wx)
                    if (fresh != null) {
                        checkAndNotifyAlerts(appCtx, city, fresh)
                    }
                }
                scheduleNextBriefing(appCtx)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MORNING_BRIEFING = "com.sahl.weather.action.MORNING_BRIEFING"
        private const val REQ_BRIEFING = 7201
        private const val PREF_LAST_DUST_MS = "last_dust_alert_ms"
        private const val PREF_LAST_RAIN_MS = "last_rain_alert_ms"
        private const val PREF_LAST_HEAT_MS = "last_heat_alert_ms"

        fun scheduleNextBriefing(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = briefingPendingIntent(context)
            am.cancel(pi)
            if (!SahlUi.morningBriefingEnabled(context)) return

            val hour = SahlUi.briefingHour(context).coerceIn(5, 11)
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis() + 60_000L) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        }

        fun cancelBriefing(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(briefingPendingIntent(context))
        }

        private fun briefingPendingIntent(context: Context): PendingIntent {
            val i = Intent(context, WeatherAlertReceiver::class.java).apply {
                action = ACTION_MORNING_BRIEFING
            }
            return PendingIntent.getBroadcast(
                context,
                REQ_BRIEFING,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun postMorningBriefing(context: Context, city: SavedCity, weather: CityWeather) {
            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val unit = SahlUi.tempUnit(context)
            val numerals = SahlUi.numeralStyle(context)
            val cur = weather.current
            val cond = WeatherMath.mapWmoCode(cur.weatherCode, weather.airQuality?.dust)
            val hi = WeatherMath.formatTempValue(cur.todayHighC, unit, numerals)
            val lo = WeatherMath.formatTempValue(cur.todayLowC, unit, numerals)
            val nowTemp = WeatherMath.formatTempValue(cur.tempC, unit, numerals)
            val title = localized.getString(R.string.notif_briefing_title, city.displayName(arabic))
            val body = localized.getString(
                R.string.notif_briefing_body,
                SahlUi.weatherLabel(localized, cond.labelKey),
                hi,
                lo,
            )
            SahlNotif.notifySafe(
                ctx = context,
                id = SahlNotif.NOTIF_ID_BRIEFING,
                channelId = SahlNotif.CHANNEL_BRIEFING,
                title = title,
                body = body,
                pillText = nowTemp,
                amber = false,
                iconRes = SahlUi.weatherIconRes(cond.iconKind, true),
            )
        }

        fun checkAndNotifyAlerts(context: Context, city: SavedCity, weather: CityWeather) {
            if (!SahlUi.weatherAlertsEnabled(context)) return
            val p = SahlUi.prefs(context)
            val now = System.currentTimeMillis()
            val trigger = WeatherAstronomy.evaluateAlertTriggers(
                weather = weather,
                nowMillis = now,
                lastDustAlertMillis = p.getLong(PREF_LAST_DUST_MS, 0L),
                lastRainAlertMillis = p.getLong(PREF_LAST_RAIN_MS, 0L),
                lastHeatAlertMillis = p.getLong(PREF_LAST_HEAT_MS, 0L),
            )
            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val numerals = SahlUi.numeralStyle(context)
            val unit = SahlUi.tempUnit(context)

            if (trigger.shouldNotifyDust) {
                val pm10Str = WeatherMath.formatNumerals(trigger.peakPm10.roundToInt().toString(), numerals)
                SahlNotif.notifySafe(
                    ctx = context,
                    id = SahlNotif.NOTIF_ID_DUST,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = localized.getString(R.string.notif_dust_title, city.displayName(arabic)),
                    body = localized.getString(R.string.notif_dust_body, pm10Str),
                    pillText = "PM10 $pm10Str",
                    amber = true,
                    iconRes = R.drawable.ic_wx_dust,
                )
                p.edit().putLong(PREF_LAST_DUST_MS, now).apply()
            }

            if (trigger.shouldNotifyRain) {
                val probStr = WeatherMath.formatNumerals("${trigger.peakRainProb}%", numerals)
                SahlNotif.notifySafe(
                    ctx = context,
                    id = SahlNotif.NOTIF_ID_RAIN,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = localized.getString(R.string.notif_rain_title, city.displayName(arabic)),
                    body = localized.getString(R.string.notif_rain_body, probStr),
                    pillText = probStr,
                    amber = false,
                    iconRes = R.drawable.ic_wx_rain,
                )
                p.edit().putLong(PREF_LAST_RAIN_MS, now).apply()
            }

            if (trigger.shouldNotifyHeat) {
                val feelsStr = WeatherMath.formatTempValue(trigger.peakFeelsLikeC, unit, numerals)
                SahlNotif.notifySafe(
                    ctx = context,
                    id = SahlNotif.NOTIF_ID_HEAT,
                    channelId = SahlNotif.CHANNEL_ALERTS,
                    title = localized.getString(R.string.notif_heat_title, city.displayName(arabic)),
                    body = localized.getString(R.string.notif_heat_body, feelsStr),
                    pillText = feelsStr,
                    amber = true,
                    iconRes = R.drawable.ic_temp,
                )
                p.edit().putLong(PREF_LAST_HEAT_MS, now).apply()
            }
        }
    }
}
