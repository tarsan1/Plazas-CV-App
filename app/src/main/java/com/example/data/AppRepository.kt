package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.example.data.backup.BackupManager
import com.example.data.cloud.ConvocatoriaCloudDoc
import com.example.data.db.AppDatabase
import com.example.data.db.CentroEntity
import com.example.data.db.CheckLogEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.EspecialidadEquivalenciaEntity
import com.example.data.db.FestivoEntity
import com.example.data.db.PlazaConCentro
import com.example.data.db.PlazaEntity
import com.example.data.db.SpecialtyDefaults
import com.example.data.geo.CentrosCatalogSync
import com.example.data.geo.GeoSyncResult
import com.example.data.holidays.HolidayManager
import com.example.data.holidays.MadridTime
import com.example.data.model.StorageUsageSummary
import com.example.data.network.GvaScraper
import com.example.data.network.RemoteFeedResult
import com.example.data.network.ScrapeDiscoveryResult
import com.example.data.notifications.NotificationHelper
import com.example.data.pdf.ExtractedPlaza
import com.example.data.pdf.GvaPdfExtractor
import com.example.data.pdf.PdfExtractionResult
import com.example.data.prefs.PreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

sealed class SyncCheckOutcome {
    data class NewPublication(val convocatoria: ConvocatoriaEntity, val addedPlazas: Int) : SyncCheckOutcome()
    data class UpdatedPublication(val convocatoria: ConvocatoriaEntity, val added: Int, val modified: Int, val removed: Int) : SyncCheckOutcome()
    data class NoChanges(val message: String) : SyncCheckOutcome()
    data class Skipped(val reason: String) : SyncCheckOutcome()
    data class Error(val message: String) : SyncCheckOutcome()
}

class AppRepository(
    private val context: Context,
    val database: AppDatabase,
    val prefs: PreferencesRepository,
    val holidayManager: HolidayManager,
    val scraper: GvaScraper,
    val pdfExtractor: GvaPdfExtractor,
    val geoSync: CentrosCatalogSync,
    val notificationHelper: NotificationHelper,
    val backupManager: BackupManager
) {
    private val pdfArchiveDir: File
        get() = File(context.filesDir, "pdfs").apply { mkdirs() }

    private var consecutiveErrors = 0

    suspend fun checkOfficialWebsite(
        trigger: String,
        bypassSchedule: Boolean = false
    ): SyncCheckOutcome = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val settings = prefs.getCurrent()

        if (!bypassSchedule) {
            val msg = "La comprobación automática cada 30 min se realiza únicamente en servidores externos (GitHub Actions), sin usar tus datos móviles ni tu Wi-Fi."
            logCheck(trigger, "SOLO_SERVIDOR_EXTERNO", null, null, msg, start)
            return@withContext SyncCheckOutcome.Skipped(msg)
        }

        if (!isNetworkAvailable(settings.wifiOnly)) {
            val msg = if (settings.wifiOnly) "Esperando conexión Wi-Fi (opción activada)." else "Sin conexión a Internet."
            logCheck(trigger, "SIN_RED", null, null, msg, start)
            return@withContext SyncCheckOutcome.Skipped(msg)
        }

        var discoveredFromFeed: RemoteFeedResult.Found? = null
        if (settings.useServerFeed) {
            when (val feed = scraper.checkRemoteFeed(previousEtag = settings.serverFeedEtag)) {
                is RemoteFeedResult.NotModified -> {
                    logCheck(trigger, "SIN_CAMBIOS_SERVIDOR", 304, null, "Sin novedades en el servidor (HTTP 304).", start)
                    return@withContext SyncCheckOutcome.NoChanges("Sin publicaciones nuevas (comprobado en servidor).")
                }
                is RemoteFeedResult.NotFound -> {
                    feed.feedEtag?.let { et -> prefs.update { it.copy(serverFeedEtag = et) } }
                    logCheck(trigger, "SIN_CAMBIOS_SERVIDOR", 200, null, feed.reason, start)
                    return@withContext SyncCheckOutcome.NoChanges(feed.reason)
                }
                is RemoteFeedResult.Found -> {
                    discoveredFromFeed = feed
                }
                is RemoteFeedResult.Unavailable -> {
                    // Only reached on an explicit manual tap ("Comprobar ahora") if the server feed isn't live yet.
                }
            }
        }

        val discovery: ScrapeDiscoveryResult = if (discoveredFromFeed != null) {
            ScrapeDiscoveryResult.Found(discoveredFromFeed.link, 200)
        } else {
            scraper.discoverOfficialPdfLink()
        }

        when (discovery) {
            is ScrapeDiscoveryResult.NotFound -> {
                logCheck(trigger, "ENLACE_NO_ENCONTRADO", discovery.httpStatus, null, discovery.reason, start)
                return@withContext SyncCheckOutcome.NoChanges(discovery.reason)
            }
            is ScrapeDiscoveryResult.Error -> {
                consecutiveErrors++
                logCheck(trigger, "ERROR", discovery.httpStatus, null, discovery.message, start)
                if (consecutiveErrors >= 3 && settings.notifyOnErrors) {
                    notificationHelper.notifyPersistentError(discovery.message)
                }
                return@withContext SyncCheckOutcome.Error(discovery.message)
            }
            is ScrapeDiscoveryResult.Found -> {
                consecutiveErrors = 0
                val link = discovery.link
                val headEtag: String?
                val headLastMod: String?
                val headLen: Long
                if (discoveredFromFeed != null) {
                    headEtag = discoveredFromFeed.etag
                    headLastMod = discoveredFromFeed.lastModified
                    headLen = discoveredFromFeed.contentLength
                } else {
                    val head = scraper.headCheckPdf(link.url)
                    headEtag = head.etag
                    headLastMod = head.lastModified
                    headLen = head.contentLength
                }
                val latest = database.convocatoriaDao().getLatestActive()

                if (latest != null && latest.pdfUrl == link.url) {
                    val sameEtag = !headEtag.isNullOrBlank() && headEtag == latest.etag
                    val sameLastMod = !headLastMod.isNullOrBlank() && headLastMod == latest.lastModifiedHeader
                    val sameLen = headLen > 0 && headLen == latest.pdfFileSize
                    if (sameEtag || (sameLastMod && sameLen)) {
                        discoveredFromFeed?.feedEtag?.let { et -> prefs.update { it.copy(serverFeedEtag = et) } }
                        val code = if (discoveredFromFeed != null) "SIN_CAMBIOS_SERVIDOR" else "SIN_CAMBIOS"
                        logCheck(trigger, code, discovery.httpStatus, link.url, "Sin cambios respecto a ${MadridTime.formatDisplayDate(latest.fechaAdjudicacion)}.", start)
                        return@withContext SyncCheckOutcome.NoChanges("Sin publicaciones nuevas (última: ${MadridTime.formatDisplayDate(latest.fechaAdjudicacion)}).")
                    }
                }

                val tempFile = File(context.cacheDir, "download_${System.currentTimeMillis()}.pdf")
                val dl = scraper.downloadPdfToTemp(link.url, tempFile)
                if (!dl.success || dl.file == null) {
                    val err = dl.errorMessage ?: "Fallo al descargar el PDF."
                    logCheck(trigger, "ERROR", dl.httpStatus, link.url, err, start)
                    return@withContext SyncCheckOutcome.Error(err)
                }

                val sha = GvaPdfExtractor.sha256(dl.file)
                val existingBySha = database.convocatoriaDao().getBySha256(sha)
                if (existingBySha != null) {
                    dl.file.delete()
                    discoveredFromFeed?.feedEtag?.let { et -> prefs.update { it.copy(serverFeedEtag = et) } }
                    val msg = "PDF ya archivado (${MadridTime.formatDisplayDate(existingBySha.fechaAdjudicacion)})."
                    logCheck(trigger, "SIN_CAMBIOS", dl.httpStatus, link.url, msg, start)
                    return@withContext SyncCheckOutcome.NoChanges(msg)
                }

                val outcome = ingestLocalPdfFile(
                    sourceFile = dl.file,
                    sourceType = if (trigger == "MANUAL") "WEB_MANUAL" else "WEB_AUTO",
                    pdfUrl = link.url,
                    etag = dl.etag ?: headEtag,
                    lastModified = dl.lastModified ?: headLastMod,
                    trigger = trigger,
                    startMillis = start,
                    httpStatus = dl.httpStatus
                )
                discoveredFromFeed?.feedEtag?.let { et -> prefs.update { it.copy(serverFeedEtag = et) } }
                dl.file.delete()
                outcome
            }
        }
    }

    suspend fun ingestFromCloudFirestore(
        doc: ConvocatoriaCloudDoc,
        plazas: List<ExtractedPlaza>
    ): Boolean = withContext(Dispatchers.IO) {
        if (doc.sha256.isBlank()) return@withContext false
        if (database.convocatoriaDao().getBySha256(doc.sha256) != null) return@withContext false
        val filtered = plazas.filter { it.especialidadCodigo in SpecialtyDefaults.ALLOWED_CODES }
        val outcome = ingestExtractedData(
            fechaAdjudicacion = doc.fechaAdjudicacion,
            fechaDocumento = doc.fechaDocumento,
            titulo = doc.titulo,
            sha256 = doc.sha256,
            pageCount = doc.pageCount,
            totalRowsDetected = doc.totalRowsInPdf,
            targetPlazas = filtered,
            savedLocalPath = "",
            savedFileSize = 0L,
            sourceType = "FIRESTORE_SYNC",
            pdfUrl = doc.pdfUrl.orEmpty(),
            etag = doc.etag,
            lastModified = doc.lastModifiedHeader,
            trigger = "FIRESTORE_RESTORE",
            startMillis = System.currentTimeMillis(),
            httpStatus = 200,
            notifyUser = false
        )
        outcome is SyncCheckOutcome.NewPublication || outcome is SyncCheckOutcome.UpdatedPublication
    }

    suspend fun importPdfFromUri(uri: Uri): SyncCheckOutcome = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val tempFile = File(context.cacheDir, "import_${System.currentTimeMillis()}.pdf")
        return@withContext try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext SyncCheckOutcome.Error("No se pudo abrir el archivo PDF seleccionado.")

            val sha = GvaPdfExtractor.sha256(tempFile)
            val existing = database.convocatoriaDao().getBySha256(sha)
            if (existing != null) {
                tempFile.delete()
                return@withContext SyncCheckOutcome.NoChanges(
                    "Este PDF ya estaba importado (${MadridTime.formatDisplayDate(existing.fechaAdjudicacion)})."
                )
            }

            val outcome = ingestLocalPdfFile(
                sourceFile = tempFile,
                sourceType = "IMPORT_LOCAL",
                pdfUrl = "",
                etag = null,
                lastModified = null,
                trigger = "IMPORT",
                startMillis = start,
                httpStatus = null
            )
            tempFile.delete()
            outcome
        } catch (e: Exception) {
            tempFile.delete()
            SyncCheckOutcome.Error("Error importando PDF: ${e.message ?: "error desconocido"}")
        }
    }

    private suspend fun ingestLocalPdfFile(
        sourceFile: File,
        sourceType: String,
        pdfUrl: String,
        etag: String?,
        lastModified: String?,
        trigger: String,
        startMillis: Long,
        httpStatus: Int?
    ): SyncCheckOutcome {
        val equivalences = database.especialidadDao().getAll()
        val result = pdfExtractor.extractFromFile(sourceFile, equivalences)
        if (result is PdfExtractionResult.Failure) {
            logCheck(trigger, "ERROR", httpStatus, pdfUrl.ifBlank { null }, result.message, startMillis)
            return SyncCheckOutcome.Error(result.message)
        }
        val ok = result as PdfExtractionResult.Success
        val pagesWithMatches = ok.targetPlazas.map { it.pdfPage }.filter { it >= 1 }.distinct().sorted()
        val archiveFile = File(pdfArchiveDir, "${ok.fechaAdjudicacion}_${ok.sha256.take(10)}.pdf")
        val trimmedPageCount = if (pagesWithMatches.isNotEmpty()) {
            try {
                GvaPdfExtractor.saveTrimmedPdf(sourceFile, archiveFile, pagesWithMatches)
            } catch (_: Exception) {
                // Safe fallback: if PDFBox fails to rewrite, keep nothing rather than bloating silently
                archiveFile.delete()
                0
            }
        } else {
            archiveFile.delete()
            0
        }
        val savedLocalPath = if (trimmedPageCount > 0 && archiveFile.exists()) archiveFile.absolutePath else ""
        val savedFileSize = if (trimmedPageCount > 0 && archiveFile.exists()) archiveFile.length() else 0L

        val outcome = ingestExtractedData(
            fechaAdjudicacion = ok.fechaAdjudicacion,
            fechaDocumento = ok.fechaDocumento,
            titulo = ok.titulo,
            sha256 = ok.sha256,
            pageCount = trimmedPageCount,
            totalRowsDetected = ok.totalRowsDetected,
            targetPlazas = ok.targetPlazas,
            savedLocalPath = savedLocalPath,
            savedFileSize = savedFileSize,
            sourceType = sourceType,
            pdfUrl = pdfUrl,
            etag = etag,
            lastModified = lastModified,
            trigger = trigger,
            startMillis = startMillis,
            httpStatus = httpStatus,
            notifyUser = sourceType != "IMPORT_LOCAL"
        )
        if (prefs.getCurrent().keepOnlyLatestLocalPdf) {
            pruneOldLocalPdfs(keepLatest = 1)
        }
        return outcome
    }

    private suspend fun ingestExtractedData(
        fechaAdjudicacion: String,
        fechaDocumento: String,
        titulo: String,
        sha256: String,
        pageCount: Int,
        totalRowsDetected: Int,
        targetPlazas: List<ExtractedPlaza>,
        savedLocalPath: String,
        savedFileSize: Long,
        sourceType: String,
        pdfUrl: String,
        etag: String?,
        lastModified: String?,
        trigger: String,
        startMillis: Long,
        httpStatus: Int?,
        notifyUser: Boolean
    ): SyncCheckOutcome {
        val strictPlazas = targetPlazas.filter {
            it.especialidadCodigo in SpecialtyDefaults.ALLOWED_CODES
        }
        val previousVersions = database.convocatoriaDao().getByFecha(fechaAdjudicacion)
        val versionNumber = (previousVersions.maxOfOrNull { it.versionNumber } ?: 0) + 1
        val isUpdateVersion = previousVersions.isNotEmpty()
        val previousPlazas = if (isUpdateVersion) {
            val prevActive = previousVersions.firstOrNull { it.isActiveVersion } ?: previousVersions.first()
            database.plazaDao().getByConvocatoria(prevActive.id)
        } else emptyList()

        val prevByLloc = previousPlazas.associateBy { "${it.especialidadCodigo}|${it.centroCodigo}|${it.lloc}" }
        val newKeys = strictPlazas.map { "${it.especialidadCodigo}|${it.centroCodigo}|${it.lloc}" }.toSet()

        var addedCount = 0
        var modifiedCount = 0
        val removedCount = if (isUpdateVersion) prevByLloc.keys.count { it !in newKeys } else 0

        val convEntity = ConvocatoriaEntity(
            fechaAdjudicacion = fechaAdjudicacion,
            fechaDocumento = fechaDocumento,
            titulo = titulo,
            pdfUrl = pdfUrl,
            pdfSha256 = sha256,
            pdfLocalPath = savedLocalPath,
            pdfFileSize = savedFileSize,
            pdfPageCount = pageCount,
            versionNumber = versionNumber,
            isActiveVersion = true,
            source = sourceType,
            detectedAtMillis = startMillis,
            processedAtMillis = System.currentTimeMillis(),
            estado = "PROCESADO",
            totalRowsInPdf = totalRowsDetected,
            matchingRowsExtracted = strictPlazas.size,
            etag = etag,
            lastModifiedHeader = lastModified
        )

        val convId = database.convocatoriaDao().insert(convEntity)
        if (isUpdateVersion) {
            database.convocatoriaDao().markOldVersionsInactive(fechaAdjudicacion, convId)
            previousVersions.forEach { database.plazaDao().hideByConvocatoria(it.id) }
        }

        // Insert missing centros cleanly (preserve existing geo data)
        val newCentros = strictPlazas
            .filter { it.centroCodigo.isNotBlank() }
            .distinctBy { it.centroCodigo }
            .map { p ->
                CentroEntity(
                    codigo = p.centroCodigo,
                    nombre = p.centroNombre,
                    localidad = p.localidad,
                    pedania = p.pedania,
                    provincia = p.provincia
                )
            }
        if (newCentros.isNotEmpty()) {
            database.centroDao().insertIgnore(newCentros)
        }

        val plazaEntities = strictPlazas.map { p ->
            val cmpKey = "${p.especialidadCodigo}|${p.centroCodigo}|${p.lloc}"
            val prev = prevByLloc[cmpKey]
            val diffStatus = when {
                !isUpdateVersion -> "NORMAL"
                prev == null -> {
                    addedCount++
                    "NUEVA"
                }
                prev.horas != p.horas || prev.reqLing != p.reqLing || prev.tipoPlaza != p.tipoPlaza || prev.itinerante != p.itinerante -> {
                    modifiedCount++
                    "MODIFICADA"
                }
                else -> "NORMAL"
            }

            PlazaEntity(
                convocatoriaId = convId,
                dedupKey = p.dedupKey,
                especialidadGrupo = p.especialidadGrupo,
                especialidadCodigo = p.especialidadCodigo,
                especialidadNombre = p.especialidadNombre,
                cuerpo = p.cuerpo,
                provincia = p.provincia,
                localidad = p.localidad,
                pedania = p.pedania,
                centroCodigo = p.centroCodigo,
                centroNombre = p.centroNombre,
                lloc = p.lloc,
                horasRaw = p.horasRaw,
                horas = p.horas,
                horasInferidaCompleta = p.horasInferidaCompleta,
                reqLing = p.reqLing,
                itinerante = p.itinerante,
                itineranteDetalleJson = p.itineranteJson(),
                observaciones = p.observaciones,
                tipoPlaza = p.tipoPlaza,
                esSustitucionConfirmada = p.esSustitucionConfirmada,
                pdfPage = p.pdfPage,
                pdfRowNumber = p.pdfRowNumber,
                fechaAdjudicacion = p.fechaAdjudicacion,
                diffStatus = diffStatus,
                isVisible = true
            )
        }

        if (plazaEntities.isNotEmpty()) {
            plazaEntities.chunked(300).forEach { database.plazaDao().insertAll(it) }
        }

        val savedConv = convEntity.copy(
            id = convId,
            addedCount = if (isUpdateVersion) addedCount else plazaEntities.size,
            modifiedCount = modifiedCount,
            removedCount = removedCount
        )
        database.convocatoriaDao().update(savedConv)

        // Assign València barrios if GeoJSON cache already exists
        if (sourceType != "GITHUB_ARCHIVE" && sourceType != "FIRESTORE_SYNC") {
            geoSync.assignBarriosFromCacheIfAvailable()
        }

        // Stop further automatic checks for today once a new web document is published
        if (sourceType == "WEB_AUTO" || sourceType == "WEB_MANUAL") {
            val todayIso = MadridTime.todayIso()
            prefs.update { it.copy(lastPublishedDateIso = todayIso) }
        }

        // Notify if matching specialties exist
        val settings = prefs.getCurrent()
        val countsByGroup = strictPlazas.groupingBy { it.especialidadGrupo }.eachCount()
        if (notifyUser && (!isUpdateVersion || settings.notifyOnUpdatedVersion)) {
            notificationHelper.notifyNewPlazasIfNotSent(
                convocatoriaId = convId,
                pdfSha256 = sha256,
                fechaAdjudicacion = fechaAdjudicacion,
                specialtyCounts = countsByGroup,
                notifiedSpecialties = settings.notifiedSpecialties,
                isUpdateVersion = isUpdateVersion,
                silent = settings.silentMode
            )
        }

        val logKind = if (isUpdateVersion) "ACTUALIZACION_PDF" else "NUEVA_PUBLICACION"
        val logMsg = if (isUpdateVersion) {
            "Versión v$versionNumber (${MadridTime.formatDisplayDate(fechaAdjudicacion)}): +$addedCount nuevas, $modifiedCount modificadas, $removedCount retiradas."
        } else {
            "Guardadas ${plazaEntities.size} plazas de $totalRowsDetected filas (${MadridTime.formatDisplayDate(fechaAdjudicacion)})."
        }
        logCheck(trigger, logKind, httpStatus, pdfUrl.ifBlank { null }, logMsg, startMillis)

        return if (isUpdateVersion) {
            SyncCheckOutcome.UpdatedPublication(savedConv, addedCount, modifiedCount, removedCount)
        } else {
            SyncCheckOutcome.NewPublication(savedConv, plazaEntities.size)
        }
    }

    suspend fun reprocessConvocatoriaFromLocalPdf(convocatoriaId: Long): SyncCheckOutcome = withContext(Dispatchers.IO) {
        val conv = database.convocatoriaDao().getById(convocatoriaId)
            ?: return@withContext SyncCheckOutcome.Error("Convocatoria no encontrada.")
        val file = File(conv.pdfLocalPath)
        if (!file.exists()) {
            return@withContext SyncCheckOutcome.Error("El archivo PDF archivado no existe en el dispositivo.")
        }
        val equivalences = database.especialidadDao().getAll()
        val result = pdfExtractor.extractFromFile(file, equivalences)
        if (result is PdfExtractionResult.Failure) {
            return@withContext SyncCheckOutcome.Error(result.message)
        }
        val ok = result as PdfExtractionResult.Success
        val pagesToKeep = ok.targetPlazas.map { it.pdfPage }.filter { it >= 1 }.distinct().sorted()
        var finalPath = conv.pdfLocalPath
        var finalSize = conv.pdfFileSize
        var finalPageCount = conv.pdfPageCount
        if (pagesToKeep.isNotEmpty() && pagesToKeep.size < ok.pageCount) {
            val tmpTrimmed = File(pdfArchiveDir, "trim_${System.currentTimeMillis()}.pdf")
            val kept = try {
                GvaPdfExtractor.saveTrimmedPdf(file, tmpTrimmed, pagesToKeep)
            } catch (_: Exception) {
                tmpTrimmed.delete()
                0
            }
            if (kept > 0 && tmpTrimmed.exists()) {
                tmpTrimmed.copyTo(file, overwrite = true)
                tmpTrimmed.delete()
                finalPath = file.absolutePath
                finalSize = file.length()
                finalPageCount = kept
            }
        }
        database.plazaDao().deleteByConvocatoria(conv.id)
        val entities = ok.targetPlazas.map { p ->
            PlazaEntity(
                convocatoriaId = conv.id,
                dedupKey = p.dedupKey,
                especialidadGrupo = p.especialidadGrupo,
                especialidadCodigo = p.especialidadCodigo,
                especialidadNombre = p.especialidadNombre,
                cuerpo = p.cuerpo,
                provincia = p.provincia,
                localidad = p.localidad,
                pedania = p.pedania,
                centroCodigo = p.centroCodigo,
                centroNombre = p.centroNombre,
                lloc = p.lloc,
                horasRaw = p.horasRaw,
                horas = p.horas,
                horasInferidaCompleta = p.horasInferidaCompleta,
                reqLing = p.reqLing,
                itinerante = p.itinerante,
                itineranteDetalleJson = p.itineranteJson(),
                observaciones = p.observaciones,
                tipoPlaza = p.tipoPlaza,
                esSustitucionConfirmada = p.esSustitucionConfirmada,
                pdfPage = p.pdfPage,
                pdfRowNumber = p.pdfRowNumber,
                fechaAdjudicacion = p.fechaAdjudicacion
            )
        }
        if (entities.isNotEmpty()) {
            entities.chunked(300).forEach { database.plazaDao().insertAll(it) }
        }
        val updated = conv.copy(
            pdfLocalPath = finalPath,
            pdfFileSize = finalSize,
            pdfPageCount = finalPageCount,
            totalRowsInPdf = maxOf(conv.totalRowsInPdf, ok.totalRowsDetected),
            matchingRowsExtracted = entities.size,
            processedAtMillis = System.currentTimeMillis()
        )
        database.convocatoriaDao().update(updated)
        SyncCheckOutcome.NewPublication(updated, entities.size)
    }

    suspend fun syncGeoCatalogs(
        onProgress: ((String) -> Unit)? = null
    ): Pair<GeoSyncResult, GeoSyncResult> = withContext(Dispatchers.IO) {
        onProgress?.invoke("Descargando barrios de València…")
        val barriosRes = geoSync.syncValenciaBarriosGeoJson()
        val centrosRes = geoSync.syncGvaCentrosCatalog(onProgress)
        centrosRes to barriosRes
    }

    suspend fun updateCentroManualGeo(
        codigo: String,
        lat: Double?,
        lon: Double?,
        barrio: String?,
        distrito: String?
    ) = withContext(Dispatchers.IO) {
        val current = database.centroDao().getByCodigo(codigo) ?: return@withContext
        database.centroDao().upsert(
            current.copy(
                latitud = lat ?: current.latitud,
                longitud = lon ?: current.longitud,
                geoSource = if (lat != null && lon != null) "MANUAL" else current.geoSource,
                geoLockedByUser = if (lat != null && lon != null) true else current.geoLockedByUser,
                barrioValencia = barrio?.trim()?.ifBlank { null },
                distritoValencia = distrito?.trim()?.ifBlank { null },
                barrioSource = if (!barrio.isNullOrBlank()) "MANUAL" else current.barrioSource,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateEspecialidad(item: EspecialidadEquivalenciaEntity) = withContext(Dispatchers.IO) {
        database.especialidadDao().upsertAll(listOf(item))
    }

    suspend fun upsertFestivo(item: FestivoEntity) = withContext(Dispatchers.IO) {
        database.festivoDao().upsert(item)
    }

    suspend fun deleteFestivo(fecha: String) = withContext(Dispatchers.IO) {
        database.festivoDao().deleteByFecha(fecha)
    }

    suspend fun exportCsvToCache(items: List<PlazaConCentro>): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "plazas_docentes_cv_${MadridTime.todayIso()}.csv")
        file.writeText(backupManager.exportCsv(items), Charsets.UTF_8)
        file
    }

    suspend fun exportBackupJsonToCache(): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "backup_plazas_cv_${MadridTime.todayIso()}.json")
        file.writeText(backupManager.exportBackupJson(), Charsets.UTF_8)
        file
    }

    suspend fun getStorageUsage(): StorageUsageSummary = withContext(Dispatchers.IO) {
        val pdfFiles = pdfArchiveDir.listFiles()?.filter { it.isFile }.orEmpty()
        val pdfBytes = pdfFiles.sumOf { it.length() }
        val osmCacheSize = folderSizeBytes(File(context.cacheDir, "osmdroid")) +
            folderSizeBytes(File(context.filesDir, "osmdroid"))
        val tempFilesBytes = folderSizeBytes(File(context.cacheDir, "exports")) +
            folderSizeBytes(File(context.cacheDir, "updates")) +
            context.cacheDir.listFiles()
                ?.filter { it.isFile && (it.name.startsWith("download_") || it.name.startsWith("import_")) }
                ?.sumOf { it.length() }.orZero()
        StorageUsageSummary(
            localPdfCount = pdfFiles.size,
            localPdfBytes = pdfBytes,
            mapCacheBytes = osmCacheSize,
            tempCacheBytes = tempFilesBytes
        )
    }

    suspend fun pruneOldLocalPdfs(keepLatest: Int = 1): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val allConvs = database.convocatoriaDao().getAll()
        var removedCount = 0
        var freedBytes = 0L
        val keptPaths = mutableSetOf<String>()

        var keptSoFar = 0
        for (conv in allConvs) {
            val path = conv.pdfLocalPath.trim()
            if (path.isEmpty()) continue
            val file = File(path)
            if (!file.exists()) {
                database.convocatoriaDao().update(conv.copy(pdfLocalPath = "", pdfFileSize = 0L))
                continue
            }
            if (keptSoFar < keepLatest) {
                keptSoFar++
                keptPaths.add(file.absolutePath)
            } else {
                val size = file.length()
                if (file.delete()) {
                    removedCount++
                    freedBytes += size
                }
                database.convocatoriaDao().update(conv.copy(pdfLocalPath = "", pdfFileSize = 0L))
            }
        }

        // Remove orphan PDFs not referenced by kept convocatorias
        pdfArchiveDir.listFiles()?.forEach { f ->
            if (f.isFile && f.absolutePath !in keptPaths) {
                val size = f.length()
                if (f.delete()) {
                    removedCount++
                    freedBytes += size
                }
            }
        }
        removedCount to freedBytes
    }

    suspend fun clearLocalPdfAndCacheStorage(removeAllLocalPdfs: Boolean = true): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val (removedPdfs, freedPdfs) = pruneOldLocalPdfs(if (removeAllLocalPdfs) 0 else 1)
        var freedExtras = 0L
        listOf(
            File(context.cacheDir, "exports"),
            File(context.cacheDir, "updates"),
            File(context.cacheDir, "osmdroid"),
            File(context.filesDir, "osmdroid")
        ).forEach { dir ->
            if (dir.exists()) {
                freedExtras += folderSizeBytes(dir)
                dir.deleteRecursively()
            }
        }
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.startsWith("download_") || f.name.startsWith("import_"))) {
                val len = f.length()
                if (f.delete()) freedExtras += len
            }
        }
        removedPdfs to (freedPdfs + freedExtras)
    }

    private fun folderSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { folderSizeBytes(it) } ?: 0L
    }

    private fun Long?.orZero(): Long = this ?: 0L

    private suspend fun logCheck(
        trigger: String,
        result: String,
        httpStatus: Int?,
        detectedUrl: String?,
        message: String,
        startMillis: Long
    ) {
        val now = System.currentTimeMillis()
        database.checkLogDao().insert(
            CheckLogEntity(
                timestampMillis = now,
                trigger = trigger,
                result = result,
                httpStatus = httpStatus,
                detectedUrl = detectedUrl,
                message = message,
                durationMs = (now - startMillis).coerceAtLeast(0L)
            )
        )
        // Prune logs older than 30 days
        database.checkLogDao().pruneOlderThan(now - 30L * 24L * 3600L * 1000L)
    }

    private fun isNetworkAvailable(requireWifi: Boolean): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        return if (requireWifi) {
            hasInternet && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        } else hasInternet
    }
}
