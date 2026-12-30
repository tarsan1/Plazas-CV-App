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
import com.example.data.SyncCheckOutcome
import com.example.data.backup.BackupValidationResult
import com.example.data.db.CentroEntity
import com.example.data.db.CheckLogEntity
import com.example.data.db.ConvocatoriaEntity
import com.example.data.db.EspecialidadEquivalenciaEntity
import com.example.data.db.FestivoEntity
import com.example.data.db.NotificationLogEntity
import com.example.data.db.PlazaConCentro
import com.example.data.geo.BarrioPolygon
import com.example.data.holidays.WindowCheckResult
import android.content.Intent
import com.example.data.model.AppPreferences
import com.example.data.model.ColegioSummary
import com.example.data.model.GlobalSpecialtyScope
import com.example.data.model.HistoricalSummary
import com.example.data.model.PlazaFilter
import com.example.data.model.PlazaTypes
import com.example.data.model.StorageUsageSummary
import com.example.data.pdf.PlazaFilterEngine
import com.example.data.pdf.StatsCalculator
import com.example.data.update.AppUpdater
import com.example.data.update.UpdateCheckResult
import com.example.data.update.UpdateUiState
import com.example.monitor.MonitoringScheduler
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
    val allPlazas: List<PlazaConCentro> = emptyList(),
    val scopedPlazas: List<PlazaConCentro> = emptyList(),
    val filteredPlazas: List<PlazaConCentro> = emptyList(),
    val centros: List<CentroEntity> = emptyList(),
    val colegios: List<ColegioSummary> = emptyList(),
    val historicoInitialTab: Int = 0,
    val barriosPolygons: List<BarrioPolygon> = emptyList(),
    val especialidades: List<EspecialidadEquivalenciaEntity> = emptyList(),
    val festivos: List<FestivoEntity> = emptyList(),
    val checkLogs: List<CheckLogEntity> = emptyList(),
    val notificationLogs: List<NotificationLogEntity> = emptyList(),
    val filter: PlazaFilter = PlazaFilter(),
    val summary: HistoricalSummary = HistoricalSummary(),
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
    val updateState: UpdateUiState = UpdateUiState.Idle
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
    val updateState: UpdateUiState = UpdateUiState.Idle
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

    private val overlays = MutableStateFlow(LocalOverlays())

    private val dbFlowA = combine(
        container.prefs.preferences,
        db.convocatoriaDao().observeAll(),
        db.plazaDao().observeVisibleWithCentro(),
        db.centroDao().observeAll()
    ) { prefs, convs, plazas, centros ->
        Quad(prefs, convs, plazas, centros)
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
        val latestDate = a.second.firstOrNull { it.isActiveVersion }?.fechaAdjudicacion
        val scopeGroup = a.first.globalSpecialtyScope.groupName
        val scopedPlazas = if (scopeGroup == null) {
            a.third
        } else {
            a.third.filter { it.plaza.especialidadGrupo == scopeGroup }
        }
        val filtered = PlazaFilterEngine.filterAndSort(scopedPlazas, ov.filter, latestDate)
        val summary = StatsCalculator.calculate(filtered)
        val colegios = buildColegioSummaries(scopedPlazas, a.fourth)

        MainUiState(
            activeTab = ov.activeTab,
            preferences = a.first,
            convocatorias = a.second,
            allPlazas = a.third,
            scopedPlazas = scopedPlazas,
            filteredPlazas = filtered,
            centros = a.fourth,
            colegios = colegios,
            historicoInitialTab = ov.historicoInitialTab,
            barriosPolygons = ov.barriosPolygons,
            especialidades = b.first,
            festivos = b.second,
            checkLogs = b.third,
            notificationLogs = b.fourth,
            filter = ov.filter,
            summary = summary,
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
            updateState = ov.updateState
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

    private fun buildColegioSummaries(
        plazas: List<PlazaConCentro>,
        centros: List<CentroEntity>
    ): List<ColegioSummary> {
        val centrosByCode = centros.associateBy { it.codigo }
        val grouped = plazas.groupBy { it.plaza.centroCodigo.ifBlank { it.plaza.centroNombre } }
        return grouped.map { (code, items) ->
            val first = items.first().plaza
            val c = centrosByCode[first.centroCodigo] ?: items.first().centro
            ColegioSummary(
                codigo = first.centroCodigo.ifBlank { code },
                nombre = (c?.nombre?.ifBlank { first.centroNombre }) ?: first.centroNombre,
                localidad = (c?.localidad?.ifBlank { first.localidad }) ?: first.localidad,
                pedania = first.pedania.ifBlank { c?.pedania.orEmpty() },
                provincia = (c?.provincia?.ifBlank { first.provincia }) ?: first.provincia,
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
        if (tab == AppTab.MAPA && !autoGeoSyncAttempted) {
            val missingAny = uiState.value.centros.any { it.latitud == null || it.longitud == null }
            if (missingAny && uiState.value.centros.isNotEmpty()) {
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

    fun openPdfArchive() {
        overlays.update { it.copy(activeTab = AppTab.HISTORICO, historicoInitialTab = 1) }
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
                val basePlazas = if (activeScope == GlobalSpecialtyScope.TODAS) snap.allPlazas else snap.scopedPlazas
                "FILTRO_GLOBAL_APP_ACTIVO: ${activeScope.fullLabel}\n" +
                    PlazaDataContextBuilder.buildContextSnapshot(
                        question = question,
                        convocatorias = snap.convocatorias,
                        allPlazas = basePlazas,
                        colegios = snap.colegios,
                        centros = snap.centros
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
                "FILTRO_GLOBAL_APP_ACTIVO: ${activeScope.fullLabel} (nota: usa todo el histórico disponible si el usuario pide otra especialidad o compara varias).\n" +
                    PlazaDataContextBuilder.buildContextSnapshot(
                        question = request,
                        convocatorias = snap.convocatorias,
                        allPlazas = snap.allPlazas,
                        colegios = snap.colegios,
                        centros = snap.centros,
                        forDocument = true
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
            val outcome = repo.checkOfficialWebsite(trigger = "MANUAL", bypassSchedule = true)
            val msg = when (outcome) {
                is SyncCheckOutcome.NewPublication ->
                    "Nueva publicación guardada: ${outcome.addedPlazas} plazas de las 4 especialidades."
                is SyncCheckOutcome.UpdatedPublication ->
                    "PDF actualizado: +${outcome.added} nuevas, ${outcome.modified} modificadas, ${outcome.removed} retiradas."
                is SyncCheckOutcome.NoChanges -> outcome.message
                is SyncCheckOutcome.Skipped -> outcome.reason
                is SyncCheckOutcome.Error -> outcome.message
            }
            overlays.update { it.copy(isCheckingWeb = false, statusMessage = msg) }
            refreshStorageUsage()
            if (outcome is SyncCheckOutcome.NewPublication || outcome is SyncCheckOutcome.UpdatedPublication) {
                syncGeoCatalogs()
            }
            refreshScheduleStatus()
        }
    }

    fun importPdf(uri: Uri) {
        if (overlays.value.isProcessingPdf) return
        overlays.update { it.copy(isProcessingPdf = true) }
        viewModelScope.launch {
            val outcome = repo.importPdfFromUri(uri)
            val msg = when (outcome) {
                is SyncCheckOutcome.NewPublication ->
                    "PDF importado: ${outcome.addedPlazas} plazas (120, 121, 128, 153, 156)."
                is SyncCheckOutcome.UpdatedPublication ->
                    "Versión importada: +${outcome.added} nuevas, ${outcome.modified} modificadas."
                is SyncCheckOutcome.NoChanges -> outcome.message
                is SyncCheckOutcome.Skipped -> outcome.reason
                is SyncCheckOutcome.Error -> outcome.message
            }
            overlays.update { it.copy(isProcessingPdf = false, statusMessage = msg) }
            refreshStorageUsage()
            if (outcome is SyncCheckOutcome.NewPublication || outcome is SyncCheckOutcome.UpdatedPublication) {
                syncGeoCatalogs()
            }
        }
    }

    fun reprocessConvocatoria(convocatoriaId: Long) {
        overlays.update { it.copy(isProcessingPdf = true) }
        viewModelScope.launch {
            val outcome = repo.reprocessConvocatoriaFromLocalPdf(convocatoriaId)
            val msg = when (outcome) {
                is SyncCheckOutcome.NewPublication ->
                    "Reprocesado completado: ${outcome.addedPlazas} plazas (solo 120, 121, 128, 153, 156)."
                is SyncCheckOutcome.Error -> outcome.message
                else -> "Reprocesado completado."
            }
            overlays.update { it.copy(isProcessingPdf = false, statusMessage = msg) }
            refreshStorageUsage()
        }
    }

    fun refreshStorageUsage() {
        viewModelScope.launch {
            val usage = repo.getStorageUsage()
            overlays.update { it.copy(storageUsage = usage) }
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
        val localPath = conv.pdfLocalPath.trim()
        if (localPath.isNotEmpty() && java.io.File(localPath).exists()) {
            openLocalPdf(localPath)
            return
        }
        val remoteUrl = conv.pdfUrl.trim()
        if (remoteUrl.startsWith("https://", ignoreCase = true)) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(remoteUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                app.startActivity(intent)
            } catch (_: Exception) {
                overlays.update { it.copy(statusMessage = "No se pudo abrir el enlace oficial del PDF.") }
            }
        } else {
            overlays.update {
                it.copy(statusMessage = "Este PDF se limpió del móvil para ahorrar espacio.")
            }
        }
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
