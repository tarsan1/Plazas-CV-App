package com.example.ui.cloud

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppRepository
import com.example.data.cloud.CloudSyncUiState
import com.example.data.cloud.ConvocatoriaCloudDoc
import com.example.data.cloud.FirestoreSyncRepository
import com.example.data.cloud.friendlyFirestoreMessage
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class FirestoreCloudSyncViewModel(
    private val cloudRepo: FirestoreSyncRepository,
    private val appRepository: AppRepository,
    private val currentUserId: String
) : ViewModel() {

    val cloudConvocatoriasState: StateFlow<CloudSyncUiState<List<ConvocatoriaCloudDoc>>> =
        cloudRepo.observeCloudConvocatorias(currentUserId)
            .map<List<ConvocatoriaCloudDoc>, CloudSyncUiState<List<ConvocatoriaCloudDoc>>> {
                CloudSyncUiState.Success(it)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud convocatorias", rootError)
                emit(CloudSyncUiState.Error(friendlyFirestoreMessage(rootError)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = CloudSyncUiState.Loading
            )

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    fun clearSyncMessage() {
        _syncMessage.value = null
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
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            val res = cloudRepo.restoreMissingConvocatorias(currentUserId) { doc, plazas ->
                appRepository.ingestFromCloudFirestore(doc, plazas)
            }
            res.fold(
                onSuccess = { summary ->
                    _syncMessage.value = summary.message
                    if (summary.restoredDocs > 0) {
                        appRepository.geoSync.assignBarriosFromCacheIfAvailable()
                        onRestored()
                    }
                },
                onFailure = { err ->
                    _syncMessage.value = friendlyFirestoreMessage(err)
                }
            )
            _isSyncing.value = false
        }
    }

    private companion object {
        const val TAG = "FirestoreSyncVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
