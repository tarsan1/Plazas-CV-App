package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.PlazasApp
import com.example.ai.AiQueryUiState
import com.example.ai.AssistantAction
import com.example.ai.AssistantActionType
import com.example.ai.GeminiTtsPlayer
import com.example.ai.PlazaAiAssistant
import com.example.ai.PlazaDataContextBuilder
import com.example.ai.TtsPlaybackResult
import com.example.data.MemoryPdfParseResult
import com.example.data.SyncCheckOutcome
import com.example.data.backup.BackupValidationResult
import com.example.data.cloud.CloudHistoryData
import com.example.data.cloud.CloudLiveStatus
import com.example.data.cloud.CloudUploadResult
import com.example.data.cloud.friendlyFirestoreMessage
import com.example.data.db.CentroEntity
import com.example.data.db.CheckLogEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.EspecialidadEquivalenciaEntity
import com.example.data.db.FestivoEntity
import com.example.data.db.NotificationLogEntity
import com.example.data.db.PlazaConCentro
import com.example.data.db.PlazaEntity
import com.example.data.geo.BarrioPolygon
import com.example.data.holidays.MadridTime
import com.example.data.holidays.WindowCheckResult
import android.content.Intent
import com.example.data.TrimPdfOpenResult
import com.example.data.model.AppPreferences
import com.example.data.model.ColegioSummary
import com.example.data.model.GlobalSpecialtyScope
import com.example.data.model.HistoricalSummary
import com.example.data.model.PlazaFilter
import com.example.data.model.PlazaTypes
import com.example.data.model.StorageUsageSummary
import com.example.data.pdf.PlazaFilterEngine
import com.example.data.pdf.PlazaPersistenceAnalyzer
import com.example.data.pdf.PlazaPersistenceMetric
import com.example.data.pdf.StatsCalculator
import com.example.data.update.AppUpdater
import com.example.data.update.UpdateCheckResult
import com.example.data.update.UpdateUiState
import com.example.monitor.MonitoringScheduler
import com.example.ui.components.TrimmedPdfViewerState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val label: String) {
    INICIO("Inicio"),
    PLAZAS("Plazas"),
    MAPA("Mapa"),
    HISTORICO("Histórico"),
    AJUSTES("Ajustes")
}

data class MainUiState(
    val activeTab: AppTab = AppTab.INICIO,
    val preferences: AppPreferences = AppPreferences(),
    val convocatorias: List<ConvocatoriaEntity> = emptyList(),
    val latestOfferedConv: ConvocatoriaEntity? = null,
    val latestResolucionForSameDate: ConvocatoriaEntity? = null,
    val allPlazas: List<PlazaConCentro> = emptyList(),
    val fullHistoryPlazas: List<PlazaConCentro> = emptyList(),
    val fullHistoryTotalCount: Int = 0,
    val adjudicatedPlazas: List<PlazaConCentro> = emptyList(),
    val scopedPlazas: List<PlazaConCentro> = emptyList(),
    val filteredPlazas: List<PlazaConCentro> = emptyList(),
    val persistenceMetricsByKey: Map<String, PlazaPersistenceMetric> = emptyMap(),
    val centros: List<CentroEntity> = emptyList(),
    val colegios: List<ColegioSummary> = emptyList(),
    val historicalColegios: List<ColegioSummary> = emptyList(),
    val historicoInitialTab: Int = 0,
    val barriosPolygons: List<BarrioPolygon> = emptyList(),
    val especialidades: List<EspecialidadEquivalenciaEntity> = emptyList(),
    val festivos: List<FestivoEntity> = emptyList(),
    val checkLogs: List<CheckLogEntity> = emptyList(),
    val notificationLogs: List<NotificationLogEntity> = emptyList(),
    val filter: PlazaFilter = PlazaFilter(),
    val summary: HistoricalSummary = HistoricalSummary(),
    val historicalSummary: HistoricalSummary = HistoricalSummary(),
    val windowStatus: WindowCheckResult = WindowCheckResult(false, "Comprobando horario…"),
    val nextWindowLabel: String = "Calculando…",
    val updatedThroughYear: Int = 2027,
    val isCheckingWeb: Boolean = false,
    val isSyncingGeo: Boolean = false,
    val geoSyncProgress: String? = null,
    val isProcessingPdf: Boolean = false,
    val statusMessage: String? = null,
    val pendingBackupPreview: BackupValidationResult.Valid? = null,
    val selectedPlaza: PlazaConCentro? = null,
    val selectedCentro: CentroEntity? = null,
    val selectedColegioCodigo: String? = null,
    val focusCentroOnMap: CentroEntity? = null,
    val storageUsage: StorageUsageSummary = StorageUsageSummary(),
    val aiState: AiQueryUiState = AiQueryUiState.Idle,
    val updateState: UpdateUiState = UpdateUiState.Idle,
    val cloudLiveStatus: CloudLiveStatus = CloudLiveStatus.SignedOut,
    val cloudUserEmail: String? = null,
    val trimmedPdfViewerState: TrimmedPdfViewerState = TrimmedPdfViewerState.Hidden
)

private data class LocalOverlays(
    val activeTab: AppTab = AppTab.INICIO,
    val historicoInitialTab: Int = 0,
    val filter: PlazaFilter = PlazaFilter(),
    val isCheckingWeb: Boolean = false,
    val isSyncingGeo: Boolean = false,
    val geoSyncProgress: String? = null,
    val isProcessingPdf: Boolean = false,
    val storageUsage: StorageUsageSummary = StorageUsageSummary(),
    val cachedTrimmedBySha: Map<String, Pair<String, Long>> = emptyMap(),
    val statusMessage: String? = null,
    val pendingBackupPreview: BackupValidationResult.Valid? = null,
    val selectedPlaza: PlazaConCentro? = null,
    val selectedCentro: CentroEntity? = null,
    val selectedColegioCodigo: String? = null,
    val focusCentroOnMap: CentroEntity? = null,
    val barriosPolygons: List<BarrioPolygon> = emptyList(),
    val windowStatus: WindowCheckResult = WindowCheckResult(false, "Calculando…"),
    val nextWindowLabel: String = "Calculando…",
    val updatedThroughYear: Int = 2027,
    val aiState: AiQueryUiState = AiQueryUiState.Idle,
    val updateState: UpdateUiState = UpdateUiState.Idle,
    val cloudLiveStatus: CloudLiveStatus = CloudLiveStatus.SignedOut,
    val cloudLiveHistory: CloudHistoryData? = null,
    val cloudUserEmail: String? = null,
    val temporarySessionHistory: CloudHistoryData? = null,
    val trimmedPdfViewerState: TrimmedPdfViewerState = TrimmedPdfViewerState.Hidden
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PlazasApp
    private val container = app.container
    private val repo = container.repository
    private val db = container.database
    private val aiAssistant by lazy { PlazaAiAssistant() }
    private val ttsPlayer by lazy { GeminiTtsPlayer(app) }
    private var autoGeoSyncAttempted = false
    private var autoUpdateCheckAttempted = false
    private var lastAutoUpdateCheckMs = 0L
    private var initialCloudSnapshotSeen = false
    private val knownResolucionShas = mutableSetOf<String>()
    private var uploadParsedToFirestore: (suspend (MemoryPdfParseResult.Parsed) -> Result<CloudUploadResult>)? = null
    private var fetchTrimmedPdfFromCloud: (suspend (sha256: String, docIdHint: String?) -> Result<ByteArray>)? = null

    private val overlays = MutableStateFlow(LocalOverlays())

    private val dbFlowA = combine(
        container.prefs.preferences,
        db.centroDao().observeAll()
    ) { prefs, centros ->
        Pair(prefs, centros)
    }

    private val dbFlowB = combine(
        db.especialidadDao().observeAll(),
        db.festivoDao().observeAll(),
        db.checkLogDao().observeRecent(),
        db.notificationLogDao().observeRecent()
    ) { esps, fests, logs, notifs ->
        Quad(esps, fests, logs, notifs)
    }

    val uiState: StateFlow<MainUiState> = combine(dbFlowA, dbFlowB, overlays) { a, b, ov ->
        val (prefs, geoCentros) = a
        val geoByCode = geoCentros.associateBy { it.codigo }
        val activeHistory = ov.cloudLiveHistory ?: ov.temporarySessionHistory
        val liveConvs = activeHistory?.convocatorias.orEmpty().map { conv ->
            if (conv.pdfLocalPath.isNotBlank() && File(conv.pdfLocalPath).exists()) {
                conv
            } else {
                val cleanSha = conv.pdfSha256.lowercase().replace(Regex("[^a-z0-9]"), "")
                val cached = ov.cachedTrimmedBySha[cleanSha.take(12)]
                    ?: ov.cachedTrimmedBySha[cleanSha.take(10)]
                if (cached != null) {
                    conv.copy(pdfLocalPath = cached.first, pdfFileSize = cached.second)
                } else {
                    conv
                }
            }
        }
        val mergedPlazas = activeHistory?.plazas.orEmpty().map { item ->
            val geoCentro = geoByCode[item.plaza.centroCodigo]
            val mergedCentro = when {
                geoCentro != null && item.centro != null -> item.centro.copy(
                    latitud = geoCentro.latitud ?: item.centro.latitud,
                    longitud = geoCentro.longitud ?: item.centro.longitud,
                    geoSource = if (geoCentro.latitud != null && geoCentro.longitud != null) geoCentro.geoSource else item.centro.geoSource,
                    geoLockedByUser = geoCentro.geoLockedByUser,
                    barrioValencia = geoCentro.barrioValencia ?: item.centro.barrioValencia,
                    distritoValencia = geoCentro.distritoValencia ?: item.centro.distritoValencia,
                    barrioSource = geoCentro.barrioSource
                )
                geoCentro != null -> geoCentro
                else -> item.centro
            }
            item.copy(centro = mergedCentro)
        }
        val mergedCentros = activeHistory?.centros.orEmpty().map { c ->
            val geoCentro = geoByCode[c.codigo]
            if (geoCentro != null) {
                c.copy(
                    latitud = geoCentro.latitud ?: c.latitud,
                    longitud = geoCentro.longitud ?: c.longitud,
                    geoSource = if (geoCentro.latitud != null && geoCentro.longitud != null) geoCentro.geoSource else c.geoSource,
                    geoLockedByUser = geoCentro.geoLockedByUser,
                    barrioValencia = geoCentro.barrioValencia ?: c.barrioValencia,
                    distritoValencia = geoCentro.distritoValencia ?: c.distritoValencia,
                    barrioSource = geoCentro.barrioSource
                )
            } else {
                c
            }
        }

        // Strict separation: UI offered lists & KPI counts NEVER double-count ADJUDICACION_MAESTROS rows
        val offeredPlazasAll = mergedPlazas.filter { it.plaza.situacionPlaza != "ADJUDICADA" }
        val adjudicatedPlazasAll = mergedPlazas.filter { it.plaza.situacionPlaza == "ADJUDICADA" }

        // Latest offered list (adjudicación continua) + optional matching resolución of the exact same date
        val latestOfferedConv = liveConvs
            .filter {
                it.isActiveVersion &&
                    it.tipoDocumento != "ADJUDICACION_MAESTROS" &&
                    it.tipoDocumento != "ANEXO_ADJUDICACION"
            }
            .maxWithOrNull(
                compareBy<ConvocatoriaEntity> { it.fechaAdjudicacion }
                    .thenBy { it.versionNumber }
                    .thenBy { it.processedAtMillis }
            )

        val latestResolucionForSameDate = latestOfferedConv?.let { offered ->
            liveConvs
                .filter {
                    it.isActiveVersion &&
                        (it.tipoDocumento == "ADJUDICACION_MAESTROS" || it.tipoDocumento == "ANEXO_ADJUDICACION") &&
                        it.fechaAdjudicacion == offered.fechaAdjudicacion
                }
                .maxWithOrNull(
                    compareBy<ConvocatoriaEntity> { it.versionNumber }
                        .thenBy { it.processedAtMillis }
                )
        }

        val latestDate = latestOfferedConv?.fechaAdjudicacion
            ?: liveConvs.filter { it.isActiveVersion }.maxOfOrNull { it.fechaAdjudicacion }

        // Inicio, Plazas & Mapa show ONLY the latest offered list by default unless "Ver Todo Histórico" is checked
        val activeOfferedPlazas = if (!prefs.showAllHistory && latestOfferedConv != null) {
            offeredPlazasAll.filter { it.plaza.convocatoriaId == latestOfferedConv.id }
                .ifEmpty {
                    offeredPlazasAll.filter { it.plaza.fechaAdjudicacion == latestOfferedConv.fechaAdjudicacion }
                }
        } else {
            offeredPlazasAll
        }

        val scopeGroup = prefs.globalSpecialtyScope.groupName
        val scopedPlazas = if (scopeGroup == null) {
            activeOfferedPlazas
        } else {
            activeOfferedPlazas.filter { it.plaza.especialidadGrupo == scopeGroup }
        }
        val fullHistoryScopedPlazas = if (scopeGroup == null) {
            offeredPlazasAll
        } else {
            offeredPlazasAll.filter { it.plaza.especialidadGrupo == scopeGroup }
        }
        val scopedMixedForPersistence = if (scopeGroup == null) {
            mergedPlazas
        } else {
            mergedPlazas.filter { it.plaza.especialidadGrupo == scopeGroup }
        }
        val persistenceMetricsByKey = PlazaPersistenceAnalyzer.analyzeWithConvocatorias(
            allPlazas = scopedMixedForPersistence,
            convocatorias = liveConvs
        ).associateBy { it.plazaKey }

        val filtered = PlazaFilterEngine.filterAndSort(scopedPlazas, ov.filter, latestDate)
        val summary = StatsCalculator.calculate(filtered)
        val historicalFiltered = PlazaFilterEngine.filterAndSort(fullHistoryScopedPlazas, ov.filter, latestDate)
        val historicalSummary = StatsCalculator.calculate(historicalFiltered)
        val colegios = buildColegioSummaries(scopedPlazas, mergedCentros)
        val historicalColegios = buildColegioSummaries(fullHistoryScopedPlazas, mergedCentros)

        MainUiState(
            activeTab = ov.activeTab,
            preferences = prefs,
            convocatorias = liveConvs,
            latestOfferedConv = latestOfferedConv,
            latestResolucionForSameDate = latestResolucionForSameDate,
            allPlazas = activeOfferedPlazas,
            fullHistoryPlazas = offeredPlazasAll,
            fullHistoryTotalCount = offeredPlazasAll.size,
            adjudicatedPlazas = adjudicatedPlazasAll,
            scopedPlazas = scopedPlazas,
            filteredPlazas = filtered,
            persistenceMetricsByKey = persistenceMetricsByKey,
            centros = mergedCentros,
            colegios = colegios,
            historicalColegios = historicalColegios,
            historicoInitialTab = ov.historicoInitialTab,
            barriosPolygons = ov.barriosPolygons,
            especialidades = b.first,
            festivos = b.second,
            checkLogs = b.third,
            notificationLogs = b.fourth,
            filter = ov.filter,
            summary = summary,
            historicalSummary = historicalSummary,
            windowStatus = ov.windowStatus,
            nextWindowLabel = ov.nextWindowLabel,
            updatedThroughYear = ov.updatedThroughYear,
            isCheckingWeb = ov.isCheckingWeb,
            isSyncingGeo = ov.isSyncingGeo,
            geoSyncProgress = ov.geoSyncProgress,
            isProcessingPdf = ov.isProcessingPdf,
            statusMessage = ov.statusMessage,
            pendingBackupPreview = ov.pendingBackupPreview,
            selectedPlaza = ov.selectedPlaza,
            selectedCentro = ov.selectedCentro,
            selectedColegioCodigo = ov.selectedColegioCodigo,
            focusCentroOnMap = ov.focusCentroOnMap,
            storageUsage = ov.storageUsage,
            aiState = ov.aiState,
            updateState = ov.updateState,
            cloudLiveStatus = ov.cloudLiveStatus,
            cloudUserEmail = ov.cloudUserEmail,
            trimmedPdfViewerState = ov.trimmedPdfViewerState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState()
    )

    init {
        refreshScheduleStatus()
        reloadBarriosPolygons()
        refreshStorageUsage()
    }

    fun setUploadParsedCallback(
        callback: (suspend (MemoryPdfParseResult.Parsed) -> Result<CloudUploadResult>)?
    ) {
        uploadParsedToFirestore = callback
    }

    fun setFetchTrimmedPdfCallback(
        callback: (suspend (sha256: String, docIdHint: String?) -> Result<ByteArray>)?
    ) {
        fetchTrimmedPdfFromCloud = callback
    }

    fun updateCloudLiveState(
        status: CloudLiveStatus,
        history: CloudHistoryData?,
        userEmail: String?
    ) {
        if (history != null) {
            val resConvs = history.convocatorias.filter {
                it.isActiveVersion &&
                    (it.tipoDocumento == "ADJUDICACION_MAESTROS" || it.tipoDocumento == "ANEXO_ADJUDICACION") &&
                    it.pdfSha256.isNotBlank()
            }
            if (!initialCloudSnapshotSeen) {
                initialCloudSnapshotSeen = true
                knownResolucionShas.addAll(resConvs.map { it.pdfSha256 })
            } else {
                val newlyArrived = resConvs.filter { it.pdfSha256 !in knownResolucionShas }
                if (newlyArrived.isNotEmpty()) {
                    knownResolucionShas.addAll(newlyArrived.map { it.pdfSha256 })
                    viewModelScope.launch(Dispatchers.IO) {
                        val settings = container.prefs.getCurrent()
                        if (!settings.notifyOnResolucion) return@launch
                        newlyArrived.forEach { conv ->
                            val adjRows = history.plazas.filter { it.plaza.convocatoriaId == conv.id }
                            val countsByGroup = adjRows.groupingBy { it.plaza.especialidadGrupo }.eachCount()
                            container.notificationHelper.notifyNewResolucionIfNotSent(
                                convocatoriaId = conv.id,
                                pdfSha256 = conv.pdfSha256,
                                fechaAdjudicacion = conv.fechaAdjudicacion,
                                totalAdjudicadas = adjRows.size.coerceAtLeast(conv.matchingRowsExtracted),
                                specialtyCounts = countsByGroup,
                                notifiedSpecialties = settings.notifiedSpecialties,
                                silent = settings.silentMode
                            )
                        }
                    }
                }
            }
        }
        overlays.update {
            it.copy(
                cloudLiveStatus = status,
                cloudLiveHistory = history,
                cloudUserEmail = userEmail,
                temporarySessionHistory = if (history != null) null else it.temporarySessionHistory
            )
        }
    }

    private fun parsedToMemoryHistory(parsed: MemoryPdfParseResult.Parsed): CloudHistoryData {
        val convId = System.currentTimeMillis()
        val now = System.currentTimeMillis()
        val conv = ConvocatoriaEntity(
            id = convId,
            fechaAdjudicacion = parsed.fechaAdjudicacion,
            fechaDocumento = parsed.fechaDocumento.ifBlank { parsed.fechaAdjudicacion },
            titulo = parsed.titulo.ifBlank { "Adjudicación continua ${parsed.fechaAdjudicacion}" },
            pdfUrl = parsed.pdfUrl,
            pdfSha256 = parsed.sha256,
            pdfLocalPath = "",
            pdfFileSize = 0L,
            pdfPageCount = parsed.pageCount,
            versionNumber = 1,
            isActiveVersion = true,
            source = parsed.source,
            detectedAtMillis = now,
            processedAtMillis = now,
            estado = "EN_MEMORIA",
            totalRowsInPdf = parsed.totalRowsDetected,
            matchingRowsExtracted = parsed.plazas.size,
            etag = parsed.etag,
            lastModifiedHeader = parsed.lastModifiedHeader,
            tipoDocumento = parsed.tipoDocumento,
            caracter = parsed.caracter
        )
        val centrosMap = LinkedHashMap<String, CentroEntity>()
        val plazas = parsed.plazas.mapIndexed { idx, p ->
            val code = p.centroCodigo.ifBlank { p.centroNombre }
            val centro = if (code.isNotBlank()) {
                centrosMap.getOrPut(code) {
                    CentroEntity(
                        codigo = code,
                        nombre = p.centroNombre.ifBlank { code },
                        localidad = p.localidad,
                        pedania = p.pedania,
                        provincia = p.provincia
                    )
                }
            } else {
                null
            }
            PlazaConCentro(
                plaza = PlazaEntity(
                    id = idx + 1L,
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
                    isVisible = true
                ),
                centro = centro
            )
        }
        return CloudHistoryData(
            convocatorias = listOf(conv),
            plazas = plazas,
            centros = centrosMap.values.toList()
        )
    }

    private fun buildColegioSummaries(
        plazas: List<PlazaConCentro>,
        centros: List<CentroEntity>
    ): List<ColegioSummary> {
        val centrosByCode = centros.associateBy { it.codigo }
        val grouped = plazas.groupBy { it.plaza.centroCodigo.ifBlank { it.plaza.centroNombre } }
        val allCodes = LinkedHashSet<String>(grouped.size + centros.size).apply {
            addAll(grouped.keys)
            addAll(centros.map { it.codigo })
        }
        return allCodes.mapNotNull { code ->
            val items = grouped[code].orEmpty()
            val first = items.firstOrNull()?.plaza
            val c = centrosByCode[first?.centroCodigo ?: code] ?: items.firstOrNull()?.centro
            if (first == null && c == null) return@mapNotNull null
            ColegioSummary(
                codigo = first?.centroCodigo?.ifBlank { code } ?: c!!.codigo,
                nombre = when {
                    c != null && c.nombre.isNotBlank() -> c.nombre
                    first != null -> first.centroNombre
                    else -> code
                },
                localidad = when {
                    c != null && c.localidad.isNotBlank() -> c.localidad
                    first != null -> first.localidad
                    else -> ""
                },
                pedania = first?.pedania?.ifBlank { c?.pedania.orEmpty() } ?: c?.pedania.orEmpty(),
                provincia = when {
                    c != null && c.provincia.isNotBlank() -> c.provincia
                    first != null -> first.provincia
                    else -> ""
                },
                barrioValencia = c?.barrioValencia,
                distritoValencia = c?.distritoValencia,
                latitud = c?.latitud,
                longitud = c?.longitud,
                geoSource = c?.geoSource ?: "PENDIENTE",
                totalOfertadas = items.size,
                vacantes = items.count { it.plaza.tipoPlaza == PlazaTypes.VACANTE },
                sustitucionesDeterminadas = items.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA },
                sustitucionesIndeterminadas = items.count { it.plaza.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA },
                horasMin = items.minOfOrNull { it.plaza.horas } ?: 0.0,
                horasMax = items.maxOfOrNull { it.plaza.horas } ?: 0.0,
                ultimaFecha = items.maxOfOrNull { it.plaza.fechaAdjudicacion }.orEmpty(),
                especialidades = items.map { it.plaza.especialidadCodigo }.toSet()
            )
        }.sortedWith(compareByDescending<ColegioSummary> { it.totalOfertadas }.thenBy { it.nombre })
    }

    private fun reloadBarriosPolygons() {
        viewModelScope.launch(Dispatchers.IO) {
            val polys = container.geoSync.loadCachedBarrios()
            if (polys.isNotEmpty()) {
                runCatching { container.geoSync.assignBarriosFromCacheIfAvailable() }
            }
            overlays.update { it.copy(barriosPolygons = polys) }
        }
    }

    fun selectTab(tab: AppTab) {
        overlays.update { it.copy(activeTab = tab) }
        if (tab == AppTab.INICIO || tab == AppTab.AJUSTES) {
            refreshScheduleStatus()
        }
        if (tab == AppTab.AJUSTES) {
            refreshStorageUsage()
        }
        if ((tab == AppTab.MAPA || tab == AppTab.HISTORICO) && !autoGeoSyncAttempted) {
            val missingAny = uiState.value.centros.any { it.latitud == null || it.longitud == null }
            if (uiState.value.centros.size < 500 || missingAny) {
                autoGeoSyncAttempted = true
                syncGeoCatalogs()
            }
        }
    }

    fun setGlobalSpecialtyScope(scope: GlobalSpecialtyScope) {
        viewModelScope.launch {
            container.prefs.update { it.copy(globalSpecialtyScope = scope) }
            // Clear any conflicting local specialty filter so the Home selector always wins cleanly
            overlays.update { it.copy(filter = it.filter.copy(specialties = emptySet())) }
        }
    }

    fun setShowAllHistory(show: Boolean) {
        viewModelScope.launch {
            container.prefs.update { it.copy(showAllHistory = show) }
        }
    }

    fun openPdfArchive() {
        overlays.update { it.copy(activeTab = AppTab.HISTORICO, historicoInitialTab = 2) }
    }

    fun setHistoricoTab(tabIndex: Int) {
        overlays.update { it.copy(historicoInitialTab = tabIndex) }
    }

    fun updateFilter(transform: (PlazaFilter) -> PlazaFilter) {
        overlays.update { it.copy(filter = transform(it.filter)) }
    }

    fun resetFilters() {
        overlays.update { it.copy(filter = PlazaFilter()) }
    }

    fun openPlazaDetail(item: PlazaConCentro?) {
        overlays.update { it.copy(selectedPlaza = item) }
    }

    fun openCentroEditor(centro: CentroEntity?) {
        overlays.update { it.copy(selectedCentro = centro) }
    }

    fun openColegioHistory(codigo: String?) {
        overlays.update { it.copy(selectedColegioCodigo = codigo) }
    }

    fun focusCentroOnMap(centro: CentroEntity) {
        overlays.update {
            it.copy(
                selectedColegioCodigo = null,
                selectedPlaza = null,
                activeTab = AppTab.MAPA,
                focusCentroOnMap = centro
            )
        }
    }

    fun consumeMapFocus() {
        overlays.update { it.copy(focusCentroOnMap = null) }
    }

    fun clearStatusMessage() {
        overlays.update { it.copy(statusMessage = null) }
    }

    fun askAi(rawQuestion: String) {
        val question = rawQuestion.trim()
        if (question.isEmpty()) return
        ttsPlayer.stop()
        overlays.update { it.copy(aiState = AiQueryUiState.Loading(question)) }
        val snap = uiState.value
        val shouldSpeak = snap.preferences.voiceReplyEnabled
        viewModelScope.launch {
            val contextSnapshot = withContext(Dispatchers.Default) {
                val activeScope = snap.preferences.globalSpecialtyScope
                val baseHistoryPlazas = snap.fullHistoryPlazas.ifEmpty { snap.allPlazas }
                val basePlazas = if (activeScope == GlobalSpecialtyScope.TODAS) {
                    baseHistoryPlazas
                } else {
                    baseHistoryPlazas.filter { it.plaza.especialidadGrupo == activeScope.groupName }
                }
                val baseMixed = basePlazas + if (activeScope == GlobalSpecialtyScope.TODAS) {
                    snap.adjudicatedPlazas
                } else {
                    snap.adjudicatedPlazas.filter { it.plaza.especialidadGrupo == activeScope.groupName }
                }
                "FILTRO_GLOBAL_APP_ACTIVO: ${activeScope.fullLabel}\n" +
                    PlazaDataContextBuilder.buildContextSnapshot(
                        question = question,
                        convocatorias = snap.convocatorias,
                        allPlazas = basePlazas,
                        colegios = snap.historicalColegios.ifEmpty { snap.colegios },
                        centros = snap.centros,
                        allMixedForPersistence = baseMixed
                    )
            }
            val result = aiAssistant.ask(question, contextSnapshot)
            result.fold(
                onSuccess = { reply ->
                    overlays.update {
                        it.copy(
                            aiState = AiQueryUiState.Success(
                                question = question,
                                answer = reply.answer,
                                spokenAnswer = reply.spokenAnswer,
                                action = reply.action
                            )
                        )
                    }
                    if (shouldSpeak) {
                        speakAiAnswer()
                    }
                },
                onFailure = { err ->
                    overlays.update {
                        it.copy(
                            aiState = AiQueryUiState.Error(
                                question = question,
                                message = err.localizedMessage ?: "No se pudo consultar a la IA."
                            )
                        )
                    }
                }
            )
        }
    }

    fun generateAiDocument(rawRequest: String) {
        val request = rawRequest.trim()
        if (request.isEmpty()) return
        ttsPlayer.stop()
        overlays.update { it.copy(aiState = AiQueryUiState.Loading(request, isDocument = true)) }
        val snap = uiState.value
        viewModelScope.launch {
            val contextSnapshot = withContext(Dispatchers.Default) {
                val activeScope = snap.preferences.globalSpecialtyScope
                val baseHistoryPlazas = snap.fullHistoryPlazas.ifEmpty { snap.allPlazas }
                "FILTRO_GLOBAL_APP_ACTIVO: ${activeScope.fullLabel} (nota: usa todo el histórico disponible si el usuario pide otra especialidad o compara varias).\n" +
                    PlazaDataContextBuilder.buildContextSnapshot(
                        question = request,
                        convocatorias = snap.convocatorias,
                        allPlazas = baseHistoryPlazas,
                        colegios = snap.historicalColegios.ifEmpty { snap.colegios },
                        centros = snap.centros,
                        forDocument = true,
                        allMixedForPersistence = baseHistoryPlazas + snap.adjudicatedPlazas
                    )
            }
            val result = aiAssistant.generateDocument(request, contextSnapshot)
            result.fold(
                onSuccess = { spec ->
                    val rendered = withContext(Dispatchers.IO) {
                        runCatching { com.example.ai.AiDocumentGenerator.renderAll(app, spec) }
                    }
                    rendered.fold(
                        onSuccess = { doc ->
                            overlays.update {
                                it.copy(
                                    aiState = AiQueryUiState.DocumentSuccess(
                                        question = request,
                                        spec = doc.spec,
                                        pdfPath = doc.pdfFile.absolutePath,
                                        csvPath = doc.csvFile?.absolutePath,
                                        pageCount = doc.pageCount
                                    ),
                                    statusMessage = "Documento PDF creado (${doc.pageCount} pág.)."
                                )
                            }
                        },
                        onFailure = { renderErr ->
                            overlays.update {
                                it.copy(
                                    aiState = AiQueryUiState.Error(
                                        question = request,
                                        message = "No se pudo guardar el archivo PDF: ${renderErr.localizedMessage ?: "error"}."
                                    )
                                )
                            }
                        }
                    )
                },
                onFailure = { err ->
                    overlays.update {
                        it.copy(
                            aiState = AiQueryUiState.Error(
                                question = request,
                                message = err.localizedMessage ?: "No se pudo generar el documento."
                            )
                        )
                    }
                }
            )
        }
    }

    fun shareAiDocument(path: String, mimeType: String, title: String) {
        val file = java.io.File(path)
        if (!file.exists()) {
            overlays.update { it.copy(statusMessage = "El archivo generado ya no está disponible.") }
            return
        }
        try {
            container.backupManager.shareFile(file, mimeType, "Compartir $title")
        } catch (_: Exception) {
            overlays.update { it.copy(statusMessage = "No se pudo compartir el documento.") }
        }
    }

    fun toggleVoiceReplyEnabled() {
        val nextEnabled = !uiState.value.preferences.voiceReplyEnabled
        if (!nextEnabled) {
            stopAiSpeech()
        }
        updatePreferences { it.copy(voiceReplyEnabled = nextEnabled) }
    }

    fun toggleSpeakAiAnswer() {
        val current = overlays.value.aiState as? AiQueryUiState.Success ?: return
        if (current.isSpeaking) {
            stopAiSpeech()
        } else {
            speakAiAnswer()
        }
    }

    private fun speakAiAnswer() {
        val current = overlays.value.aiState as? AiQueryUiState.Success ?: return
        overlays.update {
            it.copy(aiState = current.copy(isSpeaking = true, ttsError = null))
        }
        viewModelScope.launch {
            val res = ttsPlayer.speakSpanish(current.spokenAnswer)
            overlays.update { ov ->
                val cur = ov.aiState
                if (cur is AiQueryUiState.Success && cur.answer == current.answer) {
                    ov.copy(
                        aiState = cur.copy(
                            isSpeaking = false,
                            ttsError = (res as? TtsPlaybackResult.Error)?.message
                        )
                    )
                } else ov
            }
        }
    }

    fun stopAiSpeech() {
        ttsPlayer.stop()
        overlays.update { ov ->
            val cur = ov.aiState
            if (cur is AiQueryUiState.Success) ov.copy(aiState = cur.copy(isSpeaking = false)) else ov
        }
    }

    fun dismissAi() {
        ttsPlayer.stop()
        overlays.update { it.copy(aiState = AiQueryUiState.Idle) }
    }

    fun executeAiAction(action: AssistantAction) {
        when (action.type) {
            AssistantActionType.NONE -> Unit
            AssistantActionType.OPEN_TAB -> {
                val tab = AppTab.entries.firstOrNull { it.name.equals(action.targetTab, ignoreCase = true) }
                if (tab != null) selectTab(tab)
            }
            AssistantActionType.FILTER_PLAZAS -> {
                overlays.update { ov ->
                    ov.copy(
                        activeTab = AppTab.PLAZAS,
                        filter = PlazaFilter(
                            searchQuery = action.searchQuery.orEmpty(),
                            barriosValencia = action.barrio?.let { setOf(it) } ?: emptySet(),
                            specialties = action.especialidad?.let { setOf(it) } ?: emptySet(),
                            tiposPlaza = action.tipoPlaza?.let { setOf(it) } ?: emptySet(),
                            onlyLatestConvocatoria = action.onlyLatest
                        )
                    )
                }
            }
            AssistantActionType.OPEN_COLEGIO -> {
                val code = action.centroCodigo
                if (!code.isNullOrBlank()) {
                    openColegioHistory(code)
                } else {
                    val q = action.searchQuery?.lowercase().orEmpty()
                    val match = uiState.value.colegios.firstOrNull {
                        q.isNotBlank() && it.nombre.lowercase().contains(q)
                    }
                    if (match != null) openColegioHistory(match.codigo)
                    else selectTab(AppTab.PLAZAS)
                }
            }
            AssistantActionType.FOCUS_MAP_CENTRO -> {
                val code = action.centroCodigo
                val centro = if (!code.isNullOrBlank()) {
                    uiState.value.centros.firstOrNull { it.codigo == code }
                } else {
                    val q = action.searchQuery?.lowercase().orEmpty()
                    uiState.value.centros.firstOrNull {
                        q.isNotBlank() && it.nombre.lowercase().contains(q)
                    }
                }
                if (centro != null && centro.latitud != null && centro.longitud != null) {
                    focusCentroOnMap(centro)
                } else {
                    selectTab(AppTab.MAPA)
                }
            }
            AssistantActionType.CHECK_NOW -> checkNow()
            AssistantActionType.SYNC_GEO -> {
                selectTab(AppTab.MAPA)
                syncGeoCatalogs()
            }
            AssistantActionType.CREATE_DOCUMENT -> {
                val curQ = (overlays.value.aiState as? AiQueryUiState.Success)?.question.orEmpty()
                val req = action.searchQuery?.takeIf { it.isNotBlank() } ?: curQ
                if (req.isNotBlank()) generateAiDocument(req)
            }
        }
    }

    override fun onCleared() {
        ttsPlayer.stop()
        super.onCleared()
    }

    fun refreshScheduleStatus() {
        viewModelScope.launch {
            val prefs = container.prefs.getCurrent()
            val rawWindow = container.holidayManager.evaluateWindow(
                startHour = prefs.activeStartHour,
                startMinute = prefs.activeStartMinute,
                endHour = prefs.activeEndHour,
                endMinute = prefs.activeEndMinute,
                activeDays = prefs.activeDays
            )
            val publishedToday = prefs.lastPublishedDateIso == com.example.data.holidays.MadridTime.todayIso()
            val window = if (publishedToday && rawWindow.inWindow) {
                rawWindow.copy(
                    inWindow = false,
                    reason = "Documento de hoy ya publicado · Búsqueda pausada hasta el próximo lunes o miércoles."
                )
            } else {
                rawWindow
            }
            val nextLabel = container.holidayManager.formatNextWindowLabel(
                startHour = prefs.activeStartHour,
                startMinute = prefs.activeStartMinute,
                endHour = prefs.activeEndHour,
                endMinute = prefs.activeEndMinute,
                activeDays = prefs.activeDays
            )
            val year = container.holidayManager.getUpdatedThroughYear()
            overlays.update {
                it.copy(
                    windowStatus = window,
                    nextWindowLabel = nextLabel,
                    updatedThroughYear = year
                )
            }
        }
    }

    fun checkNow() {
        if (overlays.value.isCheckingWeb) return
        overlays.update { it.copy(isCheckingWeb = true) }
        viewModelScope.launch {
            val activeHistory = overlays.value.cloudLiveHistory ?: overlays.value.temporarySessionHistory
            val existingShas = activeHistory?.convocatorias?.map { it.pdfSha256 }?.toSet().orEmpty()
            val latestProvConv = activeHistory?.convocatorias?.firstOrNull {
                it.isActiveVersion && it.tipoDocumento != "ADJUDICACION_MAESTROS" && it.tipoDocumento != "ANEXO_ADJUDICACION"
            }
            val latestResConv = activeHistory?.convocatorias?.firstOrNull {
                it.isActiveVersion && it.tipoDocumento == "ADJUDICACION_MAESTROS"
            }

            val provResult = repo.fetchAndParseOfficialPdf(
                existingShas = existingShas,
                latestPdfUrl = latestProvConv?.pdfUrl,
                latestEtag = latestProvConv?.etag,
                latestLastMod = latestProvConv?.lastModifiedHeader,
                latestDisplayDate = latestProvConv?.let { MadridTime.formatDisplayDate(it.fechaAdjudicacion) }
            )
            val resResult = repo.fetchAndParseResolucionPdf(
                existingShas = existingShas,
                latestResPdfUrl = latestResConv?.pdfUrl,
                latestEtag = latestResConv?.etag,
                latestLastMod = latestResConv?.lastModifiedHeader
            )

            val uploader = uploadParsedToFirestore
            val messages = mutableListOf<String>()

            if (provResult is MemoryPdfParseResult.Parsed) {
                if (uploader != null) {
                    val uploadRes = uploader.invoke(provResult)
                    messages.add(
                        uploadRes.fold(
                            onSuccess = { summary ->
                                container.prefs.update { it.copy(lastPublishedDateIso = MadridTime.todayIso()) }
                                summary.message
                            },
                            onFailure = { err ->
                                "Leído en memoria (${provResult.plazas.size} plazas), pero falló subir a Firestore: ${friendlyFirestoreMessage(err)}"
                            }
                        )
                    )
                } else {
                    overlays.update { it.copy(temporarySessionHistory = parsedToMemoryHistory(provResult)) }
                    messages.add("Leídas ${provResult.plazas.size} plazas solo en memoria. Inicia sesión con Google para guardarlas en Firestore.")
                }
            }

            if (resResult is MemoryPdfParseResult.Parsed) {
                viewModelScope.launch(Dispatchers.IO) {
                    val settings = container.prefs.getCurrent()
                    if (settings.notifyOnResolucion) {
                        val countsByGroup = resResult.plazas.groupingBy { it.especialidadGrupo }.eachCount()
                        container.notificationHelper.notifyNewResolucionIfNotSent(
                            convocatoriaId = System.currentTimeMillis(),
                            pdfSha256 = resResult.sha256,
                            fechaAdjudicacion = resResult.fechaAdjudicacion,
                            totalAdjudicadas = resResult.plazas.size,
                            specialtyCounts = countsByGroup,
                            notifiedSpecialties = settings.notifiedSpecialties,
                            silent = settings.silentMode
                        )
                    }
                }
                if (uploader != null) {
                    val uploadRes = uploader.invoke(resResult)
                    messages.add(
                        uploadRes.fold(
                            onSuccess = { "Resolución Maestros: ${it.uploadedPlazas} adjudicadas guardadas en Firestore." },
                            onFailure = { err ->
                                "Resolución leída (${resResult.plazas.size} adj.), pero falló subir a Firestore: ${friendlyFirestoreMessage(err)}"
                            }
                        )
                    )
                } else if (provResult !is MemoryPdfParseResult.Parsed) {
                    overlays.update { it.copy(temporarySessionHistory = parsedToMemoryHistory(resResult)) }
                    messages.add("Resolución Maestros leída (${resResult.plazas.size} adjudicadas) en memoria.")
                }
            }

            val msg = if (messages.isNotEmpty()) {
                messages.joinToString(" · ")
            } else {
                when (provResult) {
                    is MemoryPdfParseResult.NoChanges -> provResult.message
                    is MemoryPdfParseResult.Error -> provResult.message
                    is MemoryPdfParseResult.Parsed -> ""
                }
            }
            overlays.update { it.copy(isCheckingWeb = false, statusMessage = msg) }
            refreshStorageUsage()
            refreshScheduleStatus()
        }
    }

    fun importPdf(uri: Uri) {
        if (overlays.value.isProcessingPdf) return
        overlays.update { it.copy(isProcessingPdf = true) }
        viewModelScope.launch {
            val activeHistory = overlays.value.cloudLiveHistory ?: overlays.value.temporarySessionHistory
            val existingShas = activeHistory?.convocatorias?.map { it.pdfSha256 }?.toSet().orEmpty()
            val result = repo.parsePdfFromUri(uri, existingShas = existingShas)
            val msg = when (result) {
                is MemoryPdfParseResult.NoChanges -> result.message
                is MemoryPdfParseResult.Error -> result.message
                is MemoryPdfParseResult.Parsed -> {
                    val uploader = uploadParsedToFirestore
                    if (uploader != null) {
                        val uploadRes = uploader.invoke(result)
                        uploadRes.fold(
                            onSuccess = { summary -> summary.message },
                            onFailure = { err ->
                                "PDF leído en memoria (${result.plazas.size} plazas), pero falló subir a Firestore: ${friendlyFirestoreMessage(err)}"
                            }
                        )
                    } else {
                        overlays.update { it.copy(temporarySessionHistory = parsedToMemoryHistory(result)) }
                        "PDF leído en memoria: ${result.plazas.size} plazas (120, 121, 128, 153). Inicia sesión con Google para guardarlas en Firestore."
                    }
                }
            }
            overlays.update { it.copy(isProcessingPdf = false, statusMessage = msg) }
            refreshStorageUsage()
        }
    }

    fun reprocessConvocatoria(convocatoriaId: Long) {
        overlays.update {
            it.copy(
                statusMessage = "Las convocatorias se leen directamente desde Firestore sin guardar PDFs en el móvil."
            )
        }
    }

    fun refreshStorageUsage() {
        viewModelScope.launch {
            val usage = repo.getStorageUsage()
            val trimmedMap = repo.listCachedTrimmedPdfInfo()
            overlays.update { it.copy(storageUsage = usage, cachedTrimmedBySha = trimmedMap) }
        }
    }

    fun clearLocalStorage() {
        viewModelScope.launch {
            val (removedPdfs, freedBytes) = repo.clearLocalPdfAndCacheStorage(removeAllLocalPdfs = true)
            refreshStorageUsage()
            val mb = freedBytes / (1024.0 * 1024.0)
            val sizeText = if (mb >= 0.1) {
                String.format(java.util.Locale.forLanguageTag("es-ES"), "%.1f MB", mb)
            } else {
                "${freedBytes / 1024L} KB"
            }
            val msg = if (removedPdfs > 0 || freedBytes > 0L) {
                "Espacio liberado: $sizeText ($removedPdfs PDFs locales eliminados). Todas tus plazas siguen guardadas."
            } else {
                "Tu móvil ya está limpio (~0 MB en PDFs locales)."
            }
            overlays.update { it.copy(statusMessage = msg) }
        }
    }

    fun openLocalPdf(path: String) {
        val res = container.backupManager.openLocalPdf(path)
        if (res.isFailure) {
            overlays.update { it.copy(statusMessage = "No se encontró un visor PDF o el archivo no existe.") }
        }
    }

    fun openConvocatoriaPdfOrUrl(conv: ConvocatoriaEntity) {
        val snap = uiState.value
        val existing = repo.getExistingTrimmedPdfFile(
            fechaAdjudicacion = conv.fechaAdjudicacion,
            sha256 = conv.pdfSha256,
            explicitPath = conv.pdfLocalPath
        )
        if (existing == null) {
            overlays.update {
                it.copy(trimmedPdfViewerState = TrimmedPdfViewerState.Preparing(conv.titulo))
            }
        }
        viewModelScope.launch {
            val existingCached = repo.getExistingTrimmedPdfFile(
                fechaAdjudicacion = conv.fechaAdjudicacion,
                sha256 = conv.pdfSha256,
                explicitPath = conv.pdfLocalPath
            )
            val preTrimmedResult: TrimPdfOpenResult? = if (existingCached == null) {
                val cloudDoc = overlays.value.cloudLiveHistory?.rawDocs
                    ?.firstOrNull { it.sha256.equals(conv.pdfSha256, ignoreCase = true) }
                val cloudFetcher = fetchTrimmedPdfFromCloud
                if (cloudDoc != null &&
                    cloudDoc.hasTrimmedPdf == true &&
                    (cloudDoc.trimmedPdfChunkCount ?: 0) > 0 &&
                    cloudFetcher != null
                ) {
                    val fetched = cloudFetcher(conv.pdfSha256, cloudDoc.id.ifBlank { null })
                    fetched.getOrNull()?.let { bytes ->
                        repo.savePreTrimmedPdfToCache(
                            fechaAdjudicacion = conv.fechaAdjudicacion,
                            sha256 = conv.pdfSha256,
                            pdfBytes = bytes,
                            fallbackPageCount = cloudDoc.trimmedPdfPageCount ?: conv.pdfPageCount.coerceAtLeast(1)
                        )
                    }
                } else {
                    null
                }
            } else {
                null
            }

            val finalResult: TrimPdfOpenResult = if (preTrimmedResult is TrimPdfOpenResult.Ready) {
                preTrimmedResult
            } else {
                val hintPages = (snap.allPlazas + snap.adjudicatedPlazas)
                    .filter { it.plaza.convocatoriaId == conv.id && it.plaza.pdfPage >= 1 }
                    .map { it.plaza.pdfPage }
                    .distinct()
                repo.prepareTrimmedPdfForConvocatoria(conv, hintPages)
            }

            when (finalResult) {
                is TrimPdfOpenResult.Ready -> {
                    val usage = repo.getStorageUsage()
                    val trimmedMap = repo.listCachedTrimmedPdfInfo()
                    overlays.update { cur ->
                        val cancelledByUser = existing == null && cur.trimmedPdfViewerState is TrimmedPdfViewerState.Hidden
                        cur.copy(
                            storageUsage = usage,
                            cachedTrimmedBySha = trimmedMap,
                            trimmedPdfViewerState = if (cancelledByUser) {
                                TrimmedPdfViewerState.Hidden
                            } else {
                                TrimmedPdfViewerState.Ready(
                                    file = finalResult.file,
                                    titulo = conv.titulo,
                                    savedPageCount = finalResult.savedPageCount,
                                    totalSourcePages = finalResult.totalSourcePages,
                                    fromCache = finalResult.fromCache
                                )
                            }
                        )
                    }
                }
                is TrimPdfOpenResult.Unavailable -> {
                    overlays.update { cur ->
                        cur.copy(
                            trimmedPdfViewerState = TrimmedPdfViewerState.Hidden,
                            statusMessage = finalResult.message
                        )
                    }
                }
            }
        }
    }

    fun closeTrimmedPdfViewer() {
        overlays.update { it.copy(trimmedPdfViewerState = TrimmedPdfViewerState.Hidden) }
    }

    fun shareTrimmedPdfFile(file: File, title: String) {
        if (!file.exists()) {
            overlays.update { it.copy(statusMessage = "El PDF recortado ya no existe en el dispositivo.") }
            return
        }
        try {
            container.backupManager.shareFile(file, "application/pdf", "Compartir $title")
        } catch (_: Exception) {
            overlays.update { it.copy(statusMessage = "No se pudo compartir el PDF.") }
        }
    }

    fun openTrimmedPdfExternal(file: File) {
        openLocalPdf(file.absolutePath)
    }

    fun shareLocalPdf(path: String, title: String) {
        val file = java.io.File(path)
        if (!file.exists()) {
            overlays.update { it.copy(statusMessage = "El PDF guardado ya no existe en el dispositivo.") }
            return
        }
        try {
            container.backupManager.shareFile(file, "application/pdf", "Compartir $title")
        } catch (_: Exception) {
            overlays.update { it.copy(statusMessage = "No se pudo compartir el PDF.") }
        }
    }

    fun syncGeoCatalogs() {
        if (overlays.value.isSyncingGeo) return
        overlays.update { it.copy(isSyncingGeo = true, geoSyncProgress = "Iniciando búsqueda de colegios…") }
        viewModelScope.launch {
            val (centrosRes, barriosRes) = repo.syncGeoCatalogs { progressText ->
                overlays.update { it.copy(geoSyncProgress = progressText) }
            }
            val polys = withContext(Dispatchers.IO) { container.geoSync.loadCachedBarrios() }
            overlays.update {
                it.copy(
                    isSyncingGeo = false,
                    geoSyncProgress = null,
                    barriosPolygons = polys,
                    statusMessage = "${centrosRes.message} ${barriosRes.message}"
                )
            }
        }
    }

    fun saveManualGeo(codigo: String, lat: Double?, lon: Double?, barrio: String?, distrito: String?) {
        viewModelScope.launch {
            repo.updateCentroManualGeo(codigo, lat, lon, barrio, distrito)
            overlays.update {
                it.copy(
                    selectedCentro = null,
                    statusMessage = "Ubicación y barrio guardados manualmente para $codigo."
                )
            }
        }
    }

    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        viewModelScope.launch {
            val before = container.prefs.getCurrent()
            container.prefs.update(transform)
            val after = container.prefs.getCurrent()
            if (!before.keepOnlyLatestLocalPdf && after.keepOnlyLatestLocalPdf) {
                repo.pruneOldLocalPdfs(keepLatest = 1)
                refreshStorageUsage()
            }
            if (before.notifyOnNewDocument != after.notifyOnNewDocument ||
                before.notifyOnResolucion != after.notifyOnResolucion
            ) {
                com.example.data.notifications.FcmTopicManager.syncTopics(
                    notifyOnOferta = after.notifyOnNewDocument,
                    notifyOnResolucion = after.notifyOnResolucion
                )
            }
            MonitoringScheduler.syncSchedule(app)
            refreshScheduleStatus()
        }
    }

    fun toggleEspecialidad(item: EspecialidadEquivalenciaEntity, enabled: Boolean) {
        viewModelScope.launch {
            repo.updateEspecialidad(item.copy(enabled = enabled))
            overlays.update { it.copy(statusMessage = "Código ${item.codigo} ${if (enabled) "activado" else "desactivado"}.") }
        }
    }

    fun addManualHoliday(isoDate: String, nombre: String) {
        val year = isoDate.take(4).toIntOrNull() ?: 2026
        viewModelScope.launch {
            repo.upsertFestivo(
                FestivoEntity(
                    fecha = isoDate,
                    nombre = nombre.trim().ifBlank { "Festivo manual" },
                    ambito = "MANUAL",
                    anio = year,
                    enabled = true,
                    fuente = "Añadido manualmente por el usuario"
                )
            )
            refreshScheduleStatus()
            overlays.update { it.copy(statusMessage = "Festivo $isoDate guardado.") }
        }
    }

    fun toggleHoliday(festivo: FestivoEntity, enabled: Boolean) {
        viewModelScope.launch {
            repo.upsertFestivo(festivo.copy(enabled = enabled))
            refreshScheduleStatus()
        }
    }

    fun deleteHoliday(fecha: String) {
        viewModelScope.launch {
            repo.deleteFestivo(fecha)
            refreshScheduleStatus()
        }
    }

    fun sendTestNotification() {
        val silent = uiState.value.preferences.silentMode
        val ok = container.notificationHelper.sendTestNotification(silent)
        overlays.update {
            it.copy(
                statusMessage = if (ok) "Notificación de prueba enviada." else "Activa el permiso de notificaciones en los ajustes del sistema."
            )
        }
    }

    fun exportCsv() {
        viewModelScope.launch {
            val file = repo.exportCsvToCache(uiState.value.filteredPlazas)
            container.backupManager.shareFile(file, "text/csv", "Exportar CSV de plazas")
        }
    }

    fun exportBackupJson() {
        viewModelScope.launch {
            val file = repo.exportBackupJsonToCache()
            container.backupManager.shareFile(file, "application/json", "Guardar copia de seguridad JSON")
        }
    }

    fun previewBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) {
                try {
                    app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                } catch (_: Exception) {
                    null
                }
            }
            if (raw.isNullOrBlank()) {
                overlays.update { it.copy(statusMessage = "No se pudo leer el archivo JSON.") }
                return@launch
            }
            when (val res = container.backupManager.validateBackupJson(raw)) {
                is BackupValidationResult.Valid -> overlays.update { it.copy(pendingBackupPreview = res) }
                is BackupValidationResult.Invalid -> overlays.update { it.copy(statusMessage = res.message) }
            }
        }
    }

    fun cancelBackupRestore() {
        overlays.update { it.copy(pendingBackupPreview = null) }
    }

    fun confirmBackupRestore() {
        val preview = overlays.value.pendingBackupPreview ?: return
        overlays.update { it.copy(pendingBackupPreview = null, isProcessingPdf = true) }
        viewModelScope.launch {
            val res = container.backupManager.restoreFromValidatedJson(preview.rawJson)
            overlays.update {
                it.copy(
                    isProcessingPdf = false,
                    statusMessage = res.fold(
                        onSuccess = { s -> "Copia restaurada: ${s.convocatorias} convocatorias y ${s.plazas} plazas." },
                        onFailure = { e -> "Error restaurando copia: ${e.message}" }
                    )
                )
            }
            refreshScheduleStatus()
        }
    }

    fun checkUpdateOnAppOpen() {
        if (autoUpdateCheckAttempted) return
        autoUpdateCheckAttempted = true
        runAutomaticUpdateCheck(minIntervalMs = 0L)
    }

    fun checkUpdateOnResume() {
        if (!autoUpdateCheckAttempted) {
            checkUpdateOnAppOpen()
            return
        }
        runAutomaticUpdateCheck(minIntervalMs = 10L * 60L * 1000L)
    }

    private fun runAutomaticUpdateCheck(minIntervalMs: Long) {
        val currentUi = overlays.value.updateState
        if (currentUi !is UpdateUiState.Idle && currentUi !is UpdateUiState.UpToDate) return
        val now = System.currentTimeMillis()
        if (minIntervalMs > 0L && now - lastAutoUpdateCheckMs < minIntervalMs) return
        lastAutoUpdateCheckMs = now
        viewModelScope.launch {
            val prefs = container.prefs.getCurrent()
            if (!prefs.autoCheckUpdates) return@launch
            val source = prefs.updateSourceUrl.trim().ifBlank { AppUpdater.DEFAULT_UPDATE_SOURCE }
            checkForAppUpdate(manual = false, sourceOverride = source)
        }
    }

    fun checkForAppUpdate(manual: Boolean, sourceOverride: String? = null) {
        viewModelScope.launch {
            val prefs = container.prefs.getCurrent()
            val rawSource = (sourceOverride ?: prefs.updateSourceUrl).trim()
            val source = if (!manual && rawSource.isBlank()) AppUpdater.DEFAULT_UPDATE_SOURCE else rawSource
            if (manual) {
                overlays.update { it.copy(updateState = UpdateUiState.Checking) }
            }
            val result = AppUpdater.checkForUpdate(
                sourceInput = source,
                currentVersionCode = BuildConfig.VERSION_CODE,
                currentVersionName = BuildConfig.VERSION_NAME
            )
            if (source.isNotBlank()) {
                container.prefs.update {
                    it.copy(lastUpdateCheckEpochMs = System.currentTimeMillis())
                }
            }
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val alreadyDismissed = !manual &&
                        prefs.dismissedUpdateVersion.isNotBlank() &&
                        prefs.dismissedUpdateVersion == result.info.displayVersion
                    if (!alreadyDismissed) {
                        overlays.update { it.copy(updateState = UpdateUiState.Available(result.info)) }
                    } else {
                        overlays.update { it.copy(updateState = UpdateUiState.Idle) }
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    if (manual) {
                        overlays.update {
                            it.copy(
                                updateState = UpdateUiState.UpToDate(
                                    "Tienes la última versión (v${BuildConfig.VERSION_NAME})."
                                )
                            )
                        }
                    } else {
                        overlays.update { it.copy(updateState = UpdateUiState.Idle) }
                    }
                }
                is UpdateCheckResult.NotConfigured -> {
                    if (manual) {
                        overlays.update {
                            it.copy(
                                updateState = UpdateUiState.Error(result.message),
                                statusMessage = result.message
                            )
                        }
                    }
                }
                is UpdateCheckResult.Error -> {
                    if (manual) {
                        overlays.update {
                            it.copy(
                                updateState = UpdateUiState.Error(result.message),
                                statusMessage = result.message
                            )
                        }
                    }
                }
            }
        }
    }

    fun startUpdateDownload() {
        val info = when (val cur = overlays.value.updateState) {
            is UpdateUiState.Available -> cur.info
            is UpdateUiState.Error -> cur.info
            else -> null
        } ?: return

        overlays.update {
            it.copy(
                updateState = UpdateUiState.Downloading(
                    info = info,
                    progress = null,
                    downloadedBytes = 0L,
                    totalBytes = -1L
                )
            )
        }
        viewModelScope.launch {
            val res = AppUpdater.downloadApk(app, info) { downloaded, total ->
                val frac = if (total > 0L) downloaded.toFloat() / total.toFloat() else null
                overlays.update { ov ->
                    if (ov.updateState is UpdateUiState.Downloading) {
                        ov.copy(
                            updateState = UpdateUiState.Downloading(
                                info = info,
                                progress = frac,
                                downloadedBytes = downloaded,
                                totalBytes = total
                            )
                        )
                    } else ov
                }
            }
            res.fold(
                onSuccess = { (file, verified) ->
                    if (AppUpdater.canInstallPackages(app)) {
                        overlays.update {
                            it.copy(
                                updateState = UpdateUiState.ReadyToInstall(info, file, verified)
                            )
                        }
                    } else {
                        overlays.update {
                            it.copy(
                                updateState = UpdateUiState.NeedsPermission(info, file, verified)
                            )
                        }
                    }
                },
                onFailure = { err ->
                    overlays.update {
                        it.copy(
                            updateState = UpdateUiState.Error(
                                message = err.localizedMessage ?: "No se pudo descargar el APK.",
                                info = info
                            )
                        )
                    }
                }
            )
        }
    }

    fun openInstallUnknownSources() {
        AppUpdater.openInstallUnknownSourcesSettings(app)
    }

    fun onResumeFromSystemSettings() {
        val cur = overlays.value.updateState
        if (cur is UpdateUiState.NeedsPermission && AppUpdater.canInstallPackages(app)) {
            overlays.update {
                it.copy(
                    updateState = UpdateUiState.ReadyToInstall(
                        info = cur.info,
                        apkFile = cur.apkFile,
                        sha256Verified = cur.sha256Verified
                    )
                )
            }
        }
    }

    fun installDownloadedUpdate() {
        val cur = overlays.value.updateState
        val (info, file, verified) = when (cur) {
            is UpdateUiState.ReadyToInstall -> Triple(cur.info, cur.apkFile, cur.sha256Verified)
            is UpdateUiState.NeedsPermission -> Triple(cur.info, cur.apkFile, cur.sha256Verified)
            else -> return
        }
        if (!AppUpdater.canInstallPackages(app)) {
            overlays.update {
                it.copy(updateState = UpdateUiState.NeedsPermission(info, file, verified))
            }
            return
        }
        AppUpdater.launchApkInstaller(app, file).onFailure { err ->
            overlays.update {
                it.copy(
                    updateState = UpdateUiState.Error(
                        message = "No se pudo abrir el instalador: ${err.localizedMessage ?: "error"}",
                        info = info
                    )
                )
            }
        }
    }

    fun dismissUpdateDialog() {
        val cur = overlays.value.updateState
        val versionToDismiss = (cur as? UpdateUiState.Available)?.info?.displayVersion
        overlays.update { it.copy(updateState = UpdateUiState.Idle) }
        if (!versionToDismiss.isNullOrBlank()) {
            viewModelScope.launch {
                container.prefs.update { it.copy(dismissedUpdateVersion = versionToDismiss) }
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
