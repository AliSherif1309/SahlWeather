package com.sahl.weather

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager

/**
 * Restores exact alarms, notification channels, and persisted JobScheduler sync
 * after device reboot, package upgrade, time/timezone change, or exact-alarm permission grant.
 */
class WeatherBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) return

        val appCtx = context.applicationContext
        val um = appCtx.getSystemService(Context.USER_SERVICE) as? UserManager
        if (um != null && !um.isUserUnlocked) return

        SahlNotif.ensureChannels(appCtx)
        WeatherAlertReceiver.syncSchedules(appCtx)

        val anyEnabled = SahlUi.morningBriefingEnabled(appCtx) ||
            SahlUi.eveningPreviewEnabled(appCtx) ||
            SahlUi.weatherAlertsEnabled(appCtx) ||
            SahlUi.ongoingWeatherNotifEnabled(appCtx)
        if (anyEnabled) {
            WeatherSyncJobService.scheduleOneShotRetry(appCtx)
        }
    }

    companion object {
        private val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
