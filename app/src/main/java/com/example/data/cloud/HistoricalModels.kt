package com.example.data.cloud

import android.content.Context
import org.json.JSONArray

enum class HistoricalImportStatus {
    PENDING,
    DOWNLOADING,
    ANALYZING_AI,
    SAVING,
    SAVED,
    DUPLICATE,
    EXCLUDED_NON_MAESTROS,
    ERROR
}

data class HistoricalUrlEntry(
    val id: String,
    val year: Int,
    val declaredDate: String,
    val procedure: String,
    val docType: String,
    val caracter: String,
    val fileName: String,
    val url: String,
    val note: String = ""
)

data class HistoricalImportItemState(
    val entry: HistoricalUrlEntry,
    val status: HistoricalImportStatus = HistoricalImportStatus.PENDING,
    val plazasSaved: Int = 0,
    val aiAnalyzed: Boolean = false,
    val message: String = "",
    val resolvedUrl: String = entry.url,
    val sha256: String = ""
)

data class AiAnalyzedDocument(
    val esMaestros: Boolean,
    val cuerpoDocente: String,
    val tipoProcedimiento: String,
    val tipoDocumento: String,
    val caracter: String,
    val fechaAdjudicacion: String,
    val fechaPublicacion: String,
    val titulo: String,
    val resumen: String,
    val notaValidacion: String,
    val extractedRows: List<Map<String, Any>>
)

data class HistoricalBatchUiState(
    val items: List<HistoricalImportItemState> = emptyList(),
    val isRunning: Boolean = false,
    val currentLabel: String = "",
    val currentIndex: Int = 0,
    val totalInRun: Int = 0,
    val fatalError: String? = null,
    val lastFinishedMillis: Long = 0L
) {
    val totalCount: Int get() = items.size
    val savedCount: Int get() = items.count { it.status == HistoricalImportStatus.SAVED }
    val duplicateCount: Int get() = items.count { it.status == HistoricalImportStatus.DUPLICATE }
    val excludedCount: Int get() = items.count { it.status == HistoricalImportStatus.EXCLUDED_NON_MAESTROS }
    val errorCount: Int get() = items.count { it.status == HistoricalImportStatus.ERROR }
    val pendingCount: Int get() = items.count { it.status == HistoricalImportStatus.PENDING }
    val totalPlazasSaved: Int get() = items.sumOf { it.plazasSaved }
    val doneCount: Int get() = savedCount + duplicateCount + excludedCount + errorCount
}

object HistoricalManifestLoader {
    private const val ASSET_NAME = "gva_historical_urls.json"

    fun loadFromAssets(context: Context): List<HistoricalUrlEntry> {
        val raw = context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(raw)
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url", "").trim()
                val fileName = obj.optString("fileName", "").trim()
                val procedure = obj.optString("procedure", "CONTINUA").trim()
                val note = obj.optString("note", "")
                if (url.isBlank() ||
                    url.contains("lis_sec", ignoreCase = true) ||
                    fileName.contains("lis_sec", ignoreCase = true) ||
                    procedure.equals("DIFICIL_COBERTURA", ignoreCase = true) ||
                    note.contains("difícil cobertura", ignoreCase = true) ||
                    note.contains("dificil cobertura", ignoreCase = true)
                ) {
                    continue
                }
                add(
                    HistoricalUrlEntry(
                        id = obj.optString("id", "item_$i"),
                        year = obj.optInt("year", 0),
                        declaredDate = obj.optString("declaredDate", ""),
                        procedure = procedure,
                        docType = obj.optString("docType", "OTRO"),
                        caracter = obj.optString("caracter", "NO_ESPECIFICADO"),
                        fileName = fileName,
                        url = url,
                        note = note
                    )
                )
            }
        }
    }
}
