package com.example.data.notifications

import android.util.Log
import com.example.data.prefs.PreferencesRepository
import com.google.firebase.messaging.FirebaseMessaging

/**
 * Keeps Firebase Cloud Messaging topic subscriptions aligned with the user's
 * toggles in Ajustes so GitHub Actions pushes arrive directly in the app
 * (even when closed) with zero external apps like ntfy.
 */
object FcmTopicManager {
    private const val TAG = "FcmTopicManager"
    const val TOPIC_OFERTA = "plazas_oferta"
    const val TOPIC_RESOLUCION = "plazas_resolucion"

    fun syncTopics(notifyOnOferta: Boolean, notifyOnResolucion: Boolean) {
        val messaging = runCatching { FirebaseMessaging.getInstance() }.getOrElse { err ->
            Log.w(TAG, "FirebaseMessaging not initialized yet: ${err.message}")
            return
        }
        updateSubscription(messaging, TOPIC_OFERTA, notifyOnOferta)
        updateSubscription(messaging, TOPIC_RESOLUCION, notifyOnResolucion)
    }

    suspend fun syncFromPreferences(prefs: PreferencesRepository) {
        val current = prefs.getCurrent()
        syncTopics(
            notifyOnOferta = current.notifyOnNewDocument,
            notifyOnResolucion = current.notifyOnResolucion
        )
    }

    private fun updateSubscription(
        messaging: FirebaseMessaging,
        topic: String,
        enabled: Boolean
    ) {
        val task = if (enabled) {
            messaging.subscribeToTopic(topic)
        } else {
            messaging.unsubscribeFromTopic(topic)
        }
        task.addOnCompleteListener { result ->
            if (!result.isSuccessful) {
                Log.w(TAG, "Failed updating FCM topic '$topic' (enabled=$enabled)", result.exception)
            }
        }
    }
}
