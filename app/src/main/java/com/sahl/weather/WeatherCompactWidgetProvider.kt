package com.sahl.weather

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import java.util.concurrent.Executors

/**
 * Slim 4x1 SahlOS Home Screen Bar Widget.
 * Immediately renders cache, then silently refreshes in the background if stale (> 25 min).
 */
class WeatherCompactWidgetProvider : AppWidgetProvider() {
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
                        WeatherWidgetProvider.updateAll(appCtx)
                        WeatherAlertReceiver.onFreshWeatherFetched(appCtx, city, fresh)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WeatherCompactWidgetProvider::class.java))
            for (id in ids) {
                updateOne(context, manager, id)
            }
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

            val views = RemoteViews(context.packageName, R.layout.widget_weather_compact)
            views.setTextViewText(R.id.widget_compact_city, city.displayName(arabic))

            if (weather != null) {
                val cur = weather.current
                val cond = WeatherMath.mapWmoCode(cur.weatherCode, weather.airQuality?.dust)
                val feels = WeatherMath.formatTempValue(cur.feelsLikeC, tempUnit, numerals)
                val hi = WeatherMath.formatTempValue(cur.todayHighC, tempUnit, numerals)
                val lo = WeatherMath.formatTempValue(cur.todayLowC, tempUnit, numerals)

                views.setImageViewResource(R.id.widget_compact_icon, SahlUi.weatherIconRes(cond.iconKind, cur.isDay))
                views.setTextViewText(R.id.widget_compact_temp, WeatherMath.formatTempValue(cur.tempC, tempUnit, numerals))
                views.setTextViewText(
                    R.id.widget_compact_sub,
                    "${SahlUi.weatherLabel(localized, cond.labelKey)} · ${localized.getString(R.string.feels_like, feels)}",
                )
                views.setTextViewText(
                    R.id.widget_compact_hi_lo,
                    "${localized.getString(R.string.high_short)} $hi  ${localized.getString(R.string.low_short)} $lo",
                )

                val pill = WeatherWidgetProvider.widgetAqiPillText(localized, weather, numerals)
                if (pill != null) {
                    views.setTextViewText(R.id.widget_compact_aqi, pill)
                    views.setViewVisibility(R.id.widget_compact_aqi, View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.widget_compact_aqi, View.GONE)
                }
            } else {
                views.setImageViewResource(R.id.widget_compact_icon, R.drawable.ic_wx_partly_cloudy_day)
                views.setTextViewText(R.id.widget_compact_temp, "--°")
                views.setTextViewText(R.id.widget_compact_sub, localized.getString(R.string.no_data))
                views.setTextViewText(R.id.widget_compact_hi_lo, "")
                views.setViewVisibility(R.id.widget_compact_aqi, View.GONE)
            }

            views.setOnClickPendingIntent(R.id.widget_compact_root, WeatherWidgetProvider.launchPendingIntent(context))
            manager.updateAppWidget(widgetId, views)
        }
    }
}
