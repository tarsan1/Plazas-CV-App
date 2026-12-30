package com.example.ui.cloud

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.cloud.HistoricalBatchUiState
import com.example.data.cloud.HistoricalImportItemState
import com.example.data.cloud.HistoricalImportStatus
import com.example.data.cloud.HistoricalManifestLoader
import com.example.data.cloud.HistoricalPdfImportEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "HistoricalImportVM"
private const val PREFS_NAME = "historical_import_progress"
private const val KEY_RESULTS_JSON = "results_json"

class HistoricalImportViewModel(
    application: Application,
    private val importEngine: HistoricalPdfImportEngine,
    private val userId: String
) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _uiState = MutableStateFlow(HistoricalBatchUiState())
    val uiState: StateFlow<HistoricalBatchUiState> = _uiState.asStateFlow()
    private var batchJob: Job? = null

    init {
        loadManifestAndSavedProgress()
    }

    private fun loadManifestAndSavedProgress() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val entries = HistoricalManifestLoader.loadFromAssets(getApplication())
                val savedMap = readSavedStatuses()
                val items = entries.map { entry ->
                    val saved = savedMap[entry.id]
                    if (saved != null) {
                        HistoricalImportItemState(
                            entry = entry,
                            status = saved.status,
                            plazasSaved = saved.plazasSaved,
                            aiAnalyzed = saved.aiAnalyzed,
                            message = saved.message,
                            resolvedUrl = saved.resolvedUrl.ifBlank { entry.url },
                            sha256 = saved.sha256
                        )
                    } else {
                        HistoricalImportItemState(entry = entry)
                    }
                }
                _uiState.update { it.copy(items = items, fatalError = null) }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading historical URL manifest", e)
                _uiState.update {
                    it.copy(fatalError = "No se pudo cargar la lista de enlaces históricos: ${e.localizedMessage}")
                }
            }
        }
    }

    fun startImport(onlyFailedOrPending: Boolean = true) {
        if (batchJob?.isActive == true) return
        val targets = _uiState.value.items.filter { item ->
            if (onlyFailedOrPending) {
                item.status == HistoricalImportStatus.PENDING || item.status == HistoricalImportStatus.ERROR
            } else {
                true
            }
        }
        if (targets.isEmpty()) return

        batchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    currentIndex = 0,
                    totalInRun = targets.size,
                    fatalError = null
                )
            }
            try {
                targets.forEachIndexed { runIdx, target ->
                    ensureActive()
                    _uiState.update {
                        it.copy(
                            currentIndex = runIdx + 1,
                            currentLabel = "${target.entry.declaredDate} · ${target.entry.fileName}"
                        )
                    }
                    val result = try {
                        importEngine.processSingleEntry(
                            userId = userId,
                            entry = target.entry,
                            onStatus = { status, msg ->
                                updateItem(target.entry.id) { cur ->
                                    cur.copy(status = status, message = msg)
                                }
                            }
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed importing ${target.entry.fileName}", e)
                        HistoricalImportItemState(
                            entry = target.entry,
                            status = HistoricalImportStatus.ERROR,
                            message = e.localizedMessage ?: "Error inesperado durante el análisis."
                        )
                    }

                    updateItem(target.entry.id) { result }
                    persistStatuses()
                }
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        currentLabel = "",
                        lastFinishedMillis = System.currentTimeMillis()
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { cur ->
                    cur.copy(
                        isRunning = false,
                        currentLabel = "",
                        items = cur.items.map { item ->
                            if (item.status == HistoricalImportStatus.DOWNLOADING ||
                                item.status == HistoricalImportStatus.ANALYZING_AI ||
                                item.status == HistoricalImportStatus.SAVING
                            ) {
                                item.copy(status = HistoricalImportStatus.PENDING, message = "Detenido por el usuario.")
                            } else item
                        }
                    )
                }
                throw e
            }
        }
    }

    fun stopImport() {
        batchJob?.cancel()
        batchJob = null
    }

    fun retryFailed() {
        val hasErrors = _uiState.value.items.any { it.status == HistoricalImportStatus.ERROR }
        if (!hasErrors) return
        _uiState.update { cur ->
            cur.copy(
                items = cur.items.map { item ->
                    if (item.status == HistoricalImportStatus.ERROR) {
                        item.copy(status = HistoricalImportStatus.PENDING, message = "")
                    } else item
                }
            )
        }
        startImport(onlyFailedOrPending = true)
    }

    private fun updateItem(entryId: String, transform: (HistoricalImportItemState) -> HistoricalImportItemState) {
        _uiState.update { cur ->
            cur.copy(
                items = cur.items.map { if (it.entry.id == entryId) transform(it) else it }
            )
        }
    }

    private fun persistStatuses() {
        try {
            val arr = JSONArray()
            _uiState.value.items.forEach { item ->
                if (item.status == HistoricalImportStatus.PENDING ||
                    item.status == HistoricalImportStatus.DOWNLOADING ||
                    item.status == HistoricalImportStatus.ANALYZING_AI ||
                    item.status == HistoricalImportStatus.SAVING
                ) return@forEach
                arr.put(
                    JSONObject().apply {
                        put("id", item.entry.id)
                        put("status", item.status.name)
                        put("plazasSaved", item.plazasSaved)
                        put("aiAnalyzed", item.aiAnalyzed)
                        put("message", item.message)
                        put("resolvedUrl", item.resolvedUrl)
                        put("sha256", item.sha256)
                    }
                )
            }
            prefs.edit().putString("${KEY_RESULTS_JSON}_$userId", arr.toString()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Could not persist historical import state", e)
        }
    }

    private data class SavedItemRecord(
        val status: HistoricalImportStatus,
        val plazasSaved: Int,
        val aiAnalyzed: Boolean,
        val message: String,
        val resolvedUrl: String,
        val sha256: String
    )

    private fun readSavedStatuses(): Map<String, SavedItemRecord> {
        val raw = prefs.getString("${KEY_RESULTS_JSON}_$userId", null) ?: return emptyMap()
        return try {
            val arr = JSONArray(raw)
            buildMap {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "")
                    val statusName = obj.optString("status", "")
                    val status = HistoricalImportStatus.entries.firstOrNull { it.name == statusName } ?: continue
                    if (id.isNotBlank()) {
                        put(
                            id,
                            SavedItemRecord(
                                status = status,
                                plazasSaved = obj.optInt("plazasSaved", 0),
                                aiAnalyzed = obj.optBoolean("aiAnalyzed", false),
                                message = obj.optString("message", ""),
                                resolvedUrl = obj.optString("resolvedUrl", ""),
                                sha256 = obj.optString("sha256", "")
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
