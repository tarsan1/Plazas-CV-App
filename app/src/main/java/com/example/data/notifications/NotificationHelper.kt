package com.example.data.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.db.NotificationLogDao
import com.example.data.db.NotificationLogEntity
import com.example.data.holidays.MadridTime
import com.example.data.model.SpecialtyGroup

class NotificationHelper(
    private val context: Context,
    private val notificationLogDao: NotificationLogDao
) {
    init {
        ensureChannels()
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val plazasChannel = NotificationChannel(
            CHANNEL_PLAZAS,
            context.getString(R.string.notification_channel_plazas),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_plazas_desc)
            enableVibration(true)
        }

        val monitorChannel = NotificationChannel(
            CHANNEL_MONITOR,
            context.getString(R.string.notification_channel_monitor),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_monitor_desc)
            setShowBadge(false)
        }

        val errorChannel = NotificationChannel(
            CHANNEL_ERROR,
            context.getString(R.string.notification_channel_error),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_error_desc)
        }

        nm.createNotificationChannel(plazasChannel)
        nm.createNotificationChannel(monitorChannel)
        nm.createNotificationChannel(errorChannel)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    fun buildMonitoringNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("Plazas Docentes CV · Vigilancia activa")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
    }

    suspend fun notifyNewPlazasIfNotSent(
        convocatoriaId: Long,
        pdfSha256: String,
        fechaAdjudicacion: String,
        specialtyCounts: Map<String, Int>,
        notifiedSpecialties: Set<String>,
        isUpdateVersion: Boolean = false,
        silent: Boolean = false
    ): Boolean {
        val filteredCounts = specialtyCounts.filter { (group, count) ->
            count > 0 && (notifiedSpecialties.isEmpty() || group in notifiedSpecialties)
        }
        val total = filteredCounts.values.sum()
        if (total <= 0) return false

        val dedupKey = "${pdfSha256}_${if (isUpdateVersion) "UPD" else "NEW"}_${notifiedSpecialties.sorted().joinToString(",")}"
        if (notificationLogDao.getByDedupKey(dedupKey) != null) {
            return false
        }

        val breakdown = filteredCounts.entries
            .sortedByDescending { it.value }
            .joinToString(", ") { (g, c) -> "${SpecialtyGroup.fromNameOrDefault(g).shortLabel}: $c" }

        val displayDate = MadridTime.formatDisplayDate(fechaAdjudicacion)
        val title = if (isUpdateVersion) {
            "Listado actualizado ($displayDate)"
        } else {
            "$total nuevas plazas ofertadas ($displayDate)"
        }
        val body = "$breakdown. Toca para consultar el listado provisional."

        // Persist dedup record BEFORE checking runtime permission so we never double-notify on same SHA
        notificationLogDao.insert(
            NotificationLogEntity(
                dedupKey = dedupKey,
                convocatoriaId = convocatoriaId,
                sentAtMillis = System.currentTimeMillis(),
                title = title,
                body = body,
                plazasCount = total
            )
        )

        if (!hasNotificationPermission()) return false

        val openIntent = PendingIntent.getActivity(
            context,
            convocatoriaId.toInt(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", "PLAZAS")
                putExtra("convocatoria_id", convocatoriaId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_PLAZAS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSilent(silent)
            .setContentIntent(openIntent)

        return try {
            NotificationManagerCompat.from(context).notify(convocatoriaId.toInt() + 1000, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    suspend fun notifyNewResolucionIfNotSent(
        convocatoriaId: Long,
        pdfSha256: String,
        fechaAdjudicacion: String,
        totalAdjudicadas: Int,
        specialtyCounts: Map<String, Int>,
        notifiedSpecialties: Set<String>,
        silent: Boolean = false
    ): Boolean {
        val cleanSha = pdfSha256.trim()
        if (cleanSha.isEmpty()) return false

        val filteredCounts = specialtyCounts.filter { (group, count) ->
            count > 0 && (notifiedSpecialties.isEmpty() || group in notifiedSpecialties)
        }
        val effectiveCount = if (filteredCounts.isNotEmpty()) filteredCounts.values.sum() else totalAdjudicadas
        val dedupKey = "${cleanSha}_RES_${notifiedSpecialties.sorted().joinToString(",")}"
        if (notificationLogDao.getByDedupKey(dedupKey) != null) {
            return false
        }

        val displayDate = MadridTime.formatDisplayDate(fechaAdjudicacion)
        val title = "Nueva resolución de profesores ($displayDate)"
        val breakdown = if (filteredCounts.isNotEmpty()) {
            filteredCounts.entries
                .sortedByDescending { it.value }
                .joinToString(", ") { (g, c) -> "${SpecialtyGroup.fromNameOrDefault(g).shortLabel}: $c" } +
                ". "
        } else {
            ""
        }
        val body = "${breakdown}Se ha publicado el documento de resolución de Maestros ($effectiveCount adj. anonimizadas). Toca para abrirlo."

        notificationLogDao.insert(
            NotificationLogEntity(
                dedupKey = dedupKey,
                convocatoriaId = convocatoriaId,
                sentAtMillis = System.currentTimeMillis(),
                title = title,
                body = body,
                plazasCount = effectiveCount
            )
        )

        if (!hasNotificationPermission()) return false

        val openIntent = PendingIntent.getActivity(
            context,
            (convocatoriaId.toInt() + 2000),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", "INICIO")
                putExtra("convocatoria_id", convocatoriaId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_PLAZAS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSilent(silent)
            .setContentIntent(openIntent)

        return try {
            NotificationManagerCompat.from(context).notify(convocatoriaId.toInt() + 2000, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    suspend fun showFcmPushNotification(
        kind: String,
        pdfSha256: String,
        fechaAdjudicacion: String,
        title: String,
        body: String,
        totalCount: Int,
        notifiedSpecialties: Set<String>,
        silent: Boolean = false
    ): Boolean {
        val cleanSha = pdfSha256.trim()
        val isResolucion = kind.equals("RESOLUCION", ignoreCase = true)
        val suffix = if (isResolucion) "RES" else "NEW"
        val dedupKey = if (cleanSha.isNotEmpty()) {
            "${cleanSha}_${suffix}_${notifiedSpecialties.sorted().joinToString(",")}"
        } else {
            "FCM_${suffix}_${fechaAdjudicacion}_${title.hashCode()}"
        }
        if (notificationLogDao.getByDedupKey(dedupKey) != null) {
            return false
        }

        val notifId = if (cleanSha.isNotEmpty()) {
            (cleanSha.hashCode() and 0x7FFFFFFF).coerceAtLeast(3000)
        } else {
            (System.currentTimeMillis() and 0x7FFFFFFF).toInt().coerceAtLeast(3000)
        }

        notificationLogDao.insert(
            NotificationLogEntity(
                dedupKey = dedupKey,
                convocatoriaId = 0L,
                sentAtMillis = System.currentTimeMillis(),
                title = title,
                body = body,
                plazasCount = totalCount.coerceAtLeast(0)
            )
        )

        if (!hasNotificationPermission()) return false

        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_tab", if (isResolucion) "INICIO" else "PLAZAS")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_PLAZAS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSilent(silent)
            .setContentIntent(openIntent)

        return try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun sendTestNotification(silent: Boolean = false): Boolean {
        if (!hasNotificationPermission()) return false
        val openIntent = PendingIntent.getActivity(
            context,
            9999,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_PLAZAS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Prueba de notificación · Plazas Docentes CV")
            .setContentText("Los avisos de nuevas plazas están activos correctamente.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setSilent(silent)
            .setContentIntent(openIntent)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(9999, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun notifyPersistentError(message: String) {
        if (!hasNotificationPermission()) return
        val openIntent = PendingIntent.getActivity(
            context,
            9001,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ERROR)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Incidencia en monitorización GVA")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(9001, notification)
        } catch (_: SecurityException) {
            // Permission revoked
        }
    }

    companion object {
        const val CHANNEL_PLAZAS = "plazas_nuevas"
        const val CHANNEL_MONITOR = "monitor_activo"
        const val CHANNEL_ERROR = "monitor_errores"
        const val FOREGROUND_NOTIFICATION_ID = 4201
    }
}
