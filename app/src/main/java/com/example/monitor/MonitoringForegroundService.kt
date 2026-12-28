package com.example.monitor

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.example.PlazasApp
import com.example.data.holidays.MadridTime
import com.example.data.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitoringForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? PlazasApp ?: return START_NOT_STICKY
        val notif = app.container.notificationHelper.buildMonitoringNotification(
            "Comprobando la web oficial de la GVA cada pocos minutos…"
        )
        startForeground(NotificationHelper.FOREGROUND_NOTIFICATION_ID, notif)

        if (loopJob?.isActive != true) {
            loopJob = serviceScope.launch {
                runLoop(app)
            }
        }
        return START_STICKY
    }

    private suspend fun runLoop(app: PlazasApp) {
        while (currentCoroutineContext().isActive) {
            val prefs = app.container.prefs.getCurrent()
            if (!prefs.monitoringEnabled) {
                stopSelf()
                return
            }
            val window = app.container.holidayManager.evaluateWindow(
                startHour = prefs.activeStartHour,
                startMinute = prefs.activeStartMinute,
                endHour = prefs.activeEndHour,
                endMinute = prefs.activeEndMinute,
                activeDays = prefs.activeDays
            )
            if (!window.inWindow) {
                MonitoringScheduler.syncSchedule(applicationContext)
                stopSelf()
                return
            }

            app.container.repository.checkOfficialWebsite(trigger = "FGS", bypassSchedule = false)

            val nextLabel = MadridTime.formatTime(
                System.currentTimeMillis() + prefs.checkIntervalMinutes * 60_000L
            )
            val updatedNotif = app.container.notificationHelper.buildMonitoringNotification(
                "Última revisión ${MadridTime.formatTime(System.currentTimeMillis())} · Próxima ~${nextLabel}"
            )
            val nm = getSystemService(android.app.NotificationManager::class.java)
            nm?.notify(NotificationHelper.FOREGROUND_NOTIFICATION_ID, updatedNotif)

            delay(prefs.checkIntervalMinutes.coerceIn(5, 60) * 60_000L)
        }
    }

    override fun onDestroy() {
        loopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}
