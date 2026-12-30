package com.example.monitor

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.PlazasApp
import com.example.data.holidays.MadridTime
import com.example.data.notifications.NotificationHelper
import java.util.concurrent.TimeUnit

object MonitoringScheduler {
    private const val SAFETY_WORK_NAME = "gva_safety_net_worker"
    private const val ALARM_ONCE_WORK_NAME = "gva_window_start_check"
    private const val ALARM_REQUEST_CODE = 7701

    /**
     * La comprobación automática cada 30 minutos se ejecuta SIEMPRE fuera del móvil
     * (en los servidores gratuitos de GitHub Actions: `.github/workflows/check-gva.yml`),
     * nunca usando datos móviles ni Wi-Fi del usuario.
     * En el teléfono se cancela cualquier trabajo periódico heredado.
     */
    suspend fun syncSchedule(context: Context) {
        cancelAll(context)
    }

    fun enqueueSilentOneShotCheck(context: Context) {
        // Sin sondeo automático desde el móvil: solo se consulta al pulsar "Comprobar ahora".
        clearLegacyMonitoringNotification(context)
    }

    fun stopForegroundService(context: Context) {
        try {
            context.stopService(Intent(context, MonitoringForegroundService::class.java))
        } catch (_: Exception) {
            // Ignored
        }
    }

    fun clearLegacyMonitoringNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(NotificationHelper.FOREGROUND_NOTIFICATION_ID)
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(SAFETY_WORK_NAME)
        WorkManager.getInstance(context).cancelUniqueWork(ALARM_ONCE_WORK_NAME)
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, WindowAlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am?.cancel(pi)
        stopForegroundService(context)
        clearLegacyMonitoringNotification(context)
    }
}

class SafetyNetWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        // Seguro ante trabajos antiguos en cola tras actualizar la app: cero consumo de red.
        MonitoringScheduler.cancelAll(applicationContext)
        return Result.success()
    }
}
