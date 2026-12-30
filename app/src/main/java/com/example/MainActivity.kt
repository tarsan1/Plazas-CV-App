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
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppTab
import com.example.ui.MainViewModel
import com.example.ui.components.CentroGeoEditorDialog
import com.example.ui.components.ColegioHistorySheet
import com.example.ui.components.UpdateDialog
import com.example.ui.screens.AjustesScreen
import com.example.ui.screens.HistoricoScreen
import com.example.ui.screens.InicioScreen
import com.example.ui.screens.MapaScreen
import com.example.ui.screens.PlazasScreen
import com.example.ui.theme.PlazasDocentesCVTheme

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

            LaunchedEffect(Unit) {
                vm.checkUpdateOnAppOpen()
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        vm.onResumeFromSystemSettings()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val notifPermLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { /* handled gracefully */ }

            val pdfPickerLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) vm.importPdf(uri)
            }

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
                if (intent?.getStringExtra("open_tab") == "PLAZAS") {
                    vm.selectTab(AppTab.PLAZAS)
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
                        NavigationBar {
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
                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                )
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
                                onCheckNow = vm::checkNow,
                                onImportPdf = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                                onOpenTab = vm::selectTab,
                                onOpenPdfArchive = vm::openPdfArchive,
                                onSelectGlobalScope = vm::setGlobalSpecialtyScope,
                                onOpenLocalPdf = vm::openLocalPdf,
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
                                    val path = state.convocatorias.firstOrNull { it.id == convId }?.pdfLocalPath
                                    if (!path.isNullOrBlank()) vm.openLocalPdf(path)
                                }
                            )
                            AppTab.MAPA -> MapaScreen(
                                state = state,
                                onSyncGeo = vm::syncGeoCatalogs,
                                onSelectCentro = vm::openCentroEditor,
                                onOpenColegioHistory = vm::openColegioHistory,
                                onConsumeMapFocus = vm::consumeMapFocus
                            )
                            AppTab.HISTORICO -> HistoricoScreen(
                                state = state,
                                onSelectTab = vm::setHistoricoTab,
                                onOpenLocalPdf = vm::openLocalPdf,
                                onShareLocalPdf = vm::shareLocalPdf,
                                onReprocess = vm::reprocessConvocatoria,
                                onSelectColegio = vm::openColegioHistory
                            )
                            AppTab.AJUSTES -> AjustesScreen(
                                state = state,
                                onUpdatePrefs = vm::updatePreferences,
                                onToggleEspecialidad = vm::toggleEspecialidad,
                                onAddHoliday = vm::addManualHoliday,
                                onToggleHoliday = vm::toggleHoliday,
                                onDeleteHoliday = vm::deleteHoliday,
                                onTestNotification = vm::sendTestNotification,
                                onExportCsv = vm::exportCsv,
                                onExportBackup = vm::exportBackupJson,
                                onPickRestoreBackup = { backupPickerLauncher.launch(arrayOf("application/json", "text/*")) },
                                onSyncGeo = vm::syncGeoCatalogs,
                                onCheckUpdate = { src -> vm.checkForAppUpdate(manual = true, sourceOverride = src) }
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
                        BackHandler { vm.openColegioHistory(null) }
                        ColegioHistorySheet(
                            colegio = colegioSummary,
                            plazas = colegioPlazas,
                            centroEntity = centroEntity,
                            onDismiss = { vm.openColegioHistory(null) },
                            onOpenMap = vm::focusCentroOnMap,
                            onEditLocation = vm::openCentroEditor,
                            onOpenPdfForConv = { convId ->
                                val path = state.convocatorias.firstOrNull { it.id == convId }?.pdfLocalPath
                                if (!path.isNullOrBlank()) vm.openLocalPdf(path)
                            }
                        )
                    }
                }

                val editingCentro = state.selectedCentro
                if (editingCentro != null) {
                    BackHandler { vm.openCentroEditor(null) }
                    CentroGeoEditorDialog(
                        centro = editingCentro,
                        onDismiss = { vm.openCentroEditor(null) },
                        onSave = { lat, lon, barrio, distrito ->
                            vm.saveManualGeo(editingCentro.codigo, lat, lon, barrio, distrito)
                        }
                    )
                }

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
