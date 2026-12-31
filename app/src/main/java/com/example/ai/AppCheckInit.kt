package com.example.ai

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import java.nio.charset.StandardCharsets
import java.util.UUID

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val LEGACY_BAD_ANDROID_ID = "9774d56d682e549c"

fun getAppCheckPersistenceKey(context: Context): String {
    val firebaseApp = if (FirebaseApp.getApps(context).isEmpty()) {
        FirebaseApp.initializeApp(context)
    } else {
        FirebaseApp.getInstance()
    }
    return firebaseApp?.persistenceKey ?: "default"
}

fun getAppCheckPrefs(context: Context): SharedPreferences {
    val persistenceKey = getAppCheckPersistenceKey(context)
    return context.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
}

private fun deriveStableDeviceDebugToken(context: Context): String {
    val androidId = try {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)?.trim()
    } catch (_: Exception) {
        null
    }
    if (androidId.isNullOrEmpty() || androidId == LEGACY_BAD_ANDROID_ID) {
        return UUID.randomUUID().toString()
    }
    val seed = "plazas-docentes-cv:appcheck:${getAppCheckPersistenceKey(context)}:$androidId"
    return UUID.nameUUIDFromBytes(seed.toByteArray(StandardCharsets.UTF_8)).toString()
}

/**
 * Returns the stable App Check debug token currently assigned to this phone.
 * When none is saved yet, derives a deterministic UUID v3 from ANDROID_ID (scoped to this
 * device + signing key on Android 8+) so it stays identical even after uninstall/reinstall
 * or clearing app data, as long as the APK uses the same permanent signing key.
 */
fun getOrGenerateAppCheckDebugToken(context: Context): String {
    val prefs = getAppCheckPrefs(context)
    var token = prefs.getString(DEBUG_SECRET_KEY, null)?.trim()
    if (token.isNullOrEmpty()) {
        token = deriveStableDeviceDebugToken(context)
        prefs.edit().putString(DEBUG_SECRET_KEY, token).commit()
        Log.i(TAG, "Persisted stable App Check debug token: $token")
    }
    return token
}

/**
 * Allows the user or admin to set a custom debug token if they already registered one in Firebase Console.
 */
fun setAppCheckDebugToken(context: Context, token: String): Boolean {
    val trimmed = token.trim()
    return if (trimmed.isNotEmpty()) {
        val success = getAppCheckPrefs(context).edit().putString(DEBUG_SECRET_KEY, trimmed).commit()
        Log.i(TAG, "Custom App Check debug token saved ($success): $trimmed")
        success
    } else {
        false
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val firebaseApp = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        }
        if (firebaseApp == null) {
            Log.w(TAG, "FirebaseApp not initialized (google-services.json missing); skipping App Check.")
            return
        }

        // 1. If Intent carries a debug token (e.g. from emulator launch harness), write it synchronously
        val debugTokenFromIntent = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
        if (!debugTokenFromIntent.isNullOrEmpty()) {
            getAppCheckPrefs(context).edit()
                .putString(DEBUG_SECRET_KEY, debugTokenFromIntent)
                .commit()
            Log.d(TAG, "App Check debug token from intent configured successfully.")
        } else {
            // Ensure a stable debug secret is generated and saved BEFORE installing DebugAppCheckProviderFactory
            getOrGenerateAppCheckDebugToken(context)
        }

        // 2. Install DebugAppCheckProviderFactory
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance()
        )
        Log.d(TAG, "DebugAppCheckProviderFactory installed successfully.")
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
