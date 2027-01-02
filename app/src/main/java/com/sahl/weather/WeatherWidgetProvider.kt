package com.sahl.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.util.concurrent.Executors

/**
 * Rich 4x2 SahlOS Home Screen Widget (#0F1715 / #18221F + #E2C25B micro-accents).
 * Immediately renders cache, then silently refreshes in the background if stale (> 25 min).
 */
class WeatherWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        for (id in widgetIds) {
            updateOne(context, manager, id)
        }
        val appCtx = context.applicationContext
        val cities = WeatherRepository.loadCities(appCtx)
        val activeId = WeatherRepository.activeCityId(appCtx)
        val city = cities.firstOrNull { it.id == activeId } ?: cities.first()
        val cached = WeatherRepository.loadCachedWeather(appCtx, city.id)
        if (cached == null || System.currentTimeMillis() - cached.fetchedAtMillis > 25L * 60L * 1000L) {
            val pendingResult = goAsync()
            Executors.newSingleThreadExecutor().execute {
                try {
                    val fresh = WeatherRepository.fetchWeatherQuick(appCtx, city).getOrNull()
                    if (fresh != null) {
                        updateAll(appCtx)
                        WeatherAlertReceiver.onFreshWeatherFetched(appCtx, city, fresh)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        private val TIME_IDS = intArrayOf(R.id.wh_time_0, R.id.wh_time_1, R.id.wh_time_2, R.id.wh_time_3)
        private val ICON_IDS = intArrayOf(R.id.wh_icon_0, R.id.wh_icon_1, R.id.wh_icon_2, R.id.wh_icon_3)
        private val TEMP_IDS = intArrayOf(R.id.wh_temp_0, R.id.wh_temp_1, R.id.wh_temp_2, R.id.wh_temp_3)

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java))
            for (id in ids) {
                updateOne(context, manager, id)
            }
            WeatherCompactWidgetProvider.updateAll(context)
        }

        internal fun widgetAqiPillText(localized: Context, weather: CityWeather, numerals: NumeralStyle): String? {
            val aqi = weather.airQuality ?: return null
            val dustRisk = WeatherMath.dustRiskLevel(aqi.dust, aqi.pm10)
            if (dustRisk >= 2) {
                return localized.getString(R.string.widget_dust_high)
            }
            val tier = WeatherMath.aqiTierKey(aqi)
            val label = SahlUi.aqiLabel(localized, tier)
            val score = aqi.usAqi ?: aqi.europeanAqi
            return if (score != null) {
                "$label · ${WeatherMath.formatNumerals(score.toString(), numerals)}"
            } else {
                label
            }
        }

        internal fun launchPendingIntent(context: Context): PendingIntent {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val localized = SahlUi.localize(context)
            val arabic = SahlUi.isArabic(localized)
            val tempUnit = SahlUi.tempUnit(context)
            val numerals = SahlUi.numeralStyle(context)

            val cities = WeatherRepository.loadCities(context)
            val activeId = WeatherRepository.activeCityId(context)
            val city = cities.firstOrNull { it.id == activeId } ?: cities.first()
            val weather = WeatherRepository.loadCachedWeather(context, city.id)

            val views = RemoteViews(context.packageName, R.layout.widget_weather)
            views.setTextViewText(R.id.widget_city, city.displayName(arabic))

            if (weather != null) {
                val cur = weather.current
                val cond = WeatherMath.mapWmoCode(cur.weatherCode, weather.airQuality?.dust)
                views.setTextViewText(R.id.widget_temp, WeatherMath.formatTempValue(cur.tempC, tempUnit, numerals))
                views.setTextViewText(R.id.widget_condition, SahlUi.weatherLabel(localized, cond.labelKey))
                views.setImageViewResource(R.id.widget_icon, SahlUi.weatherIconRes(cond.iconKind, cur.isDay))

                val feels = WeatherMath.formatTempValue(cur.feelsLikeC, tempUnit, numerals)
                views.setTextViewText(R.id.widget_details, localized.getString(R.string.feels_like, feels))

                val hi = WeatherMath.formatTempValue(cur.todayHighC, tempUnit, numerals)
                val lo = WeatherMath.formatTempValue(cur.todayLowC, tempUnit, numerals)
                val hiShort = localized.getString(R.string.high_short)
                val loShort = localized.getString(R.string.low_short)
                views.setTextViewText(R.id.widget_hi_lo, "$hiShort $hi  $loShort $lo")

                val pill = widgetAqiPillText(localized, weather, numerals)
                if (pill != null) {
                    views.setTextViewText(R.id.widget_aqi_pill, pill)
                    views.setViewVisibility(R.id.widget_aqi_pill, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.widget_aqi_pill, View.GONE)
                }

                val next4 = weather.hourly.take(4)
                if (next4.isNotEmpty()) {
                    views.setViewVisibility(R.id.widget_hourly_strip, View.VISIBLE)
                    for (i in 0 until 4) {
                        val h = next4.getOrNull(i)
                        if (h != null) {
                            val hCond = WeatherMath.mapWmoCode(h.weatherCode, weather.airQuality?.dust)
                            val tLabel = if (i == 0) localized.getString(R.string.now)
                            else WeatherMath.formatNumerals(WeatherMath.extractTimeHhMm(h.timeIso), numerals)
                            views.setTextViewText(TIME_IDS[i], tLabel)
                            views.setImageViewResource(ICON_IDS[i], SahlUi.weatherIconRes(hCond.iconKind, h.isDay))
                            views.setTextViewText(TEMP_IDS[i], WeatherMath.formatTempValue(h.tempC, tempUnit, numerals))
                        } else {
                            views.setTextViewText(TIME_IDS[i], "")
                            views.setTextViewText(TEMP_IDS[i], "")
                        }
                    }
                } else {
                    views.setViewVisibility(R.id.widget_hourly_strip, View.GONE)
                }
            } else {
                views.setTextViewText(R.id.widget_temp, "--°")
                views.setTextViewText(R.id.widget_condition, localized.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_details, localized.getString(R.string.no_data))
                views.setTextViewText(R.id.widget_hi_lo, "")
                views.setViewVisibility(R.id.widget_aqi_pill, View.GONE)
                views.setViewVisibility(R.id.widget_hourly_strip, View.GONE)
                views.setImageViewResource(R.id.widget_icon, R.drawable.ic_wx_partly_cloudy_day)
            }

            views.setOnClickPendingIntent(R.id.widget_root, launchPendingIntent(context))
            manager.updateAppWidget(widgetId, views)
        }
    }
}
