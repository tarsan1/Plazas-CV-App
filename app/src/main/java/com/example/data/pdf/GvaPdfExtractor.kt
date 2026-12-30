package com.example.data.pdf

import android.content.Context
import com.example.data.db.EspecialidadEquivalenciaEntity
import com.example.data.holidays.MadridTime
import com.example.data.model.ItineranteCentro
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

data class ExtractedPlaza(
    val especialidadGrupo: String,
    val especialidadCodigo: String,
    val especialidadNombre: String,
    val cuerpo: String,
    val provincia: String,
    val localidad: String,
    val pedania: String,
    val centroCodigo: String,
    val centroNombre: String,
    val lloc: String,
    val horasRaw: String,
    val horas: Double,
    val horasInferidaCompleta: Boolean,
    val reqLing: String,
    val itinerante: Boolean,
    val itineranteCentros: List<ItineranteCentro>,
    val observaciones: String,
    val tipoPlaza: String,
    val esSustitucionConfirmada: Boolean,
    val pdfPage: Int,
    val pdfRowNumber: Int,
    val fechaAdjudicacion: String,
    val dedupKey: String,
    val situacionPlaza: String = "OFERTADA"
) {
    fun itineranteJson(): String {
        if (itineranteCentros.isEmpty()) return "[]"
        val arr = JSONArray()
        itineranteCentros.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("codigo", c.codigo)
                    put("nombre", c.nombre)
                    put("localidad", c.localidad)
                    put("horas", c.horas)
                    put("especialidad", c.especialidad)
                }
            )
        }
        return arr.toString()
    }
}

sealed class PdfExtractionResult {
    data class Success(
        val fechaAdjudicacion: String,
        val fechaDocumento: String,
        val titulo: String,
        val pageCount: Int,
        val totalRowsDetected: Int,
        val nonTargetSpecialtyCodesSeen: Set<String>,
        val targetPlazas: List<ExtractedPlaza>,
        val warnings: List<String>,
        val sha256: String
    ) : PdfExtractionResult()

    data class Failure(
        val message: String,
        val isImageOnlyOrNoText: Boolean = false,
        val isEncrypted: Boolean = false
    ) : PdfExtractionResult()
}

sealed class PdfTrimResult {
    data class Success(
        val file: File,
        val savedPageCount: Int,
        val totalSourcePages: Int,
        val matchedPages: List<Int>
    ) : PdfTrimResult()

    data class NoMatchingPages(
        val totalSourcePages: Int,
        val reason: String = "El documento no contiene hojas con plazas de las 4 especialidades (120, 121, 128, 153)."
    ) : PdfTrimResult()

    data class Error(val message: String) : PdfTrimResult()
}

private data class GlyphChunk(
    val xRatio: Float,
    val yPt: Float,
    val text: String
)

private data class RawLine(
    val yPt: Float,
    val chunks: List<GlyphChunk>
)

class GvaPdfExtractor(private val context: Context? = null) {

    init {
        ensurePdfBoxInitialized(context)
    }

    fun extractFromFile(
        file: File,
        equivalences: List<EspecialidadEquivalenciaEntity>
    ): PdfExtractionResult {
        if (!file.exists() || file.length() == 0L) {
            return PdfExtractionResult.Failure("El archivo PDF está vacío o no existe.")
        }
        val sha = sha256(file)
        return try {
            file.inputStream().use { input ->
                extractFromStream(input, equivalences, sha)
            }
        } catch (e: Exception) {
            PdfExtractionResult.Failure("No se pudo leer el PDF: ${e.message ?: "error desconocido"}")
        }
    }

    fun extractFromBytes(
        bytes: ByteArray,
        equivalences: List<EspecialidadEquivalenciaEntity>
    ): PdfExtractionResult {
        if (bytes.isEmpty()) {
            return PdfExtractionResult.Failure("El archivo PDF descargado está vacío.")
        }
        val sha = sha256(bytes)
        return extractFromStream(bytes.inputStream(), equivalences, sha)
    }

    fun extractResolucionMaestrosFromFile(
        file: File,
        equivalences: List<EspecialidadEquivalenciaEntity>,
        fallbackDate: String = ""
    ): PdfExtractionResult {
        if (!file.exists() || file.length() == 0L) {
            return PdfExtractionResult.Failure("El archivo PDF está vacío o no existe.")
        }
        val sha = sha256(file)
        return try {
            file.inputStream().use { input ->
                extractResolucionMaestrosFromStream(input, equivalences, sha, fallbackDate)
            }
        } catch (e: Exception) {
            PdfExtractionResult.Failure("No se pudo leer el PDF de resolución: ${e.message ?: "error desconocido"}")
        }
    }

    fun extractResolucionMaestrosFromBytes(
        bytes: ByteArray,
        equivalences: List<EspecialidadEquivalenciaEntity>,
        fallbackDate: String = ""
    ): PdfExtractionResult {
        if (bytes.isEmpty()) {
            return PdfExtractionResult.Failure("El archivo PDF descargado está vacío.")
        }
        val sha = sha256(bytes)
        return extractResolucionMaestrosFromStream(bytes.inputStream(), equivalences, sha, fallbackDate)
    }

    /**
     * Deterministically extracts STRICTLY ANONYMIZED adjudicated Maestros positions ('Adjudicat')
     * for the 4 target specialties (120, 121, 128, 153) across ALL pages of a GVA *_lis_mae*.pdf.
     * Personal names, surnames, DNI, NIF and NIE are never stored.
     */
    fun extractResolucionMaestrosFromStream(
        inputStream: InputStream,
        equivalences: List<EspecialidadEquivalenciaEntity>,
        precomputedSha256: String? = null,
        fallbackDate: String = ""
    ): PdfExtractionResult {
        ensurePdfBoxInitialized(context)

        val allowed = com.example.data.db.SpecialtyDefaults.ALLOWED_CODES
        val enabledMap = equivalences
            .filter { it.enabled && it.codigo.trim().uppercase(Locale.ROOT) in allowed }
            .associateBy { it.codigo.trim().uppercase(Locale.ROOT) }

        val document: PDDocument = try {
            PDDocument.load(inputStream)
        } catch (e: Exception) {
            return PdfExtractionResult.Failure(
                "El PDF de resolución está dañado o no es válido (${e.message ?: e.javaClass.simpleName})."
            )
        }

        document.use { doc ->
            if (doc.isEncrypted) {
                return PdfExtractionResult.Failure(
                    "El PDF está protegido con contraseña y no puede leerse.",
                    isEncrypted = true
                )
            }
            val pageCount = doc.numberOfPages
            if (pageCount <= 0) {
                return PdfExtractionResult.Failure("El PDF no contiene páginas.")
            }

            var detectedAdjDate = ""
            var detectedDocDate = ""
            var totalAdjudicadas = 0
            var totalCharsExtracted = 0
            val extractedPlazas = mutableListOf<ExtractedPlaza>()
            val dupCounter = mutableMapOf<String, Int>()
            val warnings = mutableListOf<String>()

            val plainPageStripper = PDFTextStripper().apply { sortByPosition = true }
            val lineStripper = object : PDFTextStripper() {
                var pageLines = mutableListOf<RawLine>()
                private var currentY = Float.NaN
                private var currentPageWidth = 595.3f
                private val currentChunks = mutableListOf<GlyphChunk>()

                init {
                    sortByPosition = true
                }

                override fun startPage(page: PDPage?) {
                    super.startPage(page)
                    pageLines = mutableListOf()
                    currentChunks.clear()
                    currentY = Float.NaN
                    val box = page?.cropBox ?: page?.mediaBox
                    val rawW = box?.width ?: 595.3f
                    val rawH = box?.height ?: 841.9f
                    val rot = ((page?.rotation ?: 0) % 360 + 360) % 360
                    val effectiveW = if (rot == 90 || rot == 270) rawH else rawW
                    currentPageWidth = if (effectiveW > 1f) effectiveW else 595.3f
                }

                override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                    if (textPositions.isNullOrEmpty()) return
                    var chunkText = StringBuilder()
                    var chunkStartX = -1f
                    var lastEndX = -1f
                    var chunkY = 0f

                    fun commitChunk() {
                        val s = chunkText.toString().trim()
                        if (s.isNotEmpty() && chunkStartX >= 0f) {
                            val ratio = (chunkStartX / currentPageWidth).coerceIn(0f, 1f)
                            currentChunks.add(GlyphChunk(ratio, chunkY, s))
                        }
                        chunkText = StringBuilder()
                        chunkStartX = -1f
                        lastEndX = -1f
                    }

                    for (tp in textPositions) {
                        val ch = tp.unicode ?: continue
                        val x = tp.xDirAdj
                        val y = tp.yDirAdj
                        val w = tp.widthDirAdj

                        if (!currentY.isNaN() && abs(y - currentY) > 2.6f) {
                            commitChunk()
                            if (currentChunks.isNotEmpty()) {
                                pageLines.add(RawLine(currentY, currentChunks.toList()))
                                currentChunks.clear()
                            }
                        }
                        if (currentY.isNaN() || abs(y - currentY) > 2.6f) {
                            currentY = y
                        }

                        val gap = if (lastEndX >= 0f) x - lastEndX else 0f
                        if (chunkStartX >= 0f && gap > 2.8f) {
                            commitChunk()
                        } else if (chunkStartX >= 0f && gap > 1.15f && !chunkText.endsWith(" ") && !ch.startsWith(" ")) {
                            chunkText.append(' ')
                        }

                        if (chunkStartX < 0f) {
                            chunkStartX = x
                            chunkY = y
                        }
                        chunkText.append(ch)
                        lastEndX = x + w
                    }
                    commitChunk()
                }

                override fun endPage(page: PDPage?) {
                    if (currentChunks.isNotEmpty()) {
                        pageLines.add(RawLine(currentY, currentChunks.toList()))
                        currentChunks.clear()
                    }
                    super.endPage(page)
                }
            }

            data class ResCard(
                var lloc: String = "",
                var localidad: String = "",
                var centroCodigo: String = "",
                var centroNombre: String = "",
                var especialidadCodigo: String = "",
                var especialidadNombre: String = "",
                var horasRaw: String = "",
                var tipoPlaza: String = "",
                var adjudicat: Boolean = false
            )

            fun commitCard(card: ResCard, pageNum: Int) {
                if (!card.adjudicat) return
                if (card.centroCodigo.isBlank() || card.lloc.isBlank()) return
                totalAdjudicadas++
                val eq = enabledMap[card.especialidadCodigo] ?: return
                val effDate = detectedAdjDate.ifBlank {
                    detectedDocDate.ifBlank {
                        fallbackDate.ifBlank { MadridTime.todayIso() }
                    }
                }
                val parsedHoras = parseHoras(card.horasRaw)
                val horasInferida = parsedHoras == null
                val horasValor = parsedHoras ?: 23.0
                val normTipo = normalizeTipo(card.tipoPlaza)
                val isSust = isSustitucionConfirmada(normTipo)
                val prov = inferProvinciaFromCentroCode(card.centroCodigo)

                val baseKey = listOf(
                    "ADJ",
                    effDate,
                    eq.grupo,
                    card.especialidadCodigo,
                    card.centroCodigo,
                    card.lloc,
                    if (horasInferida) "FULL23" else String.format(Locale.ROOT, "%.2f", horasValor),
                    normTipo
                ).joinToString("|")
                val occ = (dupCounter[baseKey] ?: 0) + 1
                dupCounter[baseKey] = occ
                val dedupKey = if (occ == 1) baseKey else "$baseKey#$occ"

                extractedPlazas.add(
                    ExtractedPlaza(
                        especialidadGrupo = eq.grupo,
                        especialidadCodigo = card.especialidadCodigo,
                        especialidadNombre = card.especialidadNombre.ifBlank { eq.nombreOficial },
                        cuerpo = eq.cuerpoEsperado,
                        provincia = prov,
                        localidad = card.localidad.replace(DNI_NIE_REGEX, "[redacted]").trim(),
                        pedania = "",
                        centroCodigo = card.centroCodigo,
                        centroNombre = card.centroNombre.replace(DNI_NIE_REGEX, "[redacted]").trim(),
                        lloc = card.lloc,
                        horasRaw = card.horasRaw,
                        horas = horasValor,
                        horasInferidaCompleta = horasInferida,
                        reqLing = "",
                        itinerante = false,
                        itineranteCentros = emptyList(),
                        observaciones = "Adjudicada en resolución oficial GVA (datos anonimizados).",
                        tipoPlaza = normTipo,
                        esSustitucionConfirmada = isSust,
                        pdfPage = pageNum,
                        pdfRowNumber = totalAdjudicadas,
                        fechaAdjudicacion = effDate,
                        dedupKey = dedupKey,
                        situacionPlaza = "ADJUDICADA"
                    )
                )
            }

            for (pageNum in 1..pageCount) {
                plainPageStripper.startPage = pageNum
                plainPageStripper.endPage = pageNum
                val rawPageText = runCatching { plainPageStripper.getText(doc) }.getOrDefault("")
                totalCharsExtracted += rawPageText.trim().length

                if (detectedAdjDate.isEmpty()) {
                    ADJ_DATE_REGEX.find(rawPageText)?.let { m ->
                        MadridTime.parseSpanishDateToIso(m.groupValues[1])?.let { detectedAdjDate = it }
                    }
                }

                // Skip expensive layout sort on pages lacking any of the 4 target specialty codes
                if (pageNum > 1 && allowed.none { rawPageText.contains(it) }) {
                    val adjMatches = Regex("""\bAdjudicats?\b""").findAll(rawPageText).count()
                    totalAdjudicadas += adjMatches
                    continue
                }

                lineStripper.startPage = pageNum
                lineStripper.endPage = pageNum
                try {
                    lineStripper.getText(doc)
                } catch (e: Exception) {
                    warnings.add("Error leyendo página $pageNum de resolución: ${e.message}")
                    continue
                }

                val mergedLines = mergeByY(lineStripper.pageLines)
                var card = ResCard()

                for (line in mergedLines) {
                    val fullLine = line.chunks.joinToString(" ") { it.text }.replace(Regex("""\s+"""), " ").trim()
                    if (fullLine.isEmpty()) continue
                    if (detectedAdjDate.isEmpty()) {
                        ADJ_DATE_REGEX.find(fullLine)?.let { m ->
                            MadridTime.parseSpanishDateToIso(m.groupValues[1])?.let { detectedAdjDate = it }
                        }
                    }
                    if (detectedDocDate.isEmpty() && DOC_DATE_ONLY_REGEX.matches(fullLine)) {
                        MadridTime.parseSpanishDateToIso(fullLine)?.let { detectedDocDate = it }
                    }

                    val nonNameText = line.chunks
                        .filter { ch ->
                            ch.xRatio >= 0.115f || RES_NON_PII_HINT_REGEX.containsMatchIn(ch.text)
                        }
                        .joinToString(" ") { it.text }
                        .replace(Regex("""\s+"""), " ")
                        .trim()

                    val lowLine = fullLine.lowercase(Locale.ROOT)
                    if (lowLine.contains("no adjudicat") ||
                        lowLine.contains("desactivat") ||
                        lowLine.contains("ha participat") ||
                        lowLine.contains("no ha participat")
                    ) {
                        commitCard(card, pageNum)
                        card = ResCard()
                        continue
                    }

                    if (lowLine.contains("petici")) {
                        commitCard(card, pageNum)
                        card = ResCard()
                        continue
                    }

                    val cm = RES_CENTRO_REGEX.find(nonNameText) ?: RES_CENTRO_REGEX.find(fullLine)
                    if (cm != null) {
                        if (card.centroCodigo.isNotEmpty() && card.adjudicat) {
                            commitCard(card, pageNum)
                            card = ResCard()
                        }
                        card.lloc = cm.groupValues[1].trim()
                        card.localidad = cm.groupValues[2].trim()
                        card.centroCodigo = cm.groupValues[3].trim()
                        card.centroNombre = cm.groupValues[4].trim()
                    }

                    var specMatched = false
                    for (chunk in line.chunks) {
                        val sm = RES_SPEC_REGEX.matchEntire(chunk.text.trim())
                        if (sm != null) {
                            card.especialidadCodigo = sm.groupValues[1].trim()
                            card.especialidadNombre = sm.groupValues[2].replace(DNI_NIE_REGEX, "[redacted]").trim()
                            specMatched = true
                            break
                        }
                    }
                    if (!specMatched) {
                        val sm2 = RES_INLINE_SPEC_REGEX.find(nonNameText)
                        if (sm2 != null) {
                            card.especialidadCodigo = sm2.groupValues[1].trim()
                            card.especialidadNombre = sm2.groupValues[2].replace(DNI_NIE_REGEX, "[redacted]").trim()
                        }
                    }

                    HORAS_RES_RE_REGEX.find(fullLine)?.let { hm ->
                        card.horasRaw = hm.value.trim()
                    }

                    val upLine = fullLine.uppercase(Locale.ROOT)
                    if (upLine.contains("VACANT") || upLine.contains("DETERMINAD") || upLine.contains("INDETERMINAD")) {
                        val tipoChunk = line.chunks.firstOrNull { ch ->
                            val cu = ch.text.uppercase(Locale.ROOT)
                            cu.contains("VACANT") || cu.contains("DETERMINAD") || cu.contains("INDETERMINAD")
                        }
                        if (tipoChunk != null) {
                            card.tipoPlaza = tipoChunk.text.trim()
                        }
                    }

                    val hasAdjStatus = line.chunks.any { RES_ADJUDICAT_EXACT_REGEX.matches(it.text.trim()) }
                    if (hasAdjStatus) {
                        card.adjudicat = true
                        commitCard(card, pageNum)
                        card = ResCard()
                    }
                }
                commitCard(card, pageNum)
            }

            if (totalCharsExtracted < 50) {
                return PdfExtractionResult.Failure(
                    "El PDF de resolución no contiene texto extraíble.",
                    isImageOnlyOrNoText = true
                )
            }

            val finalAdjDate = detectedAdjDate.ifBlank {
                detectedDocDate.ifBlank { fallbackDate.ifBlank { MadridTime.todayIso() } }
            }
            val finalDocDate = detectedDocDate.ifBlank { finalAdjDate }
            val title = "Resolución Maestros ${MadridTime.formatDisplayDate(finalAdjDate)}"

            return PdfExtractionResult.Success(
                fechaAdjudicacion = finalAdjDate,
                fechaDocumento = finalDocDate,
                titulo = title,
                pageCount = pageCount,
                totalRowsDetected = totalAdjudicadas,
                nonTargetSpecialtyCodesSeen = emptySet(),
                targetPlazas = extractedPlazas,
                warnings = warnings,
                sha256 = precomputedSha256 ?: ""
            )
        }
    }


    /**
     * Scans [sourceFile] and writes ONLY the pages containing at least one of the 4 allowed
     * Maestros specialties (120, 121, 128, 153) to [targetFile].
     * Never writes the full original PDF if no target specialty pages are found.
     */
    fun extractTargetSpecialtyPages(
        sourceFile: File,
        targetFile: File,
        hintPages: Collection<Int> = emptySet(),
        equivalences: List<EspecialidadEquivalenciaEntity> = com.example.data.db.SpecialtyDefaults.initialEquivalences()
    ): PdfTrimResult {
        ensurePdfBoxInitialized(context)
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return PdfTrimResult.Error("El archivo PDF descargado está vacío.")
        }

        val allowed = com.example.data.db.SpecialtyDefaults.ALLOWED_CODES
        val parserPages = linkedSetOf<Int>()
        val extracted = extractFromFile(sourceFile, equivalences)
        if (extracted is PdfExtractionResult.Success) {
            extracted.targetPlazas
                .filter { it.especialidadCodigo in allowed && it.pdfPage >= 1 }
                .forEach { parserPages.add(it.pdfPage) }
        }

        return try {
            PDDocument.load(sourceFile).use { doc ->
                if (doc.isEncrypted) {
                    return PdfTrimResult.Error("El PDF está protegido con contraseña.")
                }
                val totalPages = doc.numberOfPages
                if (totalPages <= 0) {
                    return PdfTrimResult.Error("El PDF no contiene páginas.")
                }

                val matchedPages = linkedSetOf<Int>().apply {
                    addAll(parserPages.filter { it in 1..totalPages })
                    hintPages.filter { it in 1..totalPages }.forEach { add(it) }
                }

                val stripper = PDFTextStripper().apply { sortByPosition = true }
                var activeHeaderSpec = ""
                for (pageNum in 1..totalPages) {
                    stripper.startPage = pageNum
                    stripper.endPage = pageNum
                    val pageText = try {
                        stripper.getText(doc)
                    } catch (_: Exception) {
                        ""
                    }
                    if (pageText.isBlank()) continue

                    var pageHasTarget = false
                    var sawNewHeaderThisPage = false
                    for (rawLine in pageText.lineSequence()) {
                        val line = rawLine.trim()
                        if (line.isEmpty()) continue

                        val headerMatch = TRIM_SPEC_HEADER_REGEX.find(line)
                        if (headerMatch != null) {
                            sawNewHeaderThisPage = true
                            activeHeaderSpec = headerMatch.groupValues[1].trim().uppercase(Locale.ROOT)
                            if (activeHeaderSpec in allowed) {
                                pageHasTarget = true
                            }
                            continue
                        }

                        if (!sawNewHeaderThisPage && activeHeaderSpec in allowed &&
                            TRIM_ROW_CONTINUATION_REGEX.containsMatchIn(line)
                        ) {
                            pageHasTarget = true
                        }

                        if (TRIM_INLINE_SPEC_REGEX.containsMatchIn(line)) {
                            pageHasTarget = true
                        }
                    }

                    if (pageHasTarget) {
                        matchedPages.add(pageNum)
                    }
                }

                val sortedPages = matchedPages.filter { it in 1..totalPages }.distinct().sorted()
                if (sortedPages.isEmpty()) {
                    targetFile.delete()
                    return PdfTrimResult.NoMatchingPages(totalSourcePages = totalPages)
                }

                val tmpOut = File(
                    targetFile.parentFile ?: sourceFile.parentFile,
                    ".trim_tmp_${System.nanoTime()}.pdf"
                )
                try {
                    val savedCount = saveTrimmedPdf(sourceFile, tmpOut, sortedPages)
                    if (savedCount <= 0 || !tmpOut.exists() || tmpOut.length() == 0L) {
                        tmpOut.delete()
                        return PdfTrimResult.Error("No se pudo generar el PDF recortado.")
                    }
                    targetFile.parentFile?.mkdirs()
                    if (targetFile.exists()) targetFile.delete()
                    if (!tmpOut.renameTo(targetFile)) {
                        tmpOut.copyTo(targetFile, overwrite = true)
                        tmpOut.delete()
                    }
                    PdfTrimResult.Success(
                        file = targetFile,
                        savedPageCount = savedCount,
                        totalSourcePages = totalPages,
                        matchedPages = sortedPages
                    )
                } catch (e: Exception) {
                    tmpOut.delete()
                    PdfTrimResult.Error("Error recortando el PDF: ${e.message ?: "error desconocido"}")
                }
            }
        } catch (e: Exception) {
            PdfTrimResult.Error("No se pudo leer el PDF para recortarlo: ${e.message ?: "error"}")
        }
    }

    fun extractFromStream(
        inputStream: InputStream,
        equivalences: List<EspecialidadEquivalenciaEntity>,
        precomputedSha256: String? = null
    ): PdfExtractionResult {
        ensurePdfBoxInitialized(context)

        val allowed = com.example.data.db.SpecialtyDefaults.ALLOWED_CODES
        val enabledMap = equivalences
            .filter { it.enabled && it.codigo.trim().uppercase(Locale.ROOT) in allowed }
            .associateBy { it.codigo.trim().uppercase(Locale.ROOT) }
        val knownDisabledCodes = equivalences
            .filter { !it.enabled || it.codigo.trim().uppercase(Locale.ROOT) !in allowed }
            .map { it.codigo.trim().uppercase(Locale.ROOT) }
            .toSet()

        val document: PDDocument = try {
            PDDocument.load(inputStream)
        } catch (e: Exception) {
            return PdfExtractionResult.Failure(
                "El PDF está dañado o no es válido (${e.message ?: e.javaClass.simpleName})."
            )
        }

        document.use { doc ->
            if (doc.isEncrypted) {
                return PdfExtractionResult.Failure(
                    "El PDF está protegido con contraseña y no puede leerse.",
                    isEncrypted = true
                )
            }

            val pageCount = doc.numberOfPages
            if (pageCount <= 0) {
                return PdfExtractionResult.Failure("El PDF no contiene páginas.")
            }

            var detectedAdjDate = ""
            var detectedDocDate = ""
            var currentCuerpo = ""
            var currentSpecCode = ""
            var currentSpecName = ""
            var currentProvincia = ""
            var totalRowsDetected = 0
            var totalCharsExtracted = 0
            val nonTargetCodes = linkedSetOf<String>()
            val warnings = mutableListOf<String>()

            val extractedPlazas = mutableListOf<ExtractedPlaza>()
            val duplicateCounter = mutableMapOf<String, Int>()
            var lastActivePlazaIndex = -1
            var pendingItinerantes = mutableListOf<ItineranteCentro>()
            var pendingObs = StringBuilder()
            var pendingReqLing = StringBuilder()

            fun flushActiveExtras() {
                if (lastActivePlazaIndex >= 0 && lastActivePlazaIndex < extractedPlazas.size) {
                    val prev = extractedPlazas[lastActivePlazaIndex]
                    val mergedObs = buildString {
                        if (prev.observaciones.isNotBlank()) append(prev.observaciones)
                        val extra = pendingObs.toString().trim()
                        if (extra.isNotBlank()) {
                            if (isNotEmpty()) append(" ")
                            append(extra)
                        }
                    }.replace(Regex("""\s+"""), " ").trim()

                    val mergedReq = buildString {
                        if (prev.reqLing.isNotBlank()) append(prev.reqLing)
                        val extra = pendingReqLing.toString().trim()
                        if (extra.isNotBlank()) {
                            if (isNotEmpty()) append(" ")
                            append(extra)
                        }
                    }.replace(Regex("""\s+"""), " ").trim()

                    val mergedItis = if (pendingItinerantes.isNotEmpty()) {
                        prev.itineranteCentros + pendingItinerantes
                    } else {
                        prev.itineranteCentros
                    }

                    if (mergedObs != prev.observaciones || mergedReq != prev.reqLing || mergedItis.size != prev.itineranteCentros.size) {
                        extractedPlazas[lastActivePlazaIndex] = prev.copy(
                            observaciones = mergedObs,
                            reqLing = mergedReq,
                            itineranteCentros = mergedItis,
                            itinerante = prev.itinerante || mergedItis.isNotEmpty()
                        )
                    }
                }
                pendingObs = StringBuilder()
                pendingReqLing = StringBuilder()
                pendingItinerantes = mutableListOf()
            }

            val pageCollector = object : PDFTextStripper() {
                var pageLines = mutableListOf<RawLine>()
                private var currentY = Float.NaN
                private var currentPageWidth = 841.9f
                private val currentChunks = mutableListOf<GlyphChunk>()

                init {
                    sortByPosition = true
                }

                override fun startPage(page: PDPage?) {
                    super.startPage(page)
                    pageLines = mutableListOf()
                    currentChunks.clear()
                    currentY = Float.NaN
                    val box = page?.cropBox ?: page?.mediaBox
                    val rawW = box?.width ?: 841.9f
                    val rawH = box?.height ?: 595.3f
                    val rot = ((page?.rotation ?: 0) % 360 + 360) % 360
                    val effectiveW = if (rot == 90 || rot == 270) rawH else rawW
                    currentPageWidth = if (effectiveW > 1f) effectiveW else 841.9f
                }

                override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                    if (textPositions.isNullOrEmpty()) return
                    var chunkText = StringBuilder()
                    var chunkStartX = -1f
                    var lastEndX = -1f
                    var chunkY = 0f

                    fun commitChunk() {
                        val s = chunkText.toString().trim()
                        if (s.isNotEmpty() && chunkStartX >= 0f) {
                            val ratio = (chunkStartX / currentPageWidth).coerceIn(0f, 1f)
                            currentChunks.add(GlyphChunk(ratio, chunkY, s))
                        }
                        chunkText = StringBuilder()
                        chunkStartX = -1f
                        lastEndX = -1f
                    }

                    for (tp in textPositions) {
                        val ch = tp.unicode ?: continue
                        val x = tp.xDirAdj
                        val y = tp.yDirAdj
                        val w = tp.widthDirAdj

                        if (!currentY.isNaN() && abs(y - currentY) > 2.6f) {
                            commitChunk()
                            if (currentChunks.isNotEmpty()) {
                                pageLines.add(RawLine(currentY, currentChunks.toList()))
                                currentChunks.clear()
                            }
                        }
                        if (currentY.isNaN() || abs(y - currentY) > 2.6f) {
                            currentY = y
                        }

                        val ratio = (x / currentPageWidth).coerceIn(0f, 1f)
                        val prevRatio = if (lastEndX >= 0f) (lastEndX / currentPageWidth) else ratio
                        val crossedColBoundary = crossedColumn(prevRatio, ratio)
                        val gap = if (lastEndX >= 0f) x - lastEndX else 0f

                        if (chunkStartX >= 0f && (gap > 3.2f || crossedColBoundary)) {
                            commitChunk()
                        } else if (chunkStartX >= 0f && gap > 1.15f && !chunkText.endsWith(" ") && !ch.startsWith(" ")) {
                            chunkText.append(' ')
                        }

                        if (chunkStartX < 0f) {
                            chunkStartX = x
                            chunkY = y
                        }
                        chunkText.append(ch)
                        lastEndX = x + w
                    }
                    commitChunk()
                }

                override fun endPage(page: PDPage?) {
                    if (currentChunks.isNotEmpty()) {
                        pageLines.add(RawLine(currentY, currentChunks.toList()))
                        currentChunks.clear()
                    }
                    super.endPage(page)
                }
            }

            for (pageNum in 1..pageCount) {
                pageCollector.startPage = pageNum
                pageCollector.endPage = pageNum
                try {
                    pageCollector.getText(doc)
                } catch (e: Exception) {
                    warnings.add("Error leyendo página $pageNum: ${e.message}")
                    continue
                }

                val mergedLines = mergeByY(pageCollector.pageLines)

                for (line in mergedLines) {
                    val fullText = line.chunks.joinToString(" ") { it.text }.replace(Regex("""\s+"""), " ").trim()
                    if (fullText.isEmpty()) continue
                    totalCharsExtracted += fullText.length

                    if (PAGE_FOOTER_REGEX.matches(fullText)) continue
                    if (fullText.contains("Avgda.Campanar", ignoreCase = true)) continue

                    if (detectedAdjDate.isEmpty()) {
                        ADJ_DATE_REGEX.find(fullText)?.let { m ->
                            MadridTime.parseSpanishDateToIso(m.groupValues[1])?.let { detectedAdjDate = it }
                        }
                    }

                    if (detectedDocDate.isEmpty() && fullText.matches(DOC_DATE_ONLY_REGEX)) {
                        MadridTime.parseSpanishDateToIso(fullText)?.let { detectedDocDate = it }
                        continue
                    }
                    if (fullText.contains("ADJUDICACI", ignoreCase = true) && detectedDocDate.isEmpty()) {
                        DATE_ANY_REGEX.findAll(fullText).lastOrNull()?.let { m ->
                            val iso = MadridTime.parseSpanishDateToIso(m.value)
                            if (iso != null && iso != detectedAdjDate) detectedDocDate = iso
                        }
                        continue
                    }

                    if (fullText.startsWith("CUERPO/COS", ignoreCase = true)) {
                        flushActiveExtras()
                        lastActivePlazaIndex = -1
                        val valText = fullText.substringAfter(":", "").trim()
                        if (valText.isNotEmpty()) currentCuerpo = valText
                        continue
                    }

                    if (fullText.startsWith("ESPECIALIDAD/ESPECIALITAT", ignoreCase = true)) {
                        flushActiveExtras()
                        lastActivePlazaIndex = -1
                        val valText = fullText.substringAfter(":", "").trim()
                        val m = SPEC_REGEX.find(valText)
                        if (m != null) {
                            currentSpecCode = m.groupValues[1].trim().uppercase(Locale.ROOT)
                            currentSpecName = m.groupValues[2].trim()
                            if (!enabledMap.containsKey(currentSpecCode) && !knownDisabledCodes.contains(currentSpecCode)) {
                                nonTargetCodes.add(currentSpecCode)
                            }
                        } else if (valText.isNotEmpty()) {
                            currentSpecCode = valText.take(6).trim().uppercase(Locale.ROOT)
                            currentSpecName = valText
                        }
                        continue
                    }

                    if (fullText.startsWith("PROVINCIA/PROVINCIA", ignoreCase = true)) {
                        flushActiveExtras()
                        lastActivePlazaIndex = -1
                        val valText = fullText.substringAfter(":", "").trim()
                        if (valText.isNotEmpty()) currentProvincia = normalizeProvincia(valText)
                        continue
                    }

                    if (fullText.contains("LOCALIDAD / LOCALITAT", ignoreCase = true) ||
                        (fullText.contains("LLOC") && fullText.contains("TIPUS/TIPO"))
                    ) {
                        continue
                    }

                    val itiMatch = ITINERANTE_SUBROW_REGEX.find(fullText)
                    if (itiMatch != null) {
                        if (lastActivePlazaIndex >= 0) {
                            val sub = parseItineranteSubRow(line.chunks, fullText)
                            if (sub != null) pendingItinerantes.add(sub)
                        }
                        continue
                    }

                    val bIndex = StringBuilder()
                    val bCentro = StringBuilder()
                    val bLloc = StringBuilder()
                    val bHoras = StringBuilder()
                    val bReq = StringBuilder()
                    val bIti = StringBuilder()
                    val bObs = StringBuilder()
                    val bTipo = StringBuilder()

                    for (chunk in line.chunks) {
                        val r = chunk.xRatio
                        val target = when {
                            r < COL_CENTRO_START -> bIndex
                            r < COL_LLOC_START -> bCentro
                            r < COL_HORES_START -> bLloc
                            r < COL_REQ_START -> bHoras
                            r < COL_ITI_START -> bReq
                            r < COL_OBS_START -> bIti
                            r < COL_TIPO_START -> bObs
                            else -> bTipo
                        }
                        if (target.isNotEmpty()) target.append(' ')
                        target.append(chunk.text)
                    }

                    val rowNumStr = bIndex.toString().trim()
                    val centroRaw = bCentro.toString().trim()
                    val llocStr = bLloc.toString().trim()
                    val horasStr = bHoras.toString().trim()
                    val reqStr = bReq.toString().trim()
                    val itiStr = bIti.toString().trim()
                    val obsStr = bObs.toString().trim()
                    val tipoStr = bTipo.toString().trim()

                    val (cleanCentro, resolvedLloc) = extractCentroAndLloc(centroRaw, llocStr)

                    val isMainRow = ROW_NUM_REGEX.matches(rowNumStr) && LLOC_REGEX.matches(resolvedLloc)
                    if (isMainRow) {
                        flushActiveExtras()
                        totalRowsDetected++

                        val eq = enabledMap[currentSpecCode]
                        if (eq == null) {
                            lastActivePlazaIndex = -1
                            if (currentSpecCode.isNotEmpty()) nonTargetCodes.add(currentSpecCode)
                            continue
                        }

                        val (localidad, pedania, centroCodigo, centroNombre) = parseCentroField(cleanCentro)
                        val parsedHoras = parseHoras(horasStr)
                        val horasInferida = parsedHoras == null
                        val horasValor = parsedHoras ?: 23.0
                        val isIti = itiStr.equals("SI", ignoreCase = true) || itiStr.equals("SÍ", ignoreCase = true)
                        val normalizedTipo = normalizeTipo(tipoStr)
                        val esSust = isSustitucionConfirmada(normalizedTipo)
                        val rowNum = rowNumStr.toIntOrNull() ?: totalRowsDetected
                        val effectiveDate = detectedAdjDate.ifBlank { detectedDocDate.ifBlank { MadridTime.todayIso() } }

                        val baseKey = listOf(
                            effectiveDate,
                            eq.grupo,
                            currentSpecCode,
                            centroCodigo.ifBlank { centroNombre },
                            resolvedLloc,
                            if (horasInferida) "FULL23" else String.format(Locale.ROOT, "%.2f", horasValor),
                            reqStr.uppercase(Locale.ROOT),
                            normalizedTipo
                        ).joinToString("|")
                        val occ = (duplicateCounter[baseKey] ?: 0) + 1
                        duplicateCounter[baseKey] = occ
                        val uniqueDedupKey = if (occ == 1) baseKey else "$baseKey#$occ"

                        extractedPlazas.add(
                            ExtractedPlaza(
                                especialidadGrupo = eq.grupo,
                                especialidadCodigo = currentSpecCode,
                                especialidadNombre = currentSpecName.ifBlank { eq.nombreOficial },
                                cuerpo = currentCuerpo.ifBlank { eq.cuerpoEsperado },
                                provincia = currentProvincia.ifBlank { inferProvinciaFromCentroCode(centroCodigo) },
                                localidad = localidad,
                                pedania = pedania,
                                centroCodigo = centroCodigo,
                                centroNombre = centroNombre,
                                lloc = resolvedLloc,
                                horasRaw = horasStr,
                                horas = horasValor,
                                horasInferidaCompleta = horasInferida,
                                reqLing = reqStr.trim(),
                                itinerante = isIti,
                                itineranteCentros = emptyList(),
                                observaciones = obsStr.trim(),
                                tipoPlaza = normalizedTipo,
                                esSustitucionConfirmada = esSust,
                                pdfPage = pageNum,
                                pdfRowNumber = rowNum,
                                fechaAdjudicacion = effectiveDate,
                                dedupKey = uniqueDedupKey
                            )
                        )
                        lastActivePlazaIndex = extractedPlazas.lastIndex
                    } else if (lastActivePlazaIndex >= 0) {
                        if (reqStr.isNotBlank() && cleanCentro.isBlank() && resolvedLloc.isBlank() && tipoStr.isBlank()) {
                            if (pendingReqLing.isNotEmpty()) pendingReqLing.append(' ')
                            pendingReqLing.append(reqStr.trim())
                        }
                        val obsContinuation = buildString {
                            if (obsStr.isNotBlank()) append(obsStr)
                            else if (reqStr.isBlank() && cleanCentro.isBlank() && resolvedLloc.isBlank() && tipoStr.isBlank()) {
                                append(fullText)
                            }
                        }.trim()
                        if (obsContinuation.isNotEmpty() && !obsContinuation.equals("NO", ignoreCase = true)) {
                            if (pendingObs.isNotEmpty()) pendingObs.append(' ')
                            pendingObs.append(obsContinuation)
                        }
                    }
                }
            }

            flushActiveExtras()

            if (totalCharsExtracted < 50) {
                return PdfExtractionResult.Failure(
                    "El PDF no contiene texto extraíble (posiblemente es un documento escaneado como imagen).",
                    isImageOnlyOrNoText = true
                )
            }

            val finalAdjDate = detectedAdjDate.ifBlank { detectedDocDate.ifBlank { MadridTime.todayIso() } }
            val finalDocDate = detectedDocDate.ifBlank { finalAdjDate }
            val title = "Adjudicación continua ${MadridTime.formatDisplayDate(finalAdjDate)}"

            if (totalRowsDetected == 0) {
                warnings.add("No se detectaron filas de tabla con el formato habitual de la GVA.")
            }

            return PdfExtractionResult.Success(
                fechaAdjudicacion = finalAdjDate,
                fechaDocumento = finalDocDate,
                titulo = title,
                pageCount = pageCount,
                totalRowsDetected = totalRowsDetected,
                nonTargetSpecialtyCodesSeen = nonTargetCodes,
                targetPlazas = extractedPlazas,
                warnings = warnings,
                sha256 = precomputedSha256 ?: ""
            )
        }
    }

    private fun mergeByY(lines: List<RawLine>): List<RawLine> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedBy { it.yPt }
        val result = mutableListOf<RawLine>()
        var currentY = sorted.first().yPt
        val bucket = mutableListOf<GlyphChunk>()

        for (line in sorted) {
            if (abs(line.yPt - currentY) <= 2.6f) {
                bucket.addAll(line.chunks)
            } else {
                result.add(RawLine(currentY, bucket.sortedBy { it.xRatio }))
                bucket.clear()
                currentY = line.yPt
                bucket.addAll(line.chunks)
            }
        }
        if (bucket.isNotEmpty()) {
            result.add(RawLine(currentY, bucket.sortedBy { it.xRatio }))
        }
        return result
    }

    private fun crossedColumn(prevRatio: Float, curRatio: Float): Boolean {
        val boundaries = floatArrayOf(
            COL_CENTRO_START,
            COL_LLOC_START,
            COL_HORES_START,
            COL_REQ_START,
            COL_ITI_START,
            COL_OBS_START,
            COL_TIPO_START
        )
        for (b in boundaries) {
            if (prevRatio < b - 0.002f && curRatio >= b - 0.002f) return true
        }
        return false
    }

    internal fun extractCentroAndLloc(centroRaw: String, llocRaw: String): Pair<String, String> {
        val cleanCentro = centroRaw.trim()
        val cleanLloc = llocRaw.trim()
        if (LLOC_REGEX.matches(cleanLloc)) {
            return cleanCentro to cleanLloc
        }
        // Recover 6-digit LLOC even when clipped trailing letters from a long center name touch it without whitespace
        val gluedLloc = Regex("""^(.*?)(\d{6})$""").find(cleanLloc)
        if (gluedLloc != null) {
            val strayPrefix = gluedLloc.groupValues[1]
            val llocDigits = gluedLloc.groupValues[2]
            val restoredCentro = if (strayPrefix.isBlank()) {
                cleanCentro
            } else {
                if (strayPrefix.first().isWhitespace()) "$cleanCentro ${strayPrefix.trim()}" else "$cleanCentro$strayPrefix".trim()
            }
            return restoredCentro to llocDigits
        }
        if (cleanLloc.isEmpty()) {
            val tailMatch = Regex("""^(.*?)(\d{6})$""").find(cleanCentro)
            if (tailMatch != null) {
                return tailMatch.groupValues[1].trim() to tailMatch.groupValues[2]
            }
        }
        val anyLloc = Regex("""(?<!\d)(\d{6})(?!\d)""").find(cleanLloc)
        if (anyLloc != null) {
            val prefix = cleanLloc.substring(0, anyLloc.range.first).trim()
            val restoredCentro = if (prefix.isEmpty()) cleanCentro else "$cleanCentro $prefix"
            return restoredCentro.trim() to anyLloc.groupValues[1]
        }
        // Recover 6-digit LLOC interleaved with overflowing letters from a clipped center name
        // (e.g. "H9U0E2L9A90" or "E9R1R83A7N1I" seen in official GVA PDFs where PDFBox sorts glyphs by X)
        val combinedTail = cleanLloc.replace(" ", "")
        if (combinedTail.length in 7..40) {
            val digitsOnly = combinedTail.filter { it.isDigit() }
            if (digitsOnly.length == 6 && combinedTail.any { it.isLetter() }) {
                val lettersOnly = combinedTail.filter { it.isLetter() }
                val restoredCentro = if (cleanCentro.isEmpty()) lettersOnly else "$cleanCentro$lettersOnly"
                return restoredCentro.trim() to digitsOnly
            }
        }
        // Also handle cases where digits are split across the end of bCentro and bLloc (even across spaces in long multi-word names)
        val combinedAll = "$cleanCentro $cleanLloc".trim()
        val afterCenterCode = Regex("""^(.+?\s*-\s*\d{8}\s*-\s*)(.+)$""").find(combinedAll)
        if (afterCenterCode != null) {
            val head = afterCenterCode.groupValues[1]
            val nameAndLloc = afterCenterCode.groupValues[2]
            val digitSpan = Regex("""\S*\d(?:\S*\s+){0,3}\S*\d\S*""").findAll(nameAndLloc).lastOrNull()
            if (digitSpan != null) {
                val spanText = digitSpan.value
                val digitsOnly = spanText.filter { it.isDigit() }
                if (digitsOnly.length == 6) {
                    val lettersOnly = spanText.replace(Regex("""\d"""), "").replace(Regex("""\s+"""), " ")
                    val restoredName = (nameAndLloc.substring(0, digitSpan.range.first) + lettersOnly + nameAndLloc.substring(digitSpan.range.last + 1))
                        .replace(Regex("""\s+"""), " ").trim()
                    return (head + restoredName).trim() to digitsOnly
                }
            }
        }
        return cleanCentro to cleanLloc
    }

    private data class ParsedCentro(
        val localidad: String,
        val pedania: String,
        val codigo: String,
        val nombre: String
    )

    private fun parseCentroField(raw: String): ParsedCentro {
        val clean = raw.replace(Regex("""\s+"""), " ").trim()
        val m = CENTRO_FIELD_REGEX.find(clean)
        if (m != null) {
            val locPart = m.groupValues[1].trim()
            val code = m.groupValues[2].trim()
            val nombre = m.groupValues[3].trim()
            val (loc, pedania) = if (locPart.contains(" - ")) {
                val idx = locPart.indexOf(" - ")
                locPart.substring(0, idx).trim() to locPart.substring(idx + 3).trim()
            } else {
                locPart to ""
            }
            return ParsedCentro(loc, pedania, code, nombre)
        }
        return ParsedCentro(clean, "", "", clean)
    }

    private fun parseItineranteSubRow(chunks: List<GlyphChunk>, fullText: String): ItineranteCentro? {
        val m = ITINERANTE_SUBROW_REGEX.find(fullText) ?: return null
        val codigo = m.groupValues[1]
        val rest = m.groupValues[2].trim()

        val horasMatch = HORAS_SUBROW_REGEX.find(rest)
        val horas = horasMatch?.groupValues?.get(1)?.trim().orEmpty()
        val beforeHoras = if (horasMatch != null) rest.substring(0, horasMatch.range.first).trim() else rest
        val especialidad = if (horasMatch != null) rest.substring(horasMatch.range.last + 1).trim() else ""

        val locMatch = Regex("""^(.+?)\s*\(([^)]+)\)\s*$""").find(beforeHoras)
        val nombre = locMatch?.groupValues?.get(1)?.trim() ?: beforeHoras.trim()
        val localidad = locMatch?.groupValues?.get(2)?.trim().orEmpty()

        val resolvedEsp = especialidad.ifBlank {
            chunks.filter { it.xRatio >= COL_OBS_START }.joinToString(" ") { it.text }
                .replace(HORAS_SUBROW_REGEX, "").trim()
        }

        return ItineranteCentro(
            codigo = codigo,
            nombre = nombre,
            localidad = localidad,
            horas = horas,
            especialidad = resolvedEsp
        )
    }

    private fun parseHoras(raw: String): Double? {
        val clean = raw.trim().replace(",", ".")
        if (clean.isEmpty()) return null
        val m = Regex("""(\d+(?:\.\d+)?)""").find(clean) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        return if (v in 0.5..40.0) v else null
    }

    private fun normalizeProvincia(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            lower.contains("alacant") || lower.contains("alicante") -> "Alacant"
            lower.contains("castell") -> "Castelló"
            lower.contains("val") -> "València"
            else -> raw.trim()
        }
    }

    private fun inferProvinciaFromCentroCode(codigo: String): String = when {
        codigo.startsWith("03") -> "Alacant"
        codigo.startsWith("12") -> "Castelló"
        codigo.startsWith("46") -> "València"
        else -> ""
    }

    internal fun normalizeTipo(raw: String): String {
        val clean = raw.replace(Regex("""\s+"""), " ").trim().uppercase(Locale.ROOT)
        return when {
            clean.isEmpty() -> "SIN ESPECIFICAR"
            clean.contains("VACANT") -> com.example.data.model.PlazaTypes.VACANTE
            clean.contains("INDETERMINAD") -> com.example.data.model.PlazaTypes.SUSTITUCION_INDETERMINADA
            clean.contains("DETERMINAD") -> com.example.data.model.PlazaTypes.SUSTITUCION_DETERMINADA
            clean.contains("SUSTITU") || clean.contains("SUBSTITU") -> clean
            else -> clean
        }
    }

    private fun isSustitucionConfirmada(normalizedTipo: String): Boolean {
        return normalizedTipo.contains("SUSTITU") || normalizedTipo.contains("SUBSTITU")
    }

    companion object {
        const val COL_CENTRO_START = 0.049f
        const val COL_LLOC_START = 0.343f
        const val COL_HORES_START = 0.385f
        const val COL_REQ_START = 0.419f
        const val COL_ITI_START = 0.535f
        const val COL_OBS_START = 0.578f
        const val COL_TIPO_START = 0.726f

        private val ROW_NUM_REGEX = Regex("""^\d{1,5}$""")
        private val LLOC_REGEX = Regex("""^\d{6}$""")
        private val SPEC_REGEX = Regex("""^([0-9A-Z]+)\s*-\s*(.+)$""")
        private val CENTRO_FIELD_REGEX = Regex("""^(.+?)\s*-\s*(\d{8})\s*-\s*(.+)$""")
        private val ADJ_DATE_REGEX = Regex("""D[ÍI]A\s+(\d{1,2}/\d{1,2}/\d{4})""", RegexOption.IGNORE_CASE)
        private val DOC_DATE_ONLY_REGEX = Regex("""^\d{1,2}/\d{1,2}/\d{4}$""")
        private val DATE_ANY_REGEX = Regex("""\d{1,2}/\d{1,2}/\d{4}""")
        private val PAGE_FOOTER_REGEX = Regex("""^P[àa]g\.?\s+\d+\s+de\s+\d+$""", RegexOption.IGNORE_CASE)
        private val ITINERANTE_SUBROW_REGEX = Regex("""^(\d{8})\s*:\s*(.+)$""")
        private val HORAS_SUBROW_REGEX = Regex("""(\d+[.,]\d+\s*hores)""", RegexOption.IGNORE_CASE)
        private val TRIM_SPEC_HEADER_REGEX = Regex(
            """ESPECIALIDAD\s*/\s*ESPECIALITAT\s*:\s*([0-9A-Z]{2,5})\b""",
            RegexOption.IGNORE_CASE
        )
        private val TRIM_INLINE_SPEC_REGEX = Regex(
            """(?<!\d)(120|121|128|153)\s*(?:/|-)\s*[A-ZÁÉÍÓÚÀÈÒÜÑÇ]{3,}""",
            RegexOption.IGNORE_CASE
        )
        private val TRIM_ROW_CONTINUATION_REGEX = Regex("""^\d{1,5}\s+.*\b\d{6}\b""")
        private val RES_CENTRO_REGEX = Regex("""(?<!\d)(\d{6})(?!\d)\s+(.+?)\((\d{8})\)\s*(.+)$""")
        private val RES_SPEC_REGEX = Regex("""^(120|121|128|153)\s*[/\-]\s*(.+)$""")
        private val RES_INLINE_SPEC_REGEX = Regex("""\b(120|121|128|153)\s*[/\-]\s*([^\n\r]+)$""")
        private val HORAS_RES_RE_REGEX = Regex("""\b(\d+(?:[.,]\d+)?)\s*hor(?:as|es)\b""", RegexOption.IGNORE_CASE)
        private val RES_ADJUDICAT_EXACT_REGEX = Regex("""^adjudicats?$""", RegexOption.IGNORE_CASE)
        private val RES_NON_PII_HINT_REGEX = Regex("""\d{6}|\d{8}|hor[ae]s|VACANT|SUSTITU|SUBSTITU""", RegexOption.IGNORE_CASE)
        private val DNI_NIE_REGEX = Regex("""\b[XYZxyz]?\d{7,8}[A-Za-z]\b|\b[A-Za-z]\d{7}[A-Za-z0-9]\b""")

        @Volatile
        private var pdfBoxInitialized = false

        fun ensurePdfBoxInitialized(context: Context?) {
            if (pdfBoxInitialized || context == null) return
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    try {
                        PDFBoxResourceLoader.init(context.applicationContext)
                        pdfBoxInitialized = true
                    } catch (_: Throwable) {
                        // Safe no-op fallback in JVM unit tests
                    }
                }
            }
        }

        fun sha256(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(bytes).joinToString("") { "%02x".format(it) }
        }

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(8192)
                var read = input.read(buf)
                while (read > 0) {
                    md.update(buf, 0, read)
                    read = input.read(buf)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun parseItineranteJson(json: String): List<ItineranteCentro> {
            if (json.isBlank() || json == "[]") return emptyList()
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    ItineranteCentro(
                        codigo = o.optString("codigo"),
                        nombre = o.optString("nombre"),
                        localidad = o.optString("localidad"),
                        horas = o.optString("horas"),
                        especialidad = o.optString("especialidad")
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        /**
         * Creates a new PDF containing ONLY the distinct 1-based page numbers provided,
         * discarding all pages that do not contain any of the target specialties.
         * Returns the number of pages saved (0 if [keepPagesOneBased] is empty or invalid).
         */
        fun saveTrimmedPdf(
            sourceFile: File,
            targetFile: File,
            keepPagesOneBased: Collection<Int>
        ): Int {
            val pagesToKeep = keepPagesOneBased.filter { it >= 1 }.distinct().sorted()
            if (pagesToKeep.isEmpty() || !sourceFile.exists() || sourceFile.length() == 0L) {
                return 0
            }
            targetFile.parentFile?.mkdirs()
            PDDocument.load(sourceFile).use { src ->
                val maxPage = src.numberOfPages
                val validPages = pagesToKeep.filter { it in 1..maxPage }
                if (validPages.isEmpty()) return 0
                PDDocument().use { dst ->
                    validPages.forEach { pageNum ->
                        val imported = dst.importPage(src.getPage(pageNum - 1))
                        // Ensure original page rotation is preserved faithfully
                        imported.rotation = src.getPage(pageNum - 1).rotation
                    }
                    dst.save(targetFile)
                    return validPages.size
                }
            }
        }
    }
}
