package com.example.data.network

import android.content.Context
import com.example.data.holidays.MadridTime
import okhttp3.OkHttpClient
import okhttp3.Request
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
        val feedEtag: String? = null
    ) : RemoteFeedResult()
    data class NotFound(val reason: String, val feedEtag: String? = null) : RemoteFeedResult()
    data class Unavailable(val reason: String) : RemoteFeedResult()
}

class GvaScraper(
    private val context: Context? = null,
    private val client: OkHttpClient = defaultClient()
) {

    fun discoverOfficialPdfLink(): ScrapeDiscoveryResult {
        val request = Request.Builder()
            .url(OFFICIAL_PAGE_URL)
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
                parseOfficialPageHtml(html, baseUri = resp.request.url.toString(), httpStatus = status)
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
                feedEtag = feedEtag
            )
        } catch (e: Exception) {
            RemoteFeedResult.Unavailable("JSON del feed inválido: ${e.message ?: "error"}")
        }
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

    fun headCheckPdf(url: String): HeadCheckResult {
        if (!url.startsWith("https://", ignoreCase = true)) {
            return HeadCheckResult(false, errorMessage = "URL insegura (no HTTPS) bloqueada.")
        }
        val req = Request.Builder()
            .url(url)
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
        if (!url.startsWith("https://", ignoreCase = true)) {
            return PdfDownloadResult(false, errorMessage = "URL no HTTPS bloqueada por seguridad.")
        }
        val req = Request.Builder()
            .url(url)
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
            val yyMmDd = Regex("""(\d{2})(\d{2})(\d{2})_pue_prov""", RegexOption.IGNORE_CASE).find(t)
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
        const val DEFAULT_SERVER_FEED_URL =
            "https://raw.githubusercontent.com/tarsan1/Plazas-CV-App/gva-feed/latest.json"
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
            "adjudicats"
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
