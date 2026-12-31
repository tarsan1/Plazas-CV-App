package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppPreferences
import com.example.data.model.GlobalSpecialtyScope
import com.example.data.model.SpecialtyGroup
import com.example.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Calendar

private val Context.dataStore by preferencesDataStore(name = "plazas_cv_prefs")

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val MONITORING_ENABLED = booleanPreferencesKey("monitoring_enabled")
        val CHECK_INTERVAL_MINUTES = intPreferencesKey("check_interval_minutes")
        val ACTIVE_START_HOUR = intPreferencesKey("active_start_hour")
        val ACTIVE_START_MINUTE = intPreferencesKey("active_start_minute")
        val ACTIVE_END_HOUR = intPreferencesKey("active_end_hour")
        val ACTIVE_END_MINUTE = intPreferencesKey("active_end_minute")
        val ACTIVE_DAYS = stringSetPreferencesKey("active_days")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val NOTIFIED_SPECIALTIES = stringSetPreferencesKey("notified_specialties")
        val SILENT_MODE = booleanPreferencesKey("silent_mode")
        val NOTIFY_ON_NEW_DOCUMENT = booleanPreferencesKey("notify_on_new_document")
        val NOTIFY_ON_RESOLUCION = booleanPreferencesKey("notify_on_resolucion")
        val NOTIFY_ON_ERRORS = booleanPreferencesKey("notify_on_errors")
        val NOTIFY_ON_UPDATED_VERSION = booleanPreferencesKey("notify_on_updated_version")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val TEXT_SCALE_LARGE = booleanPreferencesKey("text_scale_large")
        val BATTERY_GUIDANCE_DISMISSED = booleanPreferencesKey("battery_guidance_dismissed")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val VOICE_REPLY_ENABLED = booleanPreferencesKey("voice_reply_enabled")
        val UPDATE_SOURCE_URL = stringPreferencesKey("update_source_url")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LAST_UPDATE_CHECK_EPOCH_MS = longPreferencesKey("last_update_check_epoch_ms")
        val DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
        val LAST_PUBLISHED_DATE_ISO = stringPreferencesKey("last_published_date_iso")
        val USE_SERVER_FEED = booleanPreferencesKey("use_server_feed")
        val SERVER_FEED_ETAG = stringPreferencesKey("server_feed_etag")
        val GLOBAL_SPECIALTY_SCOPE = stringPreferencesKey("global_specialty_scope")
        val SHOW_ALL_HISTORY = booleanPreferencesKey("show_all_history")
        val KEEP_ONLY_LATEST_LOCAL_PDF = booleanPreferencesKey("keep_only_latest_local_pdf")
        val AUTO_FIRESTORE_BACKUP = booleanPreferencesKey("auto_firestore_backup")
    }

    val preferences: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        val dayStrings = prefs[Keys.ACTIVE_DAYS]
        val activeDays = if (dayStrings.isNullOrEmpty()) {
            setOf(Calendar.MONDAY, Calendar.WEDNESDAY)
        } else {
            dayStrings.mapNotNull { it.toIntOrNull() }.toSet()
                .ifEmpty { setOf(Calendar.MONDAY, Calendar.WEDNESDAY) }
        }
        val notified = prefs[Keys.NOTIFIED_SPECIALTIES]
            ?: SpecialtyGroup.entries.map { it.name }.toSet()
        val themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
            ThemeMode.entries.firstOrNull { it.name == raw }
        } ?: ThemeMode.SYSTEM

        AppPreferences(
            monitoringEnabled = prefs[Keys.MONITORING_ENABLED] ?: true,
            checkIntervalMinutes = prefs[Keys.CHECK_INTERVAL_MINUTES]?.let {
                if (it < 15) 30 else it.coerceIn(15, 120)
            } ?: 30,
            activeStartHour = (prefs[Keys.ACTIVE_START_HOUR] ?: 8).coerceIn(0, 23),
            activeStartMinute = (prefs[Keys.ACTIVE_START_MINUTE] ?: 0).coerceIn(0, 59),
            activeEndHour = (prefs[Keys.ACTIVE_END_HOUR] ?: 22).coerceIn(0, 23),
            activeEndMinute = (prefs[Keys.ACTIVE_END_MINUTE] ?: 0).coerceIn(0, 59),
            activeDays = activeDays,
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
            notifiedSpecialties = notified,
            silentMode = prefs[Keys.SILENT_MODE] ?: false,
            notifyOnNewDocument = prefs[Keys.NOTIFY_ON_NEW_DOCUMENT] ?: true,
            notifyOnResolucion = prefs[Keys.NOTIFY_ON_RESOLUCION] ?: true,
            notifyOnErrors = prefs[Keys.NOTIFY_ON_ERRORS] ?: false,
            notifyOnUpdatedVersion = prefs[Keys.NOTIFY_ON_UPDATED_VERSION] ?: true,
            themeMode = themeMode,
            textScaleLarge = prefs[Keys.TEXT_SCALE_LARGE] ?: false,
            lastBatteryGuidanceDismissed = prefs[Keys.BATTERY_GUIDANCE_DISMISSED] ?: false,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            voiceReplyEnabled = prefs[Keys.VOICE_REPLY_ENABLED] ?: true,
            updateSourceUrl = prefs[Keys.UPDATE_SOURCE_URL]?.takeIf { it.isNotBlank() }
                ?: com.example.data.update.AppUpdater.DEFAULT_UPDATE_SOURCE,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            lastUpdateCheckEpochMs = prefs[Keys.LAST_UPDATE_CHECK_EPOCH_MS] ?: 0L,
            dismissedUpdateVersion = prefs[Keys.DISMISSED_UPDATE_VERSION] ?: "",
            lastPublishedDateIso = prefs[Keys.LAST_PUBLISHED_DATE_ISO] ?: "",
            useServerFeed = prefs[Keys.USE_SERVER_FEED] ?: true,
            serverFeedEtag = prefs[Keys.SERVER_FEED_ETAG] ?: "",
            globalSpecialtyScope = GlobalSpecialtyScope.fromNameOrDefault(prefs[Keys.GLOBAL_SPECIALTY_SCOPE]),
            showAllHistory = prefs[Keys.SHOW_ALL_HISTORY] ?: false,
            keepOnlyLatestLocalPdf = prefs[Keys.KEEP_ONLY_LATEST_LOCAL_PDF] ?: false,
            autoFirestoreBackup = prefs[Keys.AUTO_FIRESTORE_BACKUP] ?: true
        )
    }

    suspend fun getCurrent(): AppPreferences = preferences.first()

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        val current = getCurrent()
        val next = transform(current)
        context.dataStore.edit { prefs ->
            prefs[Keys.MONITORING_ENABLED] = next.monitoringEnabled
            prefs[Keys.CHECK_INTERVAL_MINUTES] = next.checkIntervalMinutes
            prefs[Keys.ACTIVE_START_HOUR] = next.activeStartHour
            prefs[Keys.ACTIVE_START_MINUTE] = next.activeStartMinute
            prefs[Keys.ACTIVE_END_HOUR] = next.activeEndHour
            prefs[Keys.ACTIVE_END_MINUTE] = next.activeEndMinute
            prefs[Keys.ACTIVE_DAYS] = next.activeDays.map { it.toString() }.toSet()
            prefs[Keys.WIFI_ONLY] = next.wifiOnly
            prefs[Keys.NOTIFIED_SPECIALTIES] = next.notifiedSpecialties
            prefs[Keys.SILENT_MODE] = next.silentMode
            prefs[Keys.NOTIFY_ON_NEW_DOCUMENT] = next.notifyOnNewDocument
            prefs[Keys.NOTIFY_ON_RESOLUCION] = next.notifyOnResolucion
            prefs[Keys.NOTIFY_ON_ERRORS] = next.notifyOnErrors
            prefs[Keys.NOTIFY_ON_UPDATED_VERSION] = next.notifyOnUpdatedVersion
            prefs[Keys.THEME_MODE] = next.themeMode.name
            prefs[Keys.TEXT_SCALE_LARGE] = next.textScaleLarge
            prefs[Keys.BATTERY_GUIDANCE_DISMISSED] = next.lastBatteryGuidanceDismissed
            prefs[Keys.ONBOARDING_COMPLETED] = next.onboardingCompleted
            prefs[Keys.VOICE_REPLY_ENABLED] = next.voiceReplyEnabled
            prefs[Keys.UPDATE_SOURCE_URL] = next.updateSourceUrl.trim()
            prefs[Keys.AUTO_CHECK_UPDATES] = next.autoCheckUpdates
            prefs[Keys.LAST_UPDATE_CHECK_EPOCH_MS] = next.lastUpdateCheckEpochMs
            prefs[Keys.DISMISSED_UPDATE_VERSION] = next.dismissedUpdateVersion
            prefs[Keys.LAST_PUBLISHED_DATE_ISO] = next.lastPublishedDateIso
            prefs[Keys.USE_SERVER_FEED] = next.useServerFeed
            prefs[Keys.SERVER_FEED_ETAG] = next.serverFeedEtag
            prefs[Keys.GLOBAL_SPECIALTY_SCOPE] = next.globalSpecialtyScope.name
            prefs[Keys.SHOW_ALL_HISTORY] = next.showAllHistory
            prefs[Keys.KEEP_ONLY_LATEST_LOCAL_PDF] = next.keepOnlyLatestLocalPdf
            prefs[Keys.AUTO_FIRESTORE_BACKUP] = next.autoFirestoreBackup
        }
    }
}
