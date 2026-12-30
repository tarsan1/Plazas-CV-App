package com.example.data.network

import android.content.Context
import com.example.data.holidays.MadridTime
import com.example.data.model.ItineranteCentro
import com.example.data.pdf.ExtractedPlaza
import com.example.data.pdf.GvaPdfExtractor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DiscoveredPdfLink(
    val url: String,
    val anchorText: String,
    val contextDateIso: String?,
    val fileName: String
)

sealed class ScrapeDiscoveryResult {
    data class Found(val link: DiscoveredPdfLink, val httpStatus: Int) : ScrapeDiscoveryResult()
    data class NotFound(val httpStatus: Int, val reason: String) : ScrapeDiscoveryResult()
    data class Error(val message: String, val httpStatus: Int? = null, val isNetworkError: Boolean = false) : ScrapeDiscoveryResult()
}

data class HeadCheckResult(
    val success: Boolean,
    val httpStatus: Int? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val contentLength: Long = -1L,
    val contentType: String = "",
    val errorMessage: String? = null
)

data class PdfDownloadResult(
    val success: Boolean,
    val file: File? = null,
    val fileSize: Long = 0L,
    val httpStatus: Int? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val errorMessage: String? = null
)

sealed class RemoteFeedResult {
    data class NotModified(val httpStatus: Int = 304) : RemoteFeedResult()
    data class Found(
        val link: DiscoveredPdfLink,
        val etag: String? = null,
        val lastModified: String? = null,
        val contentLength: Long = -1L,
        val feedEtag: String? = null,
        val archiveDataPath: String? = null
    ) : RemoteFeedResult()
    data class NotFound(val reason: String, val feedEtag: String? = null) : RemoteFeedResult()
    data class Unavailable(val reason: String) : RemoteFeedResult()
}

data class RemoteArchiveEntry(
    val sha256: String,
    val fechaAdjudicacion: String,
    val fechaDocumento: String,
    val titulo: String,
    val pdfUrl: String,
    val fileName: String,
    val pageCount: Int,
    val usefulPageCount: Int,
    val totalRowsInPdf: Int,
    val matchingRowsExtracted: Int,
    val dataPath: String,
    val etag: String? = null,
    val lastModified: String? = null
)

data class RemoteArchiveDocument(
    val sha256: String,
    val fechaAdjudicacion: String,
    val fechaDocumento: String,
    val titulo: String,
    val pdfUrl: String,
    val fileName: String,
    val pageCount: Int,
    val usefulPageCount: Int,
    val totalRowsInPdf: Int,
    val etag: String? = null,
    val lastModified: String? = null,
    val plazas: List<ExtractedPlaza>
)

class GvaScraper(
    private val context: Context? = null,
    private val client: OkHttpClient = defaultClient()
) {

    fun discoverOfficialPdfLink(): ScrapeDiscoveryResult {
        return fetchAndParseHtml(OFFICIAL_PAGE_URL) { html, baseUri, status ->
            parseOfficialPageHtml(html, baseUri = baseUri, httpStatus = status)
        }
    }

    fun discoverResolucionMaestrosLink(): ScrapeDiscoveryResult {
        return fetchAndParseHtml(RESOLUCION_PAGE_URL) { html, baseUri, status ->
            parseResolucionPageHtml(html, baseUri = baseUri, httpStatus = status)
        }
    }

    private inline fun fetchAndParseHtml(
        url: String,
        parser: (html: String, baseUri: String, status: Int) -> ScrapeDiscoveryResult
    ): ScrapeDiscoveryResult {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "es-ES,es;q=0.9,ca;q=0.8")
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val status = resp.code
                if (!resp.isSuccessful) {
                    return ScrapeDiscoveryResult.Error(
                        message = "La web oficial respondió con HTTP $status.",
                        httpStatus = status
                    )
                }
                val html = resp.body?.string().orEmpty()
                if (html.isBlank()) {
                    return ScrapeDiscoveryResult.Error(
                        message = "La página oficial devolvió una respuesta vacía.",
                        httpStatus = status
                    )
                }
                parser(html, resp.request.url.toString(), status)
            }
        } catch (e: java.io.IOException) {
            ScrapeDiscoveryResult.Error(
                message = "Sin conexión o tiempo de espera agotado: ${e.message ?: "error de red"}",
                isNetworkError = true
            )
        } catch (e: Exception) {
            ScrapeDiscoveryResult.Error(
                message = "Error analizando la web oficial: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    /**
     * Consulta un pequeño archivo JSON (< 1 KB) generado por GitHub Actions en sus servidores
     * usando ETag/If-None-Match (HTTP 304 no descarga cuerpo si no hay cambios).
     */
    fun checkRemoteFeed(
        feedUrl: String = DEFAULT_SERVER_FEED_URL,
        previousEtag: String? = null
    ): RemoteFeedResult {
        if (!feedUrl.startsWith("https://", ignoreCase = true)) {
            return RemoteFeedResult.Unavailable("URL de servidor no HTTPS.")
        }
        val reqBuilder = Request.Builder()
            .url(feedUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        if (!previousEtag.isNullOrBlank()) {
            reqBuilder.header("If-None-Match", previousEtag.trim())
        }
        return try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 304) {
                    return RemoteFeedResult.NotModified(304)
                }
                if (!resp.isSuccessful) {
                    return RemoteFeedResult.Unavailable("Feed remoto no disponible (HTTP ${resp.code}).")
                }
                val body = resp.body?.string().orEmpty()
                val feedEtag = resp.header("ETag")
                parseRemoteFeedJson(body, feedEtag)
            }
        } catch (e: Exception) {
            RemoteFeedResult.Unavailable(e.message ?: "error de red")
        }
    }

    internal fun parseRemoteFeedJson(jsonText: String, feedEtag: String? = null): RemoteFeedResult {
        return try {
            val obj = JSONObject(jsonText.trim().removePrefix("\uFEFF"))
            val status = obj.optString("status").uppercase(Locale.ROOT)
            if (status == "NOT_FOUND") {
                val reason = obj.optString("reason")
                    .ifBlank { "Sin publicaciones nuevas en el servidor." }
                return RemoteFeedResult.NotFound(reason = reason, feedEtag = feedEtag)
            }
            if (status != "FOUND") {
                return RemoteFeedResult.Unavailable("Estado de feed desconocido.")
            }
            val pdfUrl = obj.optString("pdfUrl").trim()
            if (!pdfUrl.startsWith("https://", ignoreCase = true)) {
                return RemoteFeedResult.Unavailable("Enlace PDF inválido en el feed.")
            }
            val urlLower = pdfUrl.lowercase(Locale.ROOT)
            if (FORBIDDEN_URL_TERMS.any { urlLower.contains(it) }) {
                return RemoteFeedResult.Unavailable("Enlace rechazado por filtro de seguridad.")
            }
            val fileName = obj.optString("fileName")
                .ifBlank { pdfUrl.substringAfterLast("/").substringBefore("?").ifBlank { "pue_prov.pdf" } }
            val anchorText = obj.optString("anchorText").ifBlank { "Listado provisional de puestos ofertados" }
            val contextDate = obj.optString("contextDateIso").takeIf { it.isNotBlank() }
            val etag = obj.optString("etag").takeIf { it.isNotBlank() }
            val lastMod = obj.optString("lastModified").takeIf { it.isNotBlank() }
            val contentLength = obj.optLong("contentLength", -1L)
            val archiveDataPath = sanitizeArchivePath(obj.optString("archiveDataPath"))

            RemoteFeedResult.Found(
                link = DiscoveredPdfLink(
                    url = pdfUrl,
                    anchorText = anchorText,
                    contextDateIso = contextDate,
                    fileName = fileName
                ),
                etag = etag,
                lastModified = lastMod,
                contentLength = contentLength,
                feedEtag = feedEtag,
                archiveDataPath = archiveDataPath
            )
        } catch (e: Exception) {
            RemoteFeedResult.Unavailable("JSON del feed inválido: ${e.message ?: "error"}")
        }
    }

    fun fetchArchiveIndex(indexUrl: String = DEFAULT_ARCHIVE_INDEX_URL): Result<List<RemoteArchiveEntry>> {
        if (!indexUrl.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("URL de archivo no HTTPS."))
        }
        val req = Request.Builder()
            .url(indexUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Archivo remoto no disponible (HTTP ${resp.code})."))
                }
                val body = resp.body?.string().orEmpty()
                Result.success(parseArchiveIndexJson(body))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun fetchArchiveDocument(dataPathOrUrl: String): Result<RemoteArchiveDocument> {
        val url = if (dataPathOrUrl.startsWith("https://", ignoreCase = true)) {
            dataPathOrUrl
        } else {
            val rel = sanitizeArchivePath(dataPathOrUrl)
                ?: return Result.failure(IllegalArgumentException("Ruta de archivo inválida."))
            "$GITHUB_FEED_BASE_URL/$rel"
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Documento archivado no disponible (HTTP ${resp.code})."))
                }
                val body = resp.body?.string().orEmpty()
                Result.success(parseArchiveDocumentJson(body))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseArchiveIndexJson(jsonText: String): List<RemoteArchiveEntry> {
        val clean = jsonText.trim().removePrefix("\uFEFF")
        if (clean.isEmpty()) return emptyList()
        val root = JSONObject(clean)
        val arr = root.optJSONArray("items") ?: return emptyList()
        val list = mutableListOf<RemoteArchiveEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sha = o.optString("sha256").trim()
            val dataPath = sanitizeArchivePath(o.optString("dataPath")) ?: continue
            val fechaAdj = o.optString("fechaAdjudicacion").trim()
            if (sha.isBlank() || fechaAdj.isBlank()) continue
            list.add(
                RemoteArchiveEntry(
                    sha256 = sha,
                    fechaAdjudicacion = fechaAdj,
                    fechaDocumento = o.optString("fechaDocumento").ifBlank { fechaAdj },
                    titulo = o.optString("titulo").ifBlank {
                        "Adjudicación continua ${MadridTime.formatDisplayDate(fechaAdj)}"
                    },
                    pdfUrl = o.optString("pdfUrl").trim(),
                    fileName = o.optString("fileName").ifBlank { "pue_prov.pdf" },
                    pageCount = o.optInt("pageCount", 0),
                    usefulPageCount = o.optInt("usefulPageCount", 0),
                    totalRowsInPdf = o.optInt("totalRowsInPdf", 0),
                    matchingRowsExtracted = o.optInt("matchingRowsExtracted", 0),
                    dataPath = dataPath,
                    etag = o.optString("etag").takeIf { it.isNotBlank() },
                    lastModified = o.optString("lastModified").takeIf { it.isNotBlank() }
                )
            )
        }
        return list
    }

    internal fun parseArchiveDocumentJson(jsonText: String): RemoteArchiveDocument {
        val root = JSONObject(jsonText.trim().removePrefix("\uFEFF"))
        val sha = root.getString("sha256").trim()
        val fechaAdj = root.getString("fechaAdjudicacion").trim()
        val fechaDoc = root.optString("fechaDocumento").ifBlank { fechaAdj }
        val titulo = root.optString("titulo").ifBlank {
            "Adjudicación continua ${MadridTime.formatDisplayDate(fechaAdj)}"
        }
        val pdfUrl = root.optString("pdfUrl").trim()
        val fileName = root.optString("fileName").ifBlank { "pue_prov.pdf" }
        val pageCount = root.optInt("pageCount", 0)
        val usefulPageCount = root.optInt("usefulPageCount", 0)
        val totalRows = root.optInt("totalRowsInPdf", 0)
        val etag = root.optString("etag").takeIf { it.isNotBlank() }
        val lastModified = root.optString("lastModified").takeIf { it.isNotBlank() }
        val plazasArr = root.optJSONArray("plazas") ?: JSONArray()

        val plazas = mutableListOf<ExtractedPlaza>()
        for (i in 0 until plazasArr.length()) {
            val o = plazasArr.optJSONObject(i) ?: continue
            val grupo = o.optString("g").ifBlank { o.optString("especialidadGrupo") }
            val espCod = o.optString("ec").ifBlank { o.optString("especialidadCodigo") }
            if (grupo.isBlank() || espCod.isBlank()) continue
            val espNom = o.optString("en").ifBlank { o.optString("especialidadNombre") }
            val cuerpo = o.optString("cu").ifBlank { o.optString("cuerpo") }
            val prov = o.optString("pr").ifBlank { o.optString("provincia") }
            val loc = o.optString("lo").ifBlank { o.optString("localidad") }
            val ped = o.optString("pe").ifBlank { o.optString("pedania") }
            val cc = o.optString("cc").ifBlank { o.optString("centroCodigo") }
            val cn = o.optString("cn").ifBlank { o.optString("centroNombre") }
            val lloc = o.optString("ll").ifBlank { o.optString("lloc") }
            val horasRaw = o.optString("hr").ifBlank { o.optString("horasRaw") }
            val horas = if (o.has("h")) o.optDouble("h", 23.0) else o.optDouble("horas", 23.0)
            val horasInf = if (o.has("hi")) o.optBoolean("hi", false) else o.optBoolean("horasInferidaCompleta", false)
            val reqLing = o.optString("rl").ifBlank { o.optString("reqLing") }
            val iti = if (o.has("it")) o.optBoolean("it", false) else o.optBoolean("itinerante", false)
            val itiJson = o.optString("itd").ifBlank { o.optString("itineranteDetalleJson", "[]") }
            val obs = o.optString("ob").ifBlank { o.optString("observaciones") }
            val tipo = o.optString("tp").ifBlank { o.optString("tipoPlaza", "SIN ESPECIFICAR") }
            val sust = if (o.has("su")) o.optBoolean("su", false) else o.optBoolean("esSustitucionConfirmada", false)
            val page = if (o.has("pg")) o.optInt("pg", 0) else o.optInt("pdfPage", 0)
            val rowNum = if (o.has("rn")) o.optInt("rn", i + 1) else o.optInt("pdfRowNumber", i + 1)
            val fa = o.optString("fa").ifBlank { o.optString("fechaAdjudicacion", fechaAdj) }
            val dedup = o.optString("dk").ifBlank { o.optString("dedupKey") }
                .ifBlank { "$fa|$grupo|$espCod|$cc|$lloc|$i" }

            plazas.add(
                ExtractedPlaza(
                    especialidadGrupo = grupo,
                    especialidadCodigo = espCod,
                    especialidadNombre = espNom,
                    cuerpo = cuerpo,
                    provincia = prov,
                    localidad = loc,
                    pedania = ped,
                    centroCodigo = cc,
                    centroNombre = cn,
                    lloc = lloc,
                    horasRaw = horasRaw,
                    horas = horas,
                    horasInferidaCompleta = horasInf,
                    reqLing = reqLing,
                    itinerante = iti,
                    itineranteCentros = GvaPdfExtractor.parseItineranteJson(itiJson),
                    observaciones = obs,
                    tipoPlaza = tipo,
                    esSustitucionConfirmada = sust,
                    pdfPage = page,
                    pdfRowNumber = rowNum,
                    fechaAdjudicacion = fa,
                    dedupKey = dedup
                )
            )
        }

        return RemoteArchiveDocument(
            sha256 = sha,
            fechaAdjudicacion = fechaAdj,
            fechaDocumento = fechaDoc,
            titulo = titulo,
            pdfUrl = pdfUrl,
            fileName = fileName,
            pageCount = pageCount,
            usefulPageCount = usefulPageCount,
            totalRowsInPdf = totalRows,
            etag = etag,
            lastModified = lastModified,
            plazas = plazas
        )
    }

    private fun sanitizeArchivePath(raw: String?): String? {
        val clean = raw?.trim()?.removePrefix("/") ?: return null
        if (clean.isEmpty() || clean.contains("..") || !clean.startsWith("archive/") || !clean.endsWith(".json")) {
            return null
        }
        return clean
    }

    /**
     * Analiza el HTML real de la página de Convocatoria y Petición Telemática de la GVA.
     * Localiza exclusivamente el enlace "Listado provisional de puestos ofertados para Maestros, Secundaria y otros Cuerpos"
     * y rechaza adjudicaciones definitivas, resultados, participantes, admitidos, excluidos, bolsas, resoluciones o URLs no HTTPS.
     */
    fun parseOfficialPageHtml(
        html: String,
        baseUri: String = OFFICIAL_PAGE_URL,
        httpStatus: Int = 200
    ): ScrapeDiscoveryResult {
        val doc = Jsoup.parse(html, baseUri)
        val links = doc.select("a[href]")

        data class ScoredCandidate(val link: DiscoveredPdfLink, val score: Int)
        val candidates = mutableListOf<ScoredCandidate>()

        for (a in links) {
            val absUrl = a.absUrl("href").trim().ifBlank { resolveUrl(baseUri, a.attr("href")) }
            if (absUrl.isBlank()) continue
            if (!absUrl.startsWith("https://", ignoreCase = true)) continue

            val textNormalized = normalize(a.text())
            val urlLower = absUrl.lowercase(Locale.ROOT)
            val parentText = normalize(a.parent()?.text().orEmpty())

            // Reject forbidden document types explicitly
            if (FORBIDDEN_TEXT_TERMS.any { textNormalized.contains(it) }) continue
            if (FORBIDDEN_URL_TERMS.any { urlLower.contains(it) }) continue

            val looksLikePdf = urlLower.contains(".pdf") || urlLower.contains("/documents/")
            if (!looksLikePdf) continue

            var score = 0
            if (textNormalized.contains("listado provisional de puestos ofertados")) score += 100
            if (textNormalized.contains("maestros") && textNormalized.contains("secundaria")) score += 40
            if (textNormalized.contains("puestos ofertados") && textNormalized.contains("provisional")) score += 60
            if (textNormalized.contains("llistat provisional de llocs oferits")) score += 90
            if (urlLower.contains("pue_prov")) score += 50
            if (parentText.contains("listado provisional de puestos ofertados") && urlLower.contains("pue_prov")) score += 30

            if (score < 60) continue

            val nearbyDate = extractNearbyDate(a.parent()?.parent()?.text().orEmpty(), a.parent()?.text().orEmpty(), a.text(), absUrl)
            val fileName = absUrl.substringAfterLast("/").substringBefore("?").ifBlank { "pue_prov.pdf" }
            candidates.add(
                ScoredCandidate(
                    DiscoveredPdfLink(
                        url = absUrl,
                        anchorText = a.text().trim(),
                        contextDateIso = nearbyDate,
                        fileName = fileName
                    ),
                    score
                )
            )
        }

        val best = candidates.maxByOrNull { it.score }
        return if (best != null) {
            ScrapeDiscoveryResult.Found(best.link, httpStatus)
        } else {
            ScrapeDiscoveryResult.NotFound(
                httpStatus = httpStatus,
                reason = "No se encontró el enlace «Listado provisional de puestos ofertados para Maestros, Secundaria y otros Cuerpos» en la página oficial."
            )
        }
    }

    /**
     * Analiza el HTML real de https://ceice.gva.es/es/web/rrhh-educacion/resolucion.
     * Localiza exclusivamente el enlace "Listado de adjudicación Maestros - Lista única" (*_lis_mae*.pdf)
     * y rechaza explícitamente Secundaria (lis_sec), difícil cobertura y puestos definitivos.
     */
    fun parseResolucionPageHtml(
        html: String,
        baseUri: String = RESOLUCION_PAGE_URL,
        httpStatus: Int = 200
    ): ScrapeDiscoveryResult {
        val doc = Jsoup.parse(html, baseUri)
        val links = doc.select("a[href]")

        data class ScoredCandidate(val link: DiscoveredPdfLink, val score: Int)
        val candidates = mutableListOf<ScoredCandidate>()

        for (a in links) {
            val absUrl = a.absUrl("href").trim().ifBlank { resolveUrl(baseUri, a.attr("href")) }
            if (absUrl.isBlank()) continue
            if (!absUrl.startsWith("https://", ignoreCase = true)) continue

            val textNormalized = normalize(a.text())
            val urlLower = absUrl.lowercase(Locale.ROOT)

            if (RESOLUCION_FORBIDDEN_TEXT_TERMS.any { textNormalized.contains(it) }) continue
            if (RESOLUCION_FORBIDDEN_URL_TERMS.any { urlLower.contains(it) }) continue

            val looksLikePdf = urlLower.contains(".pdf") || urlLower.contains("/documents/")
            if (!looksLikePdf) continue

            var score = 0
            if (textNormalized.contains("listado de adjudicacion maestros") ||
                textNormalized.contains("llistat d'adjudicacio mestres") ||
                textNormalized.contains("llistat d adjudicacio mestres")
            ) {
                score += 120
            } else if (textNormalized.contains("adjudicacion") &&
                (textNormalized.contains("maestros") || textNormalized.contains("mestres"))
            ) {
                score += 80
            }
            if (textNormalized.contains("lista unica") || textNormalized.contains("llista unica")) score += 30
            if (urlLower.contains("lis_mae")) score += 70

            if (score < 80) continue

            val nearbyDate = extractNearbyDate(a.parent()?.parent()?.text().orEmpty(), a.parent()?.text().orEmpty(), a.text(), absUrl)
            val fileName = absUrl.substringAfterLast("/").substringBefore("?").ifBlank { "lis_mae.pdf" }
            candidates.add(
                ScoredCandidate(
                    DiscoveredPdfLink(
                        url = absUrl,
                        anchorText = a.text().trim(),
                        contextDateIso = nearbyDate,
                        fileName = fileName
                    ),
                    score
                )
            )
        }

        val best = candidates.maxByOrNull { it.score }
        return if (best != null) {
            ScrapeDiscoveryResult.Found(best.link, httpStatus)
        } else {
            ScrapeDiscoveryResult.NotFound(
                httpStatus = httpStatus,
                reason = "No se encontró el enlace «Listado de adjudicación Maestros - Lista única» en la página de resolución."
            )
        }
    }

    fun headCheckPdf(url: String): HeadCheckResult {
        val safeUrl = normalizeHttpsGvaUrl(url)
        if (!safeUrl.startsWith("https://", ignoreCase = true)) {
            return HeadCheckResult(false, errorMessage = "URL insegura (no HTTPS) bloqueada.")
        }
        val req = Request.Builder()
            .url(safeUrl)
            .head()
            .header("User-Agent", USER_AGENT)
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                HeadCheckResult(
                    success = resp.isSuccessful,
                    httpStatus = resp.code,
                    etag = resp.header("ETag"),
                    lastModified = resp.header("Last-Modified"),
                    contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L,
                    contentType = resp.header("Content-Type").orEmpty(),
                    errorMessage = if (resp.isSuccessful) null else "HTTP ${resp.code}"
                )
            }
        } catch (e: Exception) {
            HeadCheckResult(false, errorMessage = e.message ?: "error HEAD")
        }
    }

    fun downloadPdfToTemp(url: String, destFile: File): PdfDownloadResult {
        val safeUrl = normalizeHttpsGvaUrl(url)
        if (!safeUrl.startsWith("https://", ignoreCase = true)) {
            return PdfDownloadResult(false, errorMessage = "URL no HTTPS bloqueada por seguridad.")
        }
        val req = Request.Builder()
            .url(safeUrl)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/pdf,*/*")
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return PdfDownloadResult(
                        success = false,
                        httpStatus = resp.code,
                        errorMessage = "Error descargando el PDF (HTTP ${resp.code})."
                    )
                }
                val body = resp.body ?: return PdfDownloadResult(
                    success = false,
                    httpStatus = resp.code,
                    errorMessage = "La descarga del PDF devolvió un cuerpo vacío."
                )
                destFile.parentFile?.mkdirs()
                body.byteStream().use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                val size = destFile.length()
                // Validate PDF magic header (%PDF)
                val header = ByteArray(4)
                val read = destFile.inputStream().use { it.read(header) }
                val isPdfMagic = read == 4 && String(header, Charsets.US_ASCII) == "%PDF"
                if (!isPdfMagic) {
                    destFile.delete()
                    return PdfDownloadResult(
                        success = false,
                        httpStatus = resp.code,
                        errorMessage = "El archivo descargado no tiene cabecera válida de PDF (%PDF)."
                    )
                }
                PdfDownloadResult(
                    success = true,
                    file = destFile,
                    fileSize = size,
                    httpStatus = resp.code,
                    etag = resp.header("ETag"),
                    lastModified = resp.header("Last-Modified")
                )
            }
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            PdfDownloadResult(false, errorMessage = "Error descargando PDF: ${e.message ?: "error de red"}")
        }
    }

    private fun extractNearbyDate(vararg texts: String): String? {
        for (t in texts) {
            if (t.isBlank()) continue
            MadridTime.parseSpanishDateToIso(t)?.let { return it }
            val yyMmDd = Regex("""(\d{2})(\d{2})(\d{2})_(?:pue_prov|lis_mae)""", RegexOption.IGNORE_CASE).find(t)
            if (yyMmDd != null) {
                val y = 2000 + yyMmDd.groupValues[1].toInt()
                val m = yyMmDd.groupValues[2].toInt()
                val d = yyMmDd.groupValues[3].toInt()
                if (m in 1..12 && d in 1..31) {
                    return String.format(Locale.ROOT, "%04d-%02d-%02d", y, m, d)
                }
            }
        }
        return null
    }

    private fun resolveUrl(base: String, href: String): String {
        return try {
            URI(base).resolve(href.trim()).toString()
        } catch (_: Exception) {
            href.trim()
        }
    }

    private fun normalize(input: String): String {
        return input.lowercase(Locale.ROOT)
            .replace("á", "a").replace("à", "a")
            .replace("é", "e").replace("è", "e")
            .replace("í", "i").replace("ì", "i")
            .replace("ó", "o").replace("ò", "o")
            .replace("ú", "u").replace("ù", "u")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    companion object {
        const val OFFICIAL_PAGE_URL =
            "https://ceice.gva.es/es/web/rrhh-educacion/convocatoria-y-peticion-telematica"
        const val RESOLUCION_PAGE_URL =
            "https://ceice.gva.es/es/web/rrhh-educacion/resolucion"
        const val GITHUB_FEED_BASE_URL =
            "https://raw.githubusercontent.com/tarsan1/Plazas-CV-App/gva-feed"
        const val DEFAULT_SERVER_FEED_URL = "$GITHUB_FEED_BASE_URL/latest.json"
        const val DEFAULT_ARCHIVE_INDEX_URL = "$GITHUB_FEED_BASE_URL/archive/index.json"
        private const val USER_AGENT = "PlazasDocentesCV-Android/1.0 (uso personal no comercial)"

        private val FORBIDDEN_TEXT_TERMS = listOf(
            "definitiv",
            "resultado",
            "adjudicado",
            "participantes",
            "admitidos",
            "excluidos",
            "bolsa",
            "calendario",
            "baremo",
            "resolucion",
            "renuncia"
        )

        private val FORBIDDEN_URL_TERMS = listOf(
            "adj_def",
            "definit",
            "result",
            "particip",
            "adjudicats",
            "lis_sec"
        )

        private val RESOLUCION_FORBIDDEN_TEXT_TERMS = listOf(
            "secundaria",
            "otros cuerpos",
            "altres cossos",
            "dificil",
            "participantes",
            "puestos ofertados",
            "llocs oferits",
            "vacantes ofertadas"
        )

        private val RESOLUCION_FORBIDDEN_URL_TERMS = listOf(
            "lis_sec",
            "sec_",
            "dificil",
            "_par",
            "pue_def",
            "pue_prov"
        )

        fun normalizeHttpsGvaUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            return if (trimmed.startsWith("http://", ignoreCase = true) && trimmed.contains("ceice.gva.es", ignoreCase = true)) {
                val withoutScheme = trimmed.substring(7)
                val hostNormalized = if (withoutScheme.startsWith("www.ceice.gva.es", ignoreCase = true)) {
                    "ceice.gva.es" + withoutScheme.substring("www.ceice.gva.es".length)
                } else {
                    withoutScheme
                }
                "https://$hostNormalized"
            } else {
                trimmed
            }
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
