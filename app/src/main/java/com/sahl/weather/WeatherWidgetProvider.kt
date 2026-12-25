package com.sahl.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Canonical classic SahlOS (#0F1715 / #18221F) + Sahl Gold (#E2C25B micro-accents) Home Screen Widget.
 * Shows current temp, custom vector condition icon, city name, high/low, and feels-like.
 */
class WeatherWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
        for (id in widgetIds) {
            updateOne(context, manager, id)
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java))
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
            } else {
                views.setTextViewText(R.id.widget_temp, "--°")
                views.setTextViewText(R.id.widget_condition, localized.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_details, localized.getString(R.string.no_data))
                views.setTextViewText(R.id.widget_hi_lo, "")
                views.setImageViewResource(R.id.widget_icon, R.drawable.ic_wx_partly_cloudy_day)
            }

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pending)
            manager.updateAppWidget(widgetId, views)
        }
    }
}
