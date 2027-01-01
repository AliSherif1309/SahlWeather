package com.sahl.weather

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.RemoteViews

/**
 * SahlNotif helper matching SahlOS emerald/amber card notification standard.
 * Includes safe fallback if RemoteViews inflation fails on any OEM skin.
 */
object SahlNotif {
    const val CHANNEL_BRIEFING = "sahl_weather_briefing"
    const val CHANNEL_ALERTS = "sahl_weather_alerts"

    const val EMERALD = 0xFF0B5D4B.toInt()
    const val AMBER = 0xFFF5C84C.toInt()

    const val NOTIF_ID_BRIEFING = 7101
    const val NOTIF_ID_DUST = 7102
    const val NOTIF_ID_RAIN = 7103
    const val NOTIF_ID_HEAT = 7104

    fun hasPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val localized = SahlUi.localize(ctx)

        val briefing = NotificationChannel(
            CHANNEL_BRIEFING,
            localized.getString(R.string.notif_channel_briefing),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = localized.getString(R.string.notif_channel_briefing_desc)
            setShowBadge(false)
        }
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            localized.getString(R.string.notif_channel_alerts),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = localized.getString(R.string.notif_channel_alerts_desc)
        }
        nm.createNotificationChannel(briefing)
        nm.createNotificationChannel(alerts)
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
        if (!hasPermission(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val launch = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            ctx, id, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = try {
            val rv = RemoteViews(ctx.packageName, R.layout.notif_sahl_weather).apply {
                setInt(
                    R.id.notif_root,
                    "setBackgroundResource",
                    if (amber) R.drawable.bg_sahl_notif_amber else R.drawable.bg_sahl_notif_card,
                )
                setTextViewText(R.id.notif_title, title)
                setTextViewText(R.id.notif_body, body)
                setTextViewText(R.id.notif_pill, pillText)
                setImageViewResource(R.id.notif_icon, iconRes)
            }
            Notification.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_sahl_notif)
                .setColor(if (amber) AMBER else EMERALD)
                .setContentTitle(title)
                .setContentText(body)
                .setCustomContentView(rv)
                .setCustomBigContentView(rv)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        } catch (_: Throwable) {
            Notification.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_sahl_notif)
                .setColor(if (amber) AMBER else EMERALD)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        }
        runCatching { nm.notify(id, notif) }
    }
}
