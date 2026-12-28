package com.example.monitor

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.PlazasApp
import java.util.concurrent.TimeUnit

object MonitoringScheduler {
    private const val SAFETY_WORK_NAME = "gva_safety_net_worker"
    private const val ALARM_REQUEST_CODE = 7701

    suspend fun syncSchedule(context: Context) {
        val app = context.applicationContext as? PlazasApp ?: return
        val prefs = app.container.prefs.getCurrent()

        if (!prefs.monitoringEnabled) {
            cancelAll(context)
            return
        }

        // WorkManager safety net (15-min Android minimum floor)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<SafetyNetWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SAFETY_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            req
        )

        val window = app.container.holidayManager.evaluateWindow(
            startHour = prefs.activeStartHour,
            startMinute = prefs.activeStartMinute,
            endHour = prefs.activeEndHour,
            endMinute = prefs.activeEndMinute,
            activeDays = prefs.activeDays
        )

        if (window.inWindow) {
            startForegroundServiceIfAllowed(context)
        }

        val nextStart = app.container.holidayManager.nextWindowStartMillis(
            startHour = prefs.activeStartHour,
            startMinute = prefs.activeStartMinute,
            activeDays = prefs.activeDays
        )
        if (nextStart != null) {
            scheduleNextWindowAlarm(context, nextStart)
        }
    }

    private fun scheduleNextWindowAlarm(context: Context, triggerAtMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, WindowAlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
    }

    fun startForegroundServiceIfAllowed(context: Context) {
        val intent = Intent(context, MonitoringForegroundService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        } catch (_: Exception) {
            // Android 12+ background start restrictions: WorkManager safety net stays armed
        }
    }

    fun stopForegroundService(context: Context) {
        context.stopService(Intent(context, MonitoringForegroundService::class.java))
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(SAFETY_WORK_NAME)
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, WindowAlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am?.cancel(pi)
        stopForegroundService(context)
    }
}

class SafetyNetWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? PlazasApp ?: return Result.success()
        app.container.repository.checkOfficialWebsite(trigger = "WORKMANAGER", bypassSchedule = false)
        return Result.success()
    }
}
