package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.example.ai.configureAppCheck
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.cloud.CloudLiveStatus
import com.example.data.cloud.CloudSyncUiState
import com.example.data.cloud.ConvocatoriaCloudDoc
import com.example.data.cloud.FirestoreSyncRepository
import com.example.data.cloud.HistoricalBatchUiState
import com.example.data.cloud.HistoricalPdfImportEngine
import com.example.ui.AppTab
import com.example.ui.MainViewModel
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.authStateFlow
import com.example.ui.auth.signOutGoogle
import com.example.ui.cloud.FirestoreCloudSyncViewModel
import com.example.ui.cloud.HistoricalImportViewModel
import com.example.ui.components.ColegioHistorySheet
import com.example.ui.components.TrimmedPdfViewerDialog
import com.example.ui.components.UpdateDialog
import com.example.ui.screens.AjustesScreen
import com.example.ui.screens.HistoricoScreen
import com.example.ui.screens.InicioScreen
import com.example.ui.screens.MapaScreen
import com.example.ui.screens.PlazasScreen
import com.example.ui.theme.PlazasDocentesCVTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mandatory Firebase App Check wiring before setContent, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            val vm: MainViewModel = viewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val lifecycleOwner = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()
            val credentialManager = remember { CredentialManager.create(this@MainActivity) }
            val currentUser by Firebase.auth.authStateFlow()
                .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

            var cloudStateSnapshot by remember {
                mutableStateOf<CloudSyncUiState<List<ConvocatoriaCloudDoc>>?>(null)
            }
            var isCloudSyncing by remember { mutableStateOf(false) }
            var uploadCloudAction by remember { mutableStateOf<(() -> Unit)?>(null) }
            var restoreCloudAction by remember { mutableStateOf<(() -> Unit)?>(null) }
            var retryLiveSyncAction by remember { mutableStateOf<(() -> Unit)?>(null) }
            var historicalStateSnapshot by remember { mutableStateOf(HistoricalBatchUiState()) }
            var startHistoricalImportAction by remember { mutableStateOf<(() -> Unit)?>(null) }
            var stopHistoricalImportAction by remember { mutableStateOf<(() -> Unit)?>(null) }
            var retryHistoricalFailedAction by remember { mutableStateOf<(() -> Unit)?>(null) }

            val activeUser = currentUser
            if (activeUser != null) {
                key(activeUser.uid) {
                    val userEmailLabel = activeUser.email ?: activeUser.displayName ?: activeUser.uid
                    val cloudVm: FirestoreCloudSyncViewModel = viewModel(
                        key = activeUser.uid,
                        factory = viewModelFactory {
                            initializer {
                                val app = checkNotNull(this[APPLICATION_KEY]) as PlazasApp
                                val firestoreDb = FirestoreSyncRepository.createMemoryOnlyFirestore(app)
                                val cloudRepo = FirestoreSyncRepository(
                                    db = firestoreDb,
                                    database = app.container.database
                                )
                                FirestoreCloudSyncViewModel(
                                    cloudRepo = cloudRepo,
                                    appRepository = app.container.repository,
                                    currentUserId = activeUser.uid
                                )
                            }
                        }
                    )
                    val observedLive by cloudVm.liveHistoryState.collectAsStateWithLifecycle()
                    val observedCloud by cloudVm.cloudConvocatoriasState.collectAsStateWithLifecycle()
                    val observedSyncing by cloudVm.isSyncing.collectAsStateWithLifecycle()
                    val observedMsg by cloudVm.syncMessage.collectAsStateWithLifecycle()

                    val histVm: HistoricalImportViewModel = viewModel(
                        key = "hist_${activeUser.uid}",
                        factory = viewModelFactory {
                            initializer {
                                val app = checkNotNull(this[APPLICATION_KEY]) as PlazasApp
                                val firestoreDb = FirestoreSyncRepository.createMemoryOnlyFirestore(app)
                                val cloudRepo = FirestoreSyncRepository(
                                    db = firestoreDb,
                                    database = app.container.database
                                )
                                HistoricalImportViewModel(
                                    application = app,
                                    importEngine = HistoricalPdfImportEngine(
                                        context = app,
                                        cloudRepo = cloudRepo
                                    ),
                                    userId = activeUser.uid
                                )
                            }
                        }
                    )
                    val observedHist by histVm.uiState.collectAsStateWithLifecycle()
                    LaunchedEffect(observedHist) { historicalStateSnapshot = observedHist }
                    DisposableEffect(histVm) {
                        startHistoricalImportAction = { histVm.startImport(onlyFailedOrPending = true) }
                        stopHistoricalImportAction = { histVm.stopImport() }
                        retryHistoricalFailedAction = { histVm.retryFailed() }
                        onDispose {
                            startHistoricalImportAction = null
                            stopHistoricalImportAction = null
                            retryHistoricalFailedAction = null
                            historicalStateSnapshot = HistoricalBatchUiState()
                        }
                    }

                    LaunchedEffect(observedLive, userEmailLabel) {
                        when (val live = observedLive) {
                            is CloudSyncUiState.Loading -> vm.updateCloudLiveState(
                                status = CloudLiveStatus.Loading,
                                history = null,
                                userEmail = userEmailLabel
                            )
                            is CloudSyncUiState.Error -> vm.updateCloudLiveState(
                                status = CloudLiveStatus.Error(live.message),
                                history = null,
                                userEmail = userEmailLabel
                            )
                            is CloudSyncUiState.Success -> vm.updateCloudLiveState(
                                status = CloudLiveStatus.Loaded(
                                    convocatoriasCount = live.data.convocatorias.size,
                                    plazasCount = live.data.plazas.size
                                ),
                                history = live.data,
                                userEmail = userEmailLabel
                            )
                        }
                    }

                    LaunchedEffect(observedCloud) { cloudStateSnapshot = observedCloud }
                    LaunchedEffect(observedSyncing) { isCloudSyncing = observedSyncing }
                    DisposableEffect(cloudVm, observedLive) {
                        uploadCloudAction = { cloudVm.uploadPendingToCloud(silent = false) }
                        restoreCloudAction = {
                            cloudVm.retryLiveSync()
                            cloudVm.restoreFromCloud(onRestored = { vm.refreshScheduleStatus() })
                        }
                        retryLiveSyncAction = {
                            if (observedLive is CloudSyncUiState.Error) {
                                cloudVm.retryLiveSync()
                            }
                        }
                        vm.setUploadParsedCallback { parsed ->
                            cloudVm.uploadParsedConvocatoria(parsed)
                        }
                        vm.setFetchTrimmedPdfCallback { sha, docId ->
                            cloudVm.downloadTrimmedPdf(sha, docId)
                        }
                        onDispose {
                            uploadCloudAction = null
                            restoreCloudAction = null
                            retryLiveSyncAction = null
                            cloudStateSnapshot = null
                            isCloudSyncing = false
                            vm.setUploadParsedCallback(null)
                            vm.setFetchTrimmedPdfCallback(null)
                        }
                    }

                    LaunchedEffect(observedMsg) {
                        val msg = observedMsg
                        if (!msg.isNullOrBlank()) {
                            snackbarHostState.showSnackbar(msg)
                            cloudVm.clearSyncMessage()
                        }
                    }
                }
            } else {
                LaunchedEffect(Unit) {
                    cloudStateSnapshot = null
                    isCloudSyncing = false
                    uploadCloudAction = null
                    restoreCloudAction = null
                    retryLiveSyncAction = null
                    historicalStateSnapshot = HistoricalBatchUiState()
                    startHistoricalImportAction = null
                    stopHistoricalImportAction = null
                    retryHistoricalFailedAction = null
                    vm.setUploadParsedCallback(null)
                    vm.updateCloudLiveState(
                        status = CloudLiveStatus.SignedOut,
                        history = null,
                        userEmail = null
                    )
                }
            }

            LaunchedEffect(Unit) {
                vm.checkUpdateOnAppOpen()
                attemptAutoSignIn(
                    context = this@MainActivity,
                    credentialManager = credentialManager,
                    onAuthSuccess = {},
                    onUnauthenticated = {},
                    scope = scope
                )
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        vm.onResumeFromSystemSettings()
                        vm.checkUpdateOnResume()
                        retryLiveSyncAction?.invoke()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val notifPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { /* handled gracefully */ }

            val backupPickerLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) vm.previewBackupFromUri(uri)
            }

            val voiceLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val spoken = result.data
                        ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                        ?.firstOrNull()
                    if (!spoken.isNullOrBlank()) {
                        vm.askAi(spoken)
                    }
                }
            }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                val app = application as? PlazasApp
                if (app != null) {
                    com.example.data.notifications.FcmTopicManager.syncFromPreferences(app.container.prefs)
                }
                when (intent?.getStringExtra("open_tab")) {
                    "PLAZAS" -> vm.selectTab(AppTab.PLAZAS)
                    "INICIO" -> vm.selectTab(AppTab.INICIO)
                }
            }

            LaunchedEffect(state.statusMessage) {
                val msg = state.statusMessage
                if (!msg.isNullOrBlank()) {
                    snackbarHostState.showSnackbar(msg)
                    vm.clearStatusMessage()
                }
            }

            PlazasDocentesCVTheme(
                themeMode = state.preferences.themeMode,
                largeText = state.preferences.textScaleLarge
            ) {
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                AppTab.entries.forEach { tab ->
                                    val selected = state.activeTab == tab
                                    val icon = when (tab) {
                                        AppTab.INICIO -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                                        AppTab.PLAZAS -> if (selected) Icons.Filled.ListAlt else Icons.Outlined.ListAlt
                                        AppTab.MAPA -> if (selected) Icons.Filled.Map else Icons.Outlined.Map
                                        AppTab.HISTORICO -> if (selected) Icons.Filled.Analytics else Icons.Outlined.Analytics
                                        AppTab.AJUSTES -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
                                    }
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { vm.selectTab(tab) },
                                        icon = { Icon(icon, contentDescription = tab.label) },
                                        label = { Text(tab.label, maxLines = 1) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (state.activeTab) {
                            AppTab.INICIO -> InicioScreen(
                                state = state,
                                onOpenTab = vm::selectTab,
                                onOpenPdfArchive = vm::openPdfArchive,
                                onSelectGlobalScope = vm::setGlobalSpecialtyScope,
                                onToggleShowAllHistory = vm::setShowAllHistory,
                                onOpenLocalPdf = vm::openLocalPdf,
                                onOpenConvocatoriaPdf = vm::openConvocatoriaPdfOrUrl,
                                onAskAi = vm::askAi,
                                onGenerateAiDocument = vm::generateAiDocument,
                                onShareAiDocument = vm::shareAiDocument,
                                onStartVoiceAsk = {
                                    val voiceIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(
                                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                        )
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
                                        putExtra(
                                            RecognizerIntent.EXTRA_PROMPT,
                                            "Pregunta sobre convocatorias, barrios o colegios…"
                                        )
                                    }
                                    try {
                                        voiceLauncher.launch(voiceIntent)
                                    } catch (_: Exception) {
                                        Toast.makeText(
                                            this@MainActivity,
                                            "No se encontró reconocimiento de voz en este dispositivo.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onToggleSpeakAi = vm::toggleSpeakAiAnswer,
                                onToggleVoiceReply = vm::toggleVoiceReplyEnabled,
                                onRunAiAction = vm::executeAiAction,
                                onDismissAi = vm::dismissAi
                            )
                            AppTab.PLAZAS -> PlazasScreen(
                                state = state,
                                onUpdateFilter = vm::updateFilter,
                                onResetFilters = vm::resetFilters,
                                onSelectPlaza = vm::openPlazaDetail,
                                onSelectColegio = vm::openColegioHistory,
                                onExportCsv = vm::exportCsv,
                                onOpenPdfForConv = { convId ->
                                    state.convocatorias.firstOrNull { it.id == convId }?.let(vm::openConvocatoriaPdfOrUrl)
                                }
                            )
                            AppTab.MAPA -> MapaScreen(
                                state = state,
                                onSyncGeo = vm::syncGeoCatalogs,
                                onOpenColegioHistory = vm::openColegioHistory,
                                onConsumeMapFocus = vm::consumeMapFocus
                            )
                            AppTab.HISTORICO -> HistoricoScreen(
                                state = state,
                                onSelectTab = vm::setHistoricoTab,
                                onOpenConvocatoriaPdf = vm::openConvocatoriaPdfOrUrl,
                                onShareLocalPdf = vm::shareLocalPdf,
                                onReprocess = vm::reprocessConvocatoria,
                                onSelectColegio = vm::openColegioHistory,
                                onSyncGeo = vm::syncGeoCatalogs
                            )
                            AppTab.AJUSTES -> AjustesScreen(
                                state = state,
                                onUpdatePrefs = vm::updatePreferences,
                                onToggleEspecialidad = vm::toggleEspecialidad,
                                onTestNotification = vm::sendTestNotification,
                                onExportCsv = vm::exportCsv,
                                onExportBackup = vm::exportBackupJson,
                                onPickRestoreBackup = { backupPickerLauncher.launch(arrayOf("application/json", "text/*")) },
                                onSyncGeo = vm::syncGeoCatalogs,
                                onCheckUpdate = { src -> vm.checkForAppUpdate(manual = true, sourceOverride = src) },
                                cloudUserEmail = activeUser?.email ?: activeUser?.displayName ?: activeUser?.uid,
                                cloudUserUid = activeUser?.uid,
                                cloudState = cloudStateSnapshot,
                                isCloudSyncing = isCloudSyncing,
                                historicalImportState = historicalStateSnapshot,
                                onStartHistoricalImport = { startHistoricalImportAction?.invoke() },
                                onStopHistoricalImport = { stopHistoricalImportAction?.invoke() },
                                onRetryHistoricalFailed = { retryHistoricalFailedAction?.invoke() },
                                onUploadToFirestore = { uploadCloudAction?.invoke() },
                                onRestoreFromFirestore = { restoreCloudAction?.invoke() },
                                onSignOutGoogle = {
                                    signOutGoogle(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onSignOutComplete = {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Cuenta de Google desconectada.")
                                            }
                                        }
                                    )
                                },
                                onCloudAuthSuccess = {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Firestore conectado con tu cuenta de Google.")
                                    }
                                },
                                onCloudAuthError = { msg ->
                                    scope.launch {
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                }
                            )
                        }
                    }
                }

                val selectedColegioCode = state.selectedColegioCodigo
                if (selectedColegioCode != null) {
                    val colegioSummary = state.colegios.firstOrNull { it.codigo == selectedColegioCode }
                    if (colegioSummary != null) {
                        val colegioPlazas = state.scopedPlazas.filter {
                            it.plaza.centroCodigo == selectedColegioCode ||
                                (it.plaza.centroCodigo.isBlank() && it.plaza.centroNombre == selectedColegioCode)
                        }
                        val centroEntity = state.centros.firstOrNull { it.codigo == selectedColegioCode }
                        val schoolPersistence = remember(state.persistenceMetricsByKey, selectedColegioCode) {
                            com.example.data.pdf.PlazaPersistenceAnalyzer.summarizeBySchool(
                                metrics = state.persistenceMetricsByKey.values.toList(),
                                centroCodigo = selectedColegioCode
                            )
                        }
                        BackHandler { vm.openColegioHistory(null) }
                        ColegioHistorySheet(
                            colegio = colegioSummary,
                            plazas = colegioPlazas,
                            centroEntity = centroEntity,
                            persistenceSummary = schoolPersistence,
                            persistenceMetricsByKey = state.persistenceMetricsByKey,
                            onDismiss = { vm.openColegioHistory(null) },
                            onOpenMap = vm::focusCentroOnMap,
                            onOpenPdfForConv = { convId ->
                                state.convocatorias.firstOrNull { it.id == convId }?.let(vm::openConvocatoriaPdfOrUrl)
                            }
                        )
                    }
                }

                TrimmedPdfViewerDialog(
                    state = state.trimmedPdfViewerState,
                    onDismiss = vm::closeTrimmedPdfViewer,
                    onSharePdf = vm::shareTrimmedPdfFile,
                    onOpenExternal = vm::openTrimmedPdfExternal
                )

                val pendingBackup = state.pendingBackupPreview
                if (pendingBackup != null) {
                    AlertDialog(
                        onDismissRequest = vm::cancelBackupRestore,
                        title = { Text("Confirmar restauración") },
                        text = {
                            Text(
                                "La copia de seguridad es válida (esquema v${pendingBackup.summary.version}):\n" +
                                    "• ${pendingBackup.summary.convocatorias} convocatorias\n" +
                                    "• ${pendingBackup.summary.plazas} plazas\n" +
                                    "• ${pendingBackup.summary.centros} centros\n" +
                                    "• ${pendingBackup.summary.especialidades} especialidades\n" +
                                    "• ${pendingBackup.summary.festivos} festivos\n\n" +
                                    "Se reemplazarán las convocatorias y plazas actuales."
                            )
                        },
                        confirmButton = {
                            Button(onClick = vm::confirmBackupRestore) { Text("Restaurar") }
                        },
                        dismissButton = {
                            TextButton(onClick = vm::cancelBackupRestore) { Text("Cancelar") }
                        }
                    )
                }

                UpdateDialog(
                    state = state.updateState,
                    onStartDownload = vm::startUpdateDownload,
                    onInstall = vm::installDownloadedUpdate,
                    onGrantPermission = vm::openInstallUnknownSources,
                    onDismiss = vm::dismissUpdateDialog
                )
            }
        }
    }
}
