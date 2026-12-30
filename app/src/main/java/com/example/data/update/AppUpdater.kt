package com.example.data.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionCode: Int?,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val sha256: String? = null,
    val releasePageUrl: String? = null,
    val sourceLabel: String = ""
) {
    val displayVersion: String
        get() = versionName.trim().removePrefix("v").removePrefix("V").ifBlank {
            versionCode?.toString().orEmpty()
        }
}

sealed interface CheckEndpoint {
    data class GitHubRelease(val repoSlug: String) : CheckEndpoint {
        val apiUrl: String
            get() = "https://api.github.com/repos/$repoSlug/releases/latest"
    }

    data class DirectJson(val url: String) : CheckEndpoint
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult
    data class UpToDate(val checkedVersion: String) : UpdateCheckResult
    data class NotConfigured(val message: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val message: String) : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(
        val info: UpdateInfo,
        val progress: Float?,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState
    data class ReadyToInstall(
        val info: UpdateInfo,
        val apkFile: File,
        val sha256Verified: Boolean
    ) : UpdateUiState
    data class NeedsPermission(
        val info: UpdateInfo,
        val apkFile: File,
        val sha256Verified: Boolean
    ) : UpdateUiState
    data class Error(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}

object AppUpdater {

    const val DEFAULT_UPDATE_SOURCE = "tarsan1/Plazas-CV-App"

    private val repoSlugRegex = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")
    private val versionSegmentRegex = Regex("""\d+""")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun parseGitHubRepoSlug(rawInput: String): String? {
        val trimmed = rawInput.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return null
        if (repoSlugRegex.matches(trimmed)) {
            return trimmed.removeSuffix(".git")
        }
        val normalized = if (trimmed.startsWith("github.com/", ignoreCase = true)) {
            "https://$trimmed"
        } else {
            trimmed
        }
        if (!normalized.startsWith("https://github.com/", ignoreCase = true)) return null
        val path = normalized.substringAfter("github.com/", "")
            .substringBefore("?")
            .substringBefore("#")
            .trim('/')
        val parts = path.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        val candidate = "$owner/$repo"
        return candidate.takeIf { repoSlugRegex.matches(it) }
    }

    fun resolveCheckEndpoint(rawInput: String): CheckEndpoint? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val slug = parseGitHubRepoSlug(trimmed)
        if (slug != null) {
            return CheckEndpoint.GitHubRelease(slug)
        }
        if (trimmed.startsWith("https://", ignoreCase = true)) {
            return CheckEndpoint.DirectJson(trimmed)
        }
        return null
    }

    fun isNewerVersion(
        remoteCode: Int?,
        remoteName: String,
        localCode: Int,
        localName: String
    ): Boolean {
        if (remoteCode != null && remoteCode > 0 && localCode > 0) {
            if (remoteCode != localCode) return remoteCode > localCode
        }
        val remoteParts = extractVersionParts(remoteName)
        val localParts = extractVersionParts(localName)
        if (remoteParts.isNotEmpty() && localParts.isNotEmpty()) {
            val maxLen = maxOf(remoteParts.size, localParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val l = localParts.getOrElse(i) { 0 }
                if (r != l) return r > l
            }
            return false
        }
        return false
    }

    private fun extractVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        return versionSegmentRegex.findAll(cleaned)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
    }

    fun parseGitHubReleaseJson(jsonText: String, repoSlug: String): UpdateInfo? {
        val obj = JSONObject(jsonText)
        if (obj.optBoolean("draft", false)) return null
        val tagName = obj.optString("tag_name", "").trim()
        if (tagName.isEmpty()) return null
        val notes = obj.optString("body", "").trim()
        val htmlUrl = obj.optString("html_url", "").takeIf { it.startsWith("https://") }
        val assets = obj.optJSONArray("assets") ?: return null
        var bestApkUrl: String? = null
        var bestSha256: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "").lowercase(Locale.ROOT)
            val url = asset.optString("browser_download_url", "").trim()
            if (name.endsWith(".apk") && url.startsWith("https://")) {
                bestApkUrl = url
                val digest = asset.optString("digest", "").trim()
                if (digest.startsWith("sha256:", ignoreCase = true)) {
                    bestSha256 = digest.substringAfter(':').trim().lowercase(Locale.ROOT)
                        .takeIf { it.length == 64 }
                }
                break
            }
        }
        val apkUrl = bestApkUrl ?: return null
        val inferredCode = extractExplicitVersionCode(notes)
            ?: if (tagName.matches(Regex("""^[vV]?\d+$"""))) {
                tagName.removePrefix("v").removePrefix("V").toIntOrNull()
            } else null

        return UpdateInfo(
            versionCode = inferredCode,
            versionName = tagName,
            notes = notes.ifBlank { "Nueva versión publicada en GitHub Releases." },
            apkUrl = apkUrl,
            sha256 = bestSha256,
            releasePageUrl = htmlUrl,
            sourceLabel = "GitHub · $repoSlug"
        )
    }

    fun parseVersionManifestJson(jsonText: String): UpdateInfo? {
        val obj = JSONObject(jsonText)
        val versionName = obj.optString("versionName", "").trim()
        val versionCode = if (obj.has("versionCode") && !obj.isNull("versionCode")) {
            obj.optInt("versionCode", -1).takeIf { it > 0 }
        } else null
        val apkUrl = obj.optString("apkUrl", "").trim()
        if (!apkUrl.startsWith("https://")) return null
        if (versionName.isEmpty() && versionCode == null) return null
        val notes = obj.optString("notes", "").trim()
        val sha256 = obj.optString("sha256", "").trim().lowercase(Locale.ROOT)
            .takeIf { it.length == 64 }
        val pageUrl = obj.optString("releasePageUrl", "").trim()
            .takeIf { it.startsWith("https://") }
        return UpdateInfo(
            versionCode = versionCode,
            versionName = versionName.ifBlank { "v$versionCode" },
            notes = notes.ifBlank { "Hay una nueva versión disponible para instalar." },
            apkUrl = apkUrl,
            sha256 = sha256,
            releasePageUrl = pageUrl,
            sourceLabel = "Servidor HTTPS"
        )
    }

    private fun extractExplicitVersionCode(notes: String): Int? {
        val m = Regex("""(?i)versionCode\s*[:=]\s*(\d+)""").find(notes)
        return m?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun extractLatestTagFromWebResponse(body: String, finalUrl: String?): String? {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            val fromJson = runCatching {
                JSONObject(trimmed).optString("tag_name", "").trim()
            }.getOrNull()
            if (!fromJson.isNullOrBlank()) return fromJson
        }
        val fromUrl = finalUrl?.let { url ->
            Regex("""/releases/tag/([^/?#<>\s]+)""").find(url)?.groupValues?.getOrNull(1)
        }?.trim()
        if (!fromUrl.isNullOrBlank()) return fromUrl

        val fromHtml = Regex("""/releases/(?:tag|expanded_assets)/([^"'?#<>\s]+)""")
            .find(body)?.groupValues?.getOrNull(1)?.trim()
        return fromHtml?.takeIf { it.isNotBlank() }
    }

    fun extractApkUrlFromExpandedAssetsHtml(html: String): String? {
        val absMatch = Regex("""https://github\.com/[^"'\s<>]+/releases/download/[^"'\s<>]+\.apk""", RegexOption.IGNORE_CASE)
            .find(html)?.value
        if (!absMatch.isNullOrBlank()) return absMatch

        val relMatch = Regex("""href=["'](/[^"'\s<>]+/releases/download/[^"'\s<>]+\.apk)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
        return relMatch?.let { "https://github.com$it" }
    }

    private fun fetchViaGitHubWebFallback(repoSlug: String): UpdateInfo? {
        val latestUrl = "https://github.com/$repoSlug/releases/latest"
        var detectedTag: String? = null
        for (acceptHeader in listOf("application/json", "text/html")) {
            val req = Request.Builder()
                .url(latestUrl)
                .header("User-Agent", "PlazasDocentesCV-Android")
                .header("Accept", acceptHeader)
                .build()
            val candidate = runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    extractLatestTagFromWebResponse(body, resp.request.url.toString())
                }
            }.getOrNull()
            if (!candidate.isNullOrBlank()) {
                detectedTag = candidate
                break
            }
        }
        val tag = detectedTag ?: return null
        val releasePage = "https://github.com/$repoSlug/releases/tag/$tag"

        // 1) Intentar leer version.json adjunto a la Release (contiene versionCode, sha256 y notas exactas)
        val manifestUrl = "https://github.com/$repoSlug/releases/download/$tag/version.json"
        val manifestReq = Request.Builder()
            .url(manifestUrl)
            .header("User-Agent", "PlazasDocentesCV-Android")
            .build()
        val fromManifest = runCatching {
            client.newCall(manifestReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val jsonText = resp.body?.string().orEmpty()
                parseVersionManifestJson(jsonText)?.copy(
                    releasePageUrl = releasePage,
                    sourceLabel = "GitHub · $repoSlug"
                )
            }
        }.getOrNull()
        if (fromManifest != null) return fromManifest

        // 2) Respaldo: inspeccionar los adjuntos públicos de la Release en GitHub
        val expandedReq = Request.Builder()
            .url("https://github.com/$repoSlug/releases/expanded_assets/$tag")
            .header("User-Agent", "PlazasDocentesCV-Android")
            .build()
        val apkUrl = runCatching {
            client.newCall(expandedReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                extractApkUrlFromExpandedAssetsHtml(resp.body?.string().orEmpty())
            }
        }.getOrNull() ?: return null

        val inferredCode = if (tag.matches(Regex("""^[vV]?\d+$"""))) {
            tag.removePrefix("v").removePrefix("V").toIntOrNull()
        } else null

        return UpdateInfo(
            versionCode = inferredCode,
            versionName = tag,
            notes = "Hay una nueva versión publicada en GitHub Releases.",
            apkUrl = apkUrl,
            sha256 = null,
            releasePageUrl = releasePage,
            sourceLabel = "GitHub · $repoSlug"
        )
    }

    suspend fun checkForUpdate(
        sourceInput: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (sourceInput.isBlank()) {
            return@withContext UpdateCheckResult.NotConfigured(
                "Configura tu repositorio de GitHub (usuario/repo) o una URL HTTPS version.json en Ajustes."
            )
        }
        val endpoint = resolveCheckEndpoint(sourceInput)
            ?: return@withContext UpdateCheckResult.Error(
                "Origen no válido. Usa «usuario/repo» de GitHub o un enlace HTTPS a version.json."
            )

        val requestUrl = when (endpoint) {
            is CheckEndpoint.GitHubRelease -> endpoint.apiUrl
            is CheckEndpoint.DirectJson -> endpoint.url
        }

        val reqBuilder = Request.Builder()
            .url(requestUrl)
            .header("User-Agent", "PlazasDocentesCV-Android")
        if (endpoint is CheckEndpoint.GitHubRelease) {
            reqBuilder.header("Accept", "application/vnd.github+json")
        }

        var apiError: String? = null
        var info: UpdateInfo? = null

        try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    apiError = if (endpoint is CheckEndpoint.GitHubRelease && resp.code == 404) {
                        "No se encontró ninguna Release publicada en ${endpoint.repoSlug}."
                    } else {
                        "El servidor respondió con código HTTP ${resp.code}."
                    }
                } else {
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) {
                        apiError = "La respuesta de actualización está vacía."
                    } else {
                        info = when (endpoint) {
                            is CheckEndpoint.GitHubRelease -> parseGitHubReleaseJson(body, endpoint.repoSlug)
                            is CheckEndpoint.DirectJson -> parseVersionManifestJson(body)
                        }
                        if (info == null) {
                            apiError = when (endpoint) {
                                is CheckEndpoint.GitHubRelease ->
                                    "La última Release no contiene ningún archivo .apk con enlace HTTPS."
                                is CheckEndpoint.DirectJson ->
                                    "El archivo JSON no tiene versión o enlace apkUrl HTTPS válido."
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            apiError = "No se pudo comprobar si hay actualizaciones: ${e.localizedMessage ?: "error de red"}"
        }

        if (info == null && endpoint is CheckEndpoint.GitHubRelease) {
            info = fetchViaGitHubWebFallback(endpoint.repoSlug)
        }

        val resolvedInfo = info
            ?: return@withContext UpdateCheckResult.Error(
                apiError ?: "No se pudo obtener la información de la última versión."
            )

        if (isNewerVersion(resolvedInfo.versionCode, resolvedInfo.versionName, currentVersionCode, currentVersionName)) {
            UpdateCheckResult.UpdateAvailable(resolvedInfo)
        } else {
            UpdateCheckResult.UpToDate(resolvedInfo.displayVersion)
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<Pair<File, Boolean>> = withContext(Dispatchers.IO) {
        if (!info.apkUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("Solo se permiten descargas HTTPS."))
        }
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val partFile = File(updatesDir, "plazas-docentes-update.apk.part")
        val finalFile = File(updatesDir, "plazas-docentes-update.apk")

        try {
            val req = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", "PlazasDocentesCV-Android")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Error descargando APK (HTTP ${resp.code})."))
                }
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Respuesta vacía."))
                val totalBytes = body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastEmit = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 120L || (totalBytes > 0 && downloaded >= totalBytes)) {
                                lastEmit = now
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded < 10_000L) {
                    partFile.delete()
                    return@withContext Result.failure(IllegalStateException("El archivo descargado no parece un APK válido."))
                }

                val computedSha = digest.digest().joinToString("") { "%02x".format(it) }
                val expectedSha = info.sha256?.lowercase(Locale.ROOT)
                val shaVerified = if (!expectedSha.isNullOrBlank()) {
                    if (computedSha != expectedSha) {
                        partFile.delete()
                        return@withContext Result.failure(
                            SecurityException("La verificación SHA-256 no coincide. Descarga descartada por seguridad.")
                        )
                    }
                    true
                } else {
                    false
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                Result.success(finalFile to shaVerified)
            }
        } catch (e: Exception) {
            partFile.delete()
            Result.failure(e)
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.forLanguageTag("es-ES"), "%.1f MB", mb)
    }
}
