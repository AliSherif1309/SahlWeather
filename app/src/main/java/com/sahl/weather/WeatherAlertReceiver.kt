package com.sahl.weather

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Pure-platform AlarmManager scheduler & receiver for optional:
 * 1) Daily 07:00 Morning Weather Briefing (OFF by default)
 * 2) High-Dust (PM10 > 150) & Rain (> 60%) Alerts (OFF by default)
 */
class WeatherAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MORNING_BRIEFING) return
        if (!SahlUi.morningBriefingEnabled(context)) return

        val cities = WeatherRepository.loadCities(context)
        val activeId = WeatherRepository.activeCityId(context)
        val city = cities.firstOrNull { it.id == activeId } ?: cities.first()
        val cached = WeatherRepository.loadCachedWeather(context, city.id)
        if (cached != null) {
            postMorningBriefing(context, city, cached)
        }
        scheduleNextBriefing(context)
    }

    companion object {
        const val ACTION_MORNING_BRIEFING = "com.sahl.weather.action.MORNING_BRIEFING"
        private const val REQ_BRIEFING = 7201
        private const val PREF_LAST_DUST_MS = "last_dust_alert_ms"
        private const val PREF_LAST_RAIN_MS = "last_rain_alert_ms"

        fun scheduleNextBriefing(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = briefingPendingIntent(context)
            am.cancel(pi)
            if (!SahlUi.morningBriefingEnabled(context)) return

            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, WeatherAstronomy.BRIEFING_HOUR)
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
            )
            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val numerals = SahlUi.numeralStyle(context)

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
        }
    }
}
