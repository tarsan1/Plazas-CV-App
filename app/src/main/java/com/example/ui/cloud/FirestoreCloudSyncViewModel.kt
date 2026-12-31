package com.example.ui.cloud

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppRepository
import com.example.data.MemoryPdfParseResult
import com.example.data.cloud.CloudHistoryData
import com.example.data.cloud.CloudSyncUiState
import com.example.data.cloud.CloudUploadResult
import com.example.data.cloud.ConvocatoriaCloudDoc
import com.example.data.cloud.FirestoreSyncRepository
import com.example.data.cloud.friendlyFirestoreMessage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreCloudSyncViewModel(
    private val cloudRepo: FirestoreSyncRepository,
    private val appRepository: AppRepository,
    private val currentUserId: String
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)

    val liveHistoryState: StateFlow<CloudSyncUiState<CloudHistoryData>> =
        retryTrigger
            .flatMapLatest {
                cloudRepo.observeLiveHistory(currentUserId)
                    .map<CloudHistoryData, CloudSyncUiState<CloudHistoryData>> {
                        CloudSyncUiState.Success(it)
                    }
                    .retryWhen { error, attempt ->
                        val fsError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fsError == null && error is CancellationException) throw error
                        val transient = fsError?.code in setOf(
                            FirebaseFirestoreException.Code.UNAVAILABLE,
                            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
                            FirebaseFirestoreException.Code.ABORTED,
                            FirebaseFirestoreException.Code.INTERNAL
                        )
                        if (transient && attempt < 3L) {
                            delay((attempt + 1) * 2000L)
                            true
                        } else {
                            false
                        }
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing live Firestore history", rootError)
                        emit(CloudSyncUiState.Error(friendlyFirestoreMessage(rootError)))
                    }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = CloudSyncUiState.Loading
            )

    fun retryLiveSync() {
        retryTrigger.value += 1
    }

    val cloudConvocatoriasState: StateFlow<CloudSyncUiState<List<ConvocatoriaCloudDoc>>> =
        liveHistoryState
            .map { state ->
                when (state) {
                    is CloudSyncUiState.Loading -> CloudSyncUiState.Loading
                    is CloudSyncUiState.Error -> CloudSyncUiState.Error(state.message)
                    is CloudSyncUiState.Success -> CloudSyncUiState.Success(state.data.rawDocs)
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = CloudSyncUiState.Loading
            )

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    fun clearSyncMessage() {
        _syncMessage.value = null
    }

    suspend fun downloadTrimmedPdf(
        sha256: String,
        docIdHint: String? = null
    ): Result<ByteArray> = cloudRepo.downloadTrimmedPdfFromCloud(sha256 = sha256, docIdHint = docIdHint)

    suspend fun uploadParsedConvocatoria(
        parsed: MemoryPdfParseResult.Parsed
    ): Result<CloudUploadResult> {
        return cloudRepo.uploadExtractedConvocatoria(
            userId = currentUserId,
            sha256 = parsed.sha256,
            fechaAdjudicacion = parsed.fechaAdjudicacion,
            fechaDocumento = parsed.fechaDocumento,
            titulo = parsed.titulo,
            pdfUrl = parsed.pdfUrl,
            pageCount = parsed.pageCount,
            totalRowsInPdf = parsed.totalRowsDetected,
            source = parsed.source,
            plazas = parsed.plazas,
            etag = parsed.etag,
            lastModifiedHeader = parsed.lastModifiedHeader,
            tipoDocumento = parsed.tipoDocumento,
            caracter = parsed.caracter
        )
    }

    fun uploadPendingToCloud(silent: Boolean = false) {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val res = cloudRepo.uploadLocalConvocatorias(currentUserId)
            res.fold(
                onSuccess = { summary ->
                    if (!silent || summary.uploadedDocs > 0) {
                        _syncMessage.value = summary.message
                    }
                },
                onFailure = { err ->
                    if (!silent) {
                        _syncMessage.value = friendlyFirestoreMessage(err)
                    }
                }
            )
            _isSyncing.value = false
        }
    }

    fun restoreFromCloud(onRestored: () -> Unit = {}) {
        // Live stream automatically refreshes RAM from Firestore; keep legacy button safely informative.
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val current = liveHistoryState.value
            _syncMessage.value = when (current) {
                is CloudSyncUiState.Success ->
                    "Datos leídos en directo desde Firestore: ${current.data.convocatorias.size} convocatorias (${current.data.plazas.size} plazas) en memoria."
                is CloudSyncUiState.Error -> current.message
                is CloudSyncUiState.Loading -> "Cargando datos en directo desde Firestore…"
            }
            onRestored()
            _isSyncing.value = false
        }
    }

    private companion object {
        const val TAG = "FirestoreSyncVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
