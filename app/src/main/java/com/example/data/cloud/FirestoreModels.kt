package com.example.data.cloud

import androidx.annotation.Keep
import com.example.data.db.CentroEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.PlazaConCentro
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
    val nombreArchivo: String? = null,
    val tipoProcedimiento: String? = null,
    val tipoDocumento: String? = null,
    val caracter: String? = null,
    val cuerpoDocente: String? = null,
    val fechaPublicacion: String? = null,
    val esDificilCobertura: Boolean? = null,
    val aiAnalyzed: Boolean? = null,
    val aiSummary: String? = null,
    val notaValidacion: String? = null,
    val duplicadoDe: String? = null,
    val hasTrimmedPdf: Boolean? = null,
    val trimmedPdfChunkCount: Int? = null,
    val trimmedPdfSizeBytes: Long? = null,
    val trimmedPdfPageCount: Int? = null,
    val aiModelUsed: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @Suppress("UNCHECKED_CAST")
    fun toCreateMap(): Map<String, Any> {
        val safeAdj = fechaAdjudicacion.trim().take(32).let { if (it.length >= 8) it else "2020-01-01" }
        val raw = mapOf<String, Any?>(
            "userId" to userId,
            "sha256" to sha256,
            "fechaAdjudicacion" to safeAdj,
            "fechaDocumento" to fechaDocumento.trim().take(64),
            "titulo" to titulo.take(300).ifBlank { "Convocatoria $safeAdj" },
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
            "nombreArchivo" to nombreArchivo?.take(200)?.takeIf { it.isNotBlank() },
            "tipoProcedimiento" to tipoProcedimiento?.take(64)?.takeIf { it.isNotBlank() },
            "tipoDocumento" to tipoDocumento?.take(64)?.takeIf { it.isNotBlank() },
            "caracter" to caracter?.take(32)?.takeIf { it.isNotBlank() },
            "cuerpoDocente" to cuerpoDocente?.take(128)?.takeIf { it.isNotBlank() },
            "fechaPublicacion" to fechaPublicacion?.take(64)?.takeIf { it.isNotBlank() },
            "esDificilCobertura" to esDificilCobertura,
            "aiAnalyzed" to aiAnalyzed,
            "aiSummary" to aiSummary?.take(600)?.takeIf { it.isNotBlank() },
            "notaValidacion" to notaValidacion?.take(400)?.takeIf { it.isNotBlank() },
            "duplicadoDe" to duplicadoDe?.take(128)?.takeIf { it.isNotBlank() },
            "hasTrimmedPdf" to hasTrimmedPdf,
            "trimmedPdfChunkCount" to trimmedPdfChunkCount,
            "trimmedPdfSizeBytes" to trimmedPdfSizeBytes,
            "trimmedPdfPageCount" to trimmedPdfPageCount,
            "aiModelUsed" to aiModelUsed?.take(64)?.takeIf { it.isNotBlank() },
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

data class CloudHistoryData(
    val convocatorias: List<ConvocatoriaEntity> = emptyList(),
    val plazas: List<PlazaConCentro> = emptyList(),
    val centros: List<CentroEntity> = emptyList(),
    val rawDocs: List<ConvocatoriaCloudDoc> = emptyList()
)

sealed interface CloudLiveStatus {
    data object SignedOut : CloudLiveStatus
    data object Loading : CloudLiveStatus
    data class Loaded(val convocatoriasCount: Int, val plazasCount: Int) : CloudLiveStatus
    data class Error(val message: String) : CloudLiveStatus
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
