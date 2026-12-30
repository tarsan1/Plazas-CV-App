package com.example.monitor

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.example.data.notifications.NotificationHelper

/**
 * Mantenido únicamente para evitar errores si una versión anterior dejó un arranque pendiente.
 * Las comprobaciones periódicas se ejecutan ahora de forma silenciosa mediante WorkManager
 * (cada 30 min por defecto), sin mostrar ninguna notificación fija en cada búsqueda.
 */
class MonitoringForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.cancel(NotificationHelper.FOREGROUND_NOTIFICATION_ID)
        stopSelf()
        return START_NOT_STICKY
    }
}
