package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class ConvocatoriaCloudDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sha256: String = "",
    val fechaAdjudicacion: String = "",
    val fechaDocumento: String = "",
    val titulo: String = "",
    val pdfUrl: String? = null,
    val pageCount: Int = 0,
    val versionNumber: Int = 1,
    val activeVersion: Boolean = true,
    val source: String = "",
    val totalRowsInPdf: Int = 0,
    val matchingRowsExtracted: Int = 0,
    val chunkCount: Int = 0,
    val etag: String? = null,
    val lastModifiedHeader: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @Suppress("UNCHECKED_CAST")
    fun toCreateMap(): Map<String, Any> {
        val raw = mapOf<String, Any?>(
            "userId" to userId,
            "sha256" to sha256,
            "fechaAdjudicacion" to fechaAdjudicacion,
            "fechaDocumento" to fechaDocumento,
            "titulo" to titulo.take(300).ifBlank { "Convocatoria $fechaAdjudicacion" },
            "pdfUrl" to pdfUrl?.take(1000)?.takeIf { it.isNotBlank() },
            "pageCount" to pageCount.coerceIn(0, 5000),
            "versionNumber" to versionNumber.coerceIn(1, 1000),
            "activeVersion" to activeVersion,
            "source" to source.take(64).ifBlank { "APP" },
            "totalRowsInPdf" to totalRowsInPdf.coerceIn(0, 100000),
            "matchingRowsExtracted" to matchingRowsExtracted.coerceIn(0, 50000),
            "chunkCount" to chunkCount.coerceIn(0, 500),
            "etag" to etag?.take(256)?.takeIf { it.isNotBlank() },
            "lastModifiedHeader" to lastModifiedHeader?.take(128)?.takeIf { it.isNotBlank() },
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class ConvocatoriaChunkDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val convSha256: String = "",
    val chunkIndex: Int = 0,
    val plazas: List<Map<String, Any>> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> = mapOf(
        "userId" to userId,
        "convSha256" to convSha256,
        "chunkIndex" to chunkIndex,
        "plazas" to plazas,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

sealed interface CloudSyncUiState<out T> {
    data object Loading : CloudSyncUiState<Nothing>
    data class Success<T>(val data: T) : CloudSyncUiState<T>
    data class Error(val message: String) : CloudSyncUiState<Nothing>
}

data class CloudUploadResult(
    val uploadedDocs: Int,
    val uploadedPlazas: Int,
    val skippedExisting: Int,
    val message: String
)

data class CloudRestoreResult(
    val restoredDocs: Int,
    val restoredPlazas: Int,
    val totalCloudDocs: Int,
    val message: String
)
