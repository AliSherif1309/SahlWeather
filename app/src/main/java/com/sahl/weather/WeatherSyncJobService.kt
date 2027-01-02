package com.sahl.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Persisted JobScheduler backup sync service guaranteeing periodic alert checks,
 * live weather bar updates, and offline catch-up retries when network returns.
 */
class WeatherSyncJobService : JobService() {
    @Volatile
    private var worker: ExecutorService? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val appCtx = applicationContext
        val exec = Executors.newSingleThreadExecutor()
        worker = exec
        exec.execute {
            try {
                WeatherAlertReceiver.performBackgroundSync(appCtx)
            } finally {
                exec.shutdown()
                if (worker === exec) worker = null
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.shutdownNow()
        worker = null
        return true
    }

    companion object {
        const val JOB_ID_PERIODIC_SYNC = 7301
        const val JOB_ID_RETRY_SYNC = 7302

        private const val HOUR_MS = 60L * 60L * 1000L

        fun syncPeriodicJob(context: Context) {
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val needed = SahlUi.morningBriefingEnabled(context) ||
                SahlUi.eveningPreviewEnabled(context) ||
                SahlUi.weatherAlertsEnabled(context) ||
                SahlUi.ongoingWeatherNotifEnabled(context)

            if (!needed) {
                js.cancel(JOB_ID_PERIODIC_SYNC)
                return
            }

            val intervalMs = (SahlUi.alertIntervalHours(context).coerceAtLeast(1)) * HOUR_MS
            val component = ComponentName(context, WeatherSyncJobService::class.java)
            val info = JobInfo.Builder(JOB_ID_PERIODIC_SYNC, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setPeriodic(intervalMs, 15L * 60L * 1000L)
                .build()
            runCatching { js.schedule(info) }
        }

        fun scheduleOneShotRetry(context: Context) {
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val component = ComponentName(context, WeatherSyncJobService::class.java)
            val info = JobInfo.Builder(JOB_ID_RETRY_SYNC, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(10_000L)
                .setOverrideDeadline(15L * 60L * 1000L)
                .setBackoffCriteria(5L * 60L * 1000L, JobInfo.BACKOFF_POLICY_LINEAR)
                .build()
            runCatching { js.schedule(info) }
        }
    }
}
