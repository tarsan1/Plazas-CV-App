package com.example.data.cloud

import android.content.Context
import com.example.ai.HistoricalPdfAiAnalyzer
import com.example.data.db.SpecialtyDefaults
import com.example.data.pdf.GvaPdfExtractor
import com.example.data.pdf.PdfExtractionResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Downloads, validates (%PDF header, non-lis_sec), extracts text & structured rows,
 * runs Firebase AI Logic analysis, and writes historical Maestros records to Firestore.
 */
class HistoricalPdfImportEngine(
    private val context: Context,
    private val cloudRepo: FirestoreSyncRepository,
    private val aiAnalyzer: HistoricalPdfAiAnalyzer = HistoricalPdfAiAnalyzer()
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val pdfExtractor by lazy { GvaPdfExtractor(context) }

    suspend fun processSingleEntry(
        userId: String,
        entry: HistoricalUrlEntry,
        onStatus: (HistoricalImportStatus, String) -> Unit
    ): HistoricalImportItemState = withContext(Dispatchers.IO) {
        if (entry.url.contains("lis_sec", ignoreCase = true) || entry.fileName.contains("lis_sec", ignoreCase = true)) {
            return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.EXCLUDED_NON_MAESTROS,
                message = "Excluido: contiene lis_sec (Secundaria)."
            )
        }
        if (entry.procedure.equals("DIFICIL_COBERTURA", ignoreCase = true) ||
            entry.note.contains("difícil cobertura", ignoreCase = true) ||
            entry.note.contains("dificil cobertura", ignoreCase = true)
        ) {
            return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.EXCLUDED_NON_MAESTROS,
                message = "Excluido: procedimiento de difícil cobertura."
            )
        }

        onStatus(HistoricalImportStatus.DOWNLOADING, "Descargando ${entry.fileName}…")
        val download = downloadPdfSafely(entry.url)
            ?: return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.ERROR,
                message = "Error de red o enlace no disponible."
            )

        val (resolvedUrl, bytes, etag, lastModified, errorMsg) = download
        if (bytes == null) {
            return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.ERROR,
                resolvedUrl = resolvedUrl,
                message = errorMsg ?: "No se pudo descargar el PDF."
            )
        }

        val header = bytes.take(5).toByteArray().toString(Charsets.ISO_8859_1)
        if (!header.startsWith("%PDF")) {
            return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.ERROR,
                resolvedUrl = resolvedUrl,
                message = "La URL no devuelve un PDF válido (sin cabecera %PDF)."
            )
        }

        val sha256 = sha256Hex(bytes)
        val rawTextAndPages = extractPlainTextAndPages(bytes)
        if (rawTextAndPages == null || rawTextAndPages.first.isBlank()) {
            return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.ERROR,
                resolvedUrl = resolvedUrl,
                sha256 = sha256,
                message = "PDF sin texto extraíble o protegido con contraseña."
            )
        }

        val (fullText, pageCount) = rawTextAndPages
        val isProvisionalTable = entry.docType == "PUESTOS_PROVISIONALES" ||
            entry.fileName.contains("pue_prov", ignoreCase = true)

        val deterministicResult = if (isProvisionalTable) {
            pdfExtractor.extractFromBytes(bytes, SpecialtyDefaults.initialEquivalences())
        } else null

        val deterministicOk = deterministicResult as? PdfExtractionResult.Success
        val needsAiRows = deterministicOk == null || deterministicOk.targetPlazas.isEmpty()

        onStatus(HistoricalImportStatus.ANALYZING_AI, "Analizando ${entry.fileName} con IA…")
        val aiDoc = aiAnalyzer.analyzeDocument(
            entry = entry,
            sampleText = fullText,
            extractRowsWithAi = needsAiRows
        )

        if (!aiDoc.esMaestros) {
            return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.EXCLUDED_NON_MAESTROS,
                resolvedUrl = resolvedUrl,
                sha256 = sha256,
                aiAnalyzed = true,
                message = "Excluido por IA: ${aiDoc.cuerpoDocente}. ${aiDoc.resumen}".trim()
            )
        }
        val headerSample = fullText.take(2500).lowercase()
        if (aiDoc.tipoProcedimiento == "DIFICIL_COBERTURA" ||
            "difícil cobertura" in headerSample ||
            "dificil cobertura" in headerSample ||
            "difícil cobertura" in aiDoc.titulo.lowercase()
        ) {
            return@withContext HistoricalImportItemState(
                entry = entry,
                status = HistoricalImportStatus.EXCLUDED_NON_MAESTROS,
                resolvedUrl = resolvedUrl,
                sha256 = sha256,
                aiAnalyzed = true,
                message = "Excluido: PDF de difícil cobertura (no se guarda en la base de datos)."
            )
        }

        val finalRows: List<Map<String, Any>> = if (deterministicOk != null && deterministicOk.targetPlazas.isNotEmpty()) {
            deterministicOk.targetPlazas.map { p ->
                val jornada = if (p.horasInferidaCompleta || p.horas >= 22.99) "COMPLETA" else "PARCIAL"
                mapOf<String, Any>(
                    "dedupKey" to p.dedupKey,
                    "especialidadGrupo" to p.especialidadGrupo,
                    "especialidadCodigo" to p.especialidadCodigo,
                    "especialidadNombre" to p.especialidadNombre,
                    "cuerpo" to p.cuerpo.ifBlank { aiDoc.cuerpoDocente },
                    "provincia" to p.provincia,
                    "localidad" to p.localidad,
                    "pedania" to p.pedania,
                    "centroCodigo" to p.centroCodigo,
                    "centroNombre" to p.centroNombre,
                    "lloc" to p.lloc,
                    "nombrePuesto" to "",
                    "jornada" to jornada,
                    "horasRaw" to p.horasRaw,
                    "horas" to p.horas,
                    "horasInferidaCompleta" to p.horasInferidaCompleta,
                    "reqLing" to p.reqLing,
                    "itinerante" to p.itinerante,
                    "itineranteDetalleJson" to p.itineranteJson(),
                    "observaciones" to p.observaciones.replace(DNI_NIE_REGEX, "[redacted]").trim(),
                    "tipoPlaza" to p.tipoPlaza,
                    "esSustitucionConfirmada" to p.esSustitucionConfirmada,
                    "fueAdjudicada" to false,
                    "esAnonimizado" to true,
                    "numeroOrden" to p.pdfRowNumber.toString(),
                    "situacionPlaza" to "OFERTADA",
                    "tipoProcedimiento" to aiDoc.tipoProcedimiento,
                    "tipoDocumento" to aiDoc.tipoDocumento,
                    "caracter" to aiDoc.caracter,
                    "fechaAdjudicacion" to (deterministicOk.fechaAdjudicacion.ifBlank { aiDoc.fechaAdjudicacion }),
                    "fechaPublicacion" to aiDoc.fechaPublicacion,
                    "urlOriginal" to resolvedUrl,
                    "nombreArchivo" to entry.fileName,
                    "pdfPage" to p.pdfPage,
                    "pdfRowNumber" to p.pdfRowNumber
                )
            }
        } else {
            aiDoc.extractedRows
        }

        val finalAdjDate = (deterministicOk?.fechaAdjudicacion?.takeIf { it.isNotBlank() }
            ?: aiDoc.fechaAdjudicacion.takeIf { it.isNotBlank() }
            ?: entry.declaredDate)
        val finalPubDate = aiDoc.fechaPublicacion.ifBlank { finalAdjDate }
        val totalRowsInPdf = deterministicOk?.totalRowsDetected ?: finalRows.size

        onStatus(HistoricalImportStatus.SAVING, "Guardando ${finalRows.size} registros en Firestore…")
        val uploadRes = cloudRepo.uploadHistoricalConvocatoria(
            userId = userId,
            sha256 = sha256,
            fechaAdjudicacion = finalAdjDate,
            fechaDocumento = finalPubDate,
            fechaPublicacion = finalPubDate,
            titulo = aiDoc.titulo.ifBlank { "${entry.docType} $finalAdjDate" },
            pdfUrl = resolvedUrl,
            nombreArchivo = entry.fileName,
            pageCount = pageCount,
            source = "HISTORICO_IA_APP",
            tipoProcedimiento = aiDoc.tipoProcedimiento,
            tipoDocumento = aiDoc.tipoDocumento,
            caracter = aiDoc.caracter,
            cuerpoDocente = aiDoc.cuerpoDocente,
            esDificilCobertura = aiDoc.tipoProcedimiento == "DIFICIL_COBERTURA",
            aiAnalyzed = true,
            aiSummary = aiDoc.resumen,
            notaValidacion = listOf(entry.note, aiDoc.notaValidacion).filter { it.isNotBlank() }.joinToString(" · "),
            totalRowsInPdf = totalRowsInPdf,
            rowMaps = finalRows,
            etag = etag,
            lastModifiedHeader = lastModified
        )

        uploadRes.fold(
            onSuccess = { res ->
                if (res.skippedExisting > 0) {
                    HistoricalImportItemState(
                        entry = entry,
                        status = HistoricalImportStatus.DUPLICATE,
                        plazasSaved = 0,
                        aiAnalyzed = true,
                        resolvedUrl = resolvedUrl,
                        sha256 = sha256,
                        message = res.message
                    )
                } else {
                    HistoricalImportItemState(
                        entry = entry,
                        status = HistoricalImportStatus.SAVED,
                        plazasSaved = res.uploadedPlazas,
                        aiAnalyzed = true,
                        resolvedUrl = resolvedUrl,
                        sha256 = sha256,
                        message = "${aiDoc.tipoDocumento} (${aiDoc.caracter}) · ${res.uploadedPlazas} filas."
                    )
                }
            },
            onFailure = { err ->
                HistoricalImportItemState(
                    entry = entry,
                    status = HistoricalImportStatus.ERROR,
                    resolvedUrl = resolvedUrl,
                    sha256 = sha256,
                    aiAnalyzed = true,
                    message = err.localizedMessage ?: "Error al guardar en Firestore."
                )
            }
        )
    }

    private data class DownloadOutcome(
        val resolvedUrl: String,
        val bytes: ByteArray?,
        val etag: String?,
        val lastModified: String?,
        val error: String?
    )

    private fun downloadPdfSafely(originalUrl: String): DownloadOutcome? {
        val candidates = buildList {
            if (originalUrl.startsWith("http://", ignoreCase = true)) {
                add("https://" + originalUrl.removePrefix("http://").removePrefix("HTTP://"))
            }
            add(originalUrl)
        }.distinct()

        var lastError: String? = null
        for (url in candidates) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "PlazasDocentesCV/1.2 (Historical Import)")
                    .header("Accept", "application/pdf,*/*")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "HTTP ${resp.code} al abrir $url"
                        return@use
                    }
                    val body = resp.body?.bytes()
                    if (body == null || body.isEmpty()) {
                        lastError = "Respuesta vacía desde $url"
                        return@use
                    }
                    return DownloadOutcome(
                        resolvedUrl = resp.request.url.toString(),
                        bytes = body,
                        etag = resp.header("ETag"),
                        lastModified = resp.header("Last-Modified"),
                        error = null
                    )
                }
            } catch (e: Exception) {
                lastError = "Error de red: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        return DownloadOutcome(originalUrl, null, null, null, lastError)
    }

    private fun extractPlainTextAndPages(bytes: ByteArray): Pair<String, Int>? {
        return try {
            PDFBoxResourceLoader.init(context.applicationContext)
            PDDocument.load(bytes.inputStream()).use { doc ->
                if (doc.isEncrypted || doc.numberOfPages <= 0) return null
                val stripper = PDFTextStripper().apply {
                    startPage = 1
                    endPage = minOf(doc.numberOfPages, 25)
                    sortByPosition = true
                }
                stripper.getText(doc) to doc.numberOfPages
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val DNI_NIE_REGEX = Regex("\\b[XYZxyz]?\\d{7,8}[A-Za-z]\\b|\\b[A-Za-z]\\d{7}[A-Za-z0-9]\\b")
    }
}
