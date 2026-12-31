package com.example.data.notifications

import android.util.Log
import com.example.PlazasApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * Receives high-priority data-only FCM pushes sent by GitHub Actions
 * whenever a new GVA offering or Maestros resolution document is published.
 * Applies the user's local Settings filters (toggles, specialties, silent mode)
 * and deduplicates against local Room notification logs before displaying.
 */
class PlazasMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = applicationContext as? PlazasApp ?: return
        runCatching {
            runBlocking {
                FcmTopicManager.syncFromPreferences(app.container.prefs)
            }
        }.onFailure { err ->
            Log.w(TAG, "Could not resync FCM topics on new token: ${err.message}")
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        if (data.isEmpty()) return

        val app = applicationContext as? PlazasApp ?: return
        val container = app.container
        val prefs = runCatching { runBlocking { container.prefs.getCurrent() } }.getOrNull() ?: return

        val kind = data["kind"].orEmpty().uppercase().ifBlank { "OFERTA" }
        val isResolucion = kind == "RESOLUCION"

        if (isResolucion && !prefs.notifyOnResolucion) return
        if (!isResolucion && !prefs.notifyOnNewDocument) return

        val countsJson = data["countsJson"].orEmpty()
        val specialtyCounts = parseCountsMap(countsJson)
        if (specialtyCounts.isNotEmpty() && prefs.notifiedSpecialties.isNotEmpty()) {
            val matching = specialtyCounts.entries.sumOf { (group, count) ->
                if (count > 0 && group in prefs.notifiedSpecialties) count else 0
            }
            if (matching <= 0) return
        }

        val sha256 = data["sha256"].orEmpty()
        val fechaAdj = data["fechaAdjudicacion"].orEmpty()
        val totalCount = data["totalCount"]?.toIntOrNull() ?: specialtyCounts.values.sum()
        val title = data["title"].orEmpty().ifBlank {
            if (isResolucion) "Nueva resolución de profesores" else "Nuevas plazas ofertadas"
        }
        val body = data["body"].orEmpty().ifBlank {
            "Se ha publicado un nuevo documento oficial GVA ($totalCount plazas)."
        }

        runCatching {
            runBlocking {
                container.notificationHelper.showFcmPushNotification(
                    kind = kind,
                    pdfSha256 = sha256,
                    fechaAdjudicacion = fechaAdj,
                    title = title,
                    body = body,
                    totalCount = totalCount,
                    notifiedSpecialties = prefs.notifiedSpecialties,
                    silent = prefs.silentMode
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed displaying FCM push notification: ${err.message}")
        }
    }

    private fun parseCountsMap(rawJson: String): Map<String, Int> {
        if (rawJson.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(rawJson)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optInt(key, 0)
                    if (value > 0) put(key, value)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private companion object {
        const val TAG = "PlazasMessagingService"
    }
}
