package com.sahl.weather

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.widget.RemoteViews

/**
 * Rich SahlNotif helper matching SahlOS emerald/amber card notification standard.
 * Supports collapsed + expandable RemoteViews with optional 4-slot hourly strip,
 * smart insight line, footer metrics, action buttons, and safe BigTextStyle fallback.
 */
object SahlNotif {
    const val CHANNEL_BRIEFING = "sahl_weather_briefing_v2"
    const val CHANNEL_ALERTS = "sahl_weather_alerts_v2"
    const val CHANNEL_ONGOING = "sahl_weather_live_v1"

    private const val LEGACY_CHANNEL_BRIEFING = "sahl_weather_briefing"
    private const val LEGACY_CHANNEL_ALERTS = "sahl_weather_alerts"

    const val EMERALD = 0xFF0B5D4B.toInt()
    const val AMBER = 0xFFF5C84C.toInt()

    const val NOTIF_ID_BRIEFING = 7101
    const val NOTIF_ID_DUST = 7102
    const val NOTIF_ID_RAIN = 7103
    const val NOTIF_ID_HEAT = 7104
    const val NOTIF_ID_UV = 7105
    const val NOTIF_ID_WIND = 7106
    const val NOTIF_ID_TEST_ALARM = 7107
    const val NOTIF_ID_EVENING = 7108
    const val NOTIF_ID_ONGOING = 7109

    private val NB_TIME_IDS = intArrayOf(R.id.nb_time_0, R.id.nb_time_1, R.id.nb_time_2, R.id.nb_time_3)
    private val NB_ICON_IDS = intArrayOf(R.id.nb_icon_0, R.id.nb_icon_1, R.id.nb_icon_2, R.id.nb_icon_3)
    private val NB_TEMP_IDS = intArrayOf(R.id.nb_temp_0, R.id.nb_temp_1, R.id.nb_temp_2, R.id.nb_temp_3)

    data class HourlySlot(
        val timeLabel: String,
        val iconRes: Int,
        val tempLabel: String,
    )

    data class NotifAction(
        val label: String,
        val iconRes: Int,
        val pendingIntent: PendingIntent,
    )

    fun hasPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun areNotificationsEnabled(ctx: Context): Boolean {
        if (!hasPermission(ctx)) return false
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return nm.areNotificationsEnabled()
    }

    fun canScheduleExactAlarms(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    fun isIgnoringBatteryOptimizations(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val localized = SahlUi.localize(ctx)

        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_BRIEFING) }
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ALERTS) }

        val briefing = NotificationChannel(
            CHANNEL_BRIEFING,
            localized.getString(R.string.notif_channel_briefing),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = localized.getString(R.string.notif_channel_briefing_desc)
            setShowBadge(false)
        }
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            localized.getString(R.string.notif_channel_alerts),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = localized.getString(R.string.notif_channel_alerts_desc)
            enableVibration(true)
        }
        val ongoing = NotificationChannel(
            CHANNEL_ONGOING,
            localized.getString(R.string.notif_channel_live),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = localized.getString(R.string.notif_channel_live_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(briefing)
        nm.createNotificationChannel(alerts)
        nm.createNotificationChannel(ongoing)
    }

    fun cancel(ctx: Context, id: Int) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.cancel(id) }
    }

    fun notifySafe(
        ctx: Context,
        id: Int,
        channelId: String,
        title: String,
        body: String,
        pillText: String,
        amber: Boolean,
        iconRes: Int,
    ) {
        notifyRich(
            ctx = ctx,
            id = id,
            channelId = channelId,
            title = title,
            body = body,
            subtitle = body,
            pillText = pillText,
            amber = amber,
            iconRes = iconRes,
        )
    }

    fun notifyRich(
        ctx: Context,
        id: Int,
        channelId: String,
        title: String,
        body: String,
        subtitle: String = body,
        pillText: String,
        amber: Boolean,
        iconRes: Int,
        insight: String? = null,
        footer: String? = null,
        hourlySlots: List<HourlySlot> = emptyList(),
        ongoing: Boolean = false,
        actions: List<NotifAction> = emptyList(),
        priorityHigh: Boolean = false,
    ) {
        if (!areNotificationsEnabled(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val launch = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            ctx,
            id,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val fallbackText = buildString {
            append(body)
            if (!insight.isNullOrBlank()) {
                append('\n')
                append(insight)
            }
            if (!footer.isNullOrBlank()) {
                append('\n')
                append(footer)
            }
        }

        val notif = try {
            val bgRes = if (amber) R.drawable.bg_sahl_notif_amber else R.drawable.bg_sahl_notif_card
            val collapsed = RemoteViews(ctx.packageName, R.layout.notif_sahl_weather).apply {
                setInt(R.id.notif_root, "setBackgroundResource", bgRes)
                setTextViewText(R.id.notif_title, title)
                setTextViewText(R.id.notif_body, body)
                setTextViewText(R.id.notif_pill, pillText)
                setImageViewResource(R.id.notif_icon, iconRes)
            }
            val expanded = RemoteViews(ctx.packageName, R.layout.notif_sahl_weather_big).apply {
                setInt(R.id.notif_big_root, "setBackgroundResource", bgRes)
                setImageViewResource(R.id.notif_big_icon, iconRes)
                setTextViewText(R.id.notif_big_title, title)
                setTextViewText(R.id.notif_big_subtitle, subtitle)
                setTextViewText(R.id.notif_big_pill, pillText)

                if (!insight.isNullOrBlank()) {
                    setTextViewText(R.id.notif_big_insight, insight)
                    setViewVisibility(R.id.notif_big_insight, View.VISIBLE)
                } else {
                    setViewVisibility(R.id.notif_big_insight, View.GONE)
                }

                if (hourlySlots.isNotEmpty()) {
                    setViewVisibility(R.id.notif_big_hourly_strip, View.VISIBLE)
                    for (i in 0 until 4) {
                        val slot = hourlySlots.getOrNull(i)
                        if (slot != null) {
                            setTextViewText(NB_TIME_IDS[i], slot.timeLabel)
                            setImageViewResource(NB_ICON_IDS[i], slot.iconRes)
                            setTextViewText(NB_TEMP_IDS[i], slot.tempLabel)
                        } else {
                            setTextViewText(NB_TIME_IDS[i], "")
                            setTextViewText(NB_TEMP_IDS[i], "")
                        }
                    }
                } else {
                    setViewVisibility(R.id.notif_big_hourly_strip, View.GONE)
                }

                if (!footer.isNullOrBlank()) {
                    setTextViewText(R.id.notif_big_footer, footer)
                    setViewVisibility(R.id.notif_big_footer, View.VISIBLE)
                } else {
                    setViewVisibility(R.id.notif_big_footer, View.GONE)
                }
            }

            val builder = Notification.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_sahl_notif)
                .setColor(if (amber) AMBER else EMERALD)
                .setContentTitle(title)
                .setContentText(body)
                .setCustomContentView(collapsed)
                .setCustomBigContentView(expanded)
                .setStyle(Notification.DecoratedCustomViewStyle())
                .setContentIntent(pending)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(ongoing)
                .setAutoCancel(!ongoing)
                .setCategory(if (priorityHigh) Notification.CATEGORY_ALARM else Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)

            for (act in actions) {
                val nAct = Notification.Action.Builder(
                    Icon.createWithResource(ctx, act.iconRes),
                    act.label,
                    act.pendingIntent,
                ).build()
                builder.addAction(nAct)
            }
            builder.build()
        } catch (_: Throwable) {
            val builder = Notification.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_sahl_notif)
                .setColor(if (amber) AMBER else EMERALD)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(fallbackText))
                .setContentIntent(pending)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(ongoing)
                .setAutoCancel(!ongoing)
            for (act in actions) {
                val nAct = Notification.Action.Builder(
                    Icon.createWithResource(ctx, act.iconRes),
                    act.label,
                    act.pendingIntent,
                ).build()
                builder.addAction(nAct)
            }
            builder.build()
        }
        runCatching { nm.notify(id, notif) }
    }
}
