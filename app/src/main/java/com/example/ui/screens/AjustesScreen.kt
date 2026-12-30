package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.cloud.CloudLiveStatus
import com.example.data.cloud.CloudSyncUiState
import com.example.data.cloud.ConvocatoriaCloudDoc
import com.example.data.cloud.HistoricalBatchUiState
import com.example.data.db.EspecialidadEquivalenciaEntity
import com.example.data.holidays.MadridTime
import com.example.data.model.AppPreferences
import com.example.data.model.SpecialtyGroup
import com.example.data.model.ThemeMode
import com.example.data.update.UpdateUiState
import com.example.ui.MainUiState
import com.example.ui.auth.GoogleSignInButton
import com.example.ui.components.appCardBorder
import com.example.ui.components.appCardColors
import com.example.ui.components.appCardElevation
import com.example.ui.theme.errorAccentColor
import com.example.ui.theme.vacanteColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AjustesScreen(
    state: MainUiState,
    onUpdatePrefs: ((AppPreferences) -> AppPreferences) -> Unit,
    onToggleEspecialidad: (EspecialidadEquivalenciaEntity, Boolean) -> Unit,
    onTestNotification: () -> Unit,
    onExportCsv: () -> Unit,
    onExportBackup: () -> Unit,
    onPickRestoreBackup: () -> Unit,
    onSyncGeo: () -> Unit = {},
    onCheckUpdate: (String) -> Unit = {},
    cloudUserEmail: String? = null,
    cloudUserUid: String? = null,
    cloudState: CloudSyncUiState<List<ConvocatoriaCloudDoc>>? = null,
    isCloudSyncing: Boolean = false,
    historicalImportState: HistoricalBatchUiState = HistoricalBatchUiState(),
    onStartHistoricalImport: () -> Unit = {},
    onStopHistoricalImport: () -> Unit = {},
    onRetryHistoricalFailed: () -> Unit = {},
    onUploadToFirestore: () -> Unit = {},
    onRestoreFromFirestore: () -> Unit = {},
    onSignOutGoogle: () -> Unit = {},
    onCloudAuthSuccess: () -> Unit = {},
    onCloudAuthError: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val p = state.preferences
    var updateSourceDraft by remember(p.updateSourceUrl) { mutableStateOf(p.updateSourceUrl) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Google account & live Firestore database (required to load data)
        item {
            SettingsCard("Cuenta de Google y base de datos") {
                Text(
                    "Inicia sesión con tu cuenta de Google para cargar todo el histórico de convocatorias y plazas (solo 120, 121, 128 y 153) directamente desde Firebase Firestore en memoria RAM, sin guardarlas en el teléfono.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (cloudUserEmail == null) {
                    val signingSha1 = remember(context) { com.example.ui.auth.readAppSigningSha1(context) }
                    GoogleSignInButton(
                        label = "Iniciar sesión con Google",
                        onAuthSuccess = onCloudAuthSuccess,
                        onAuthError = onCloudAuthError
                    )
                    if (!signingSha1.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val isExpectedKey = signingSha1.equals("CF:02:D2:09:0D:38:7A:8D:A8:F1:42:D9:27:A5:6E:06:0D:35:E6:3A", ignoreCase = true)
                        Text(
                            text = if (isExpectedKey) {
                                "Firma SHA-1 del APK: $signingSha1 (OK, coincide con Firebase)"
                            } else {
                                "Firma SHA-1 del APK: $signingSha1 (AVISO: no coincide con Firebase; compila la v1.4)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (isExpectedKey) MaterialTheme.colorScheme.onSurfaceVariant else errorAccentColor()
                        )
                    }
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.CloudDone,
                                    contentDescription = null,
                                    tint = vacanteColor(),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "Conectada: $cloudUserEmail",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (!cloudUserUid.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "UID (FIREBASE_TARGET_UID): $cloudUserUid",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("FIREBASE_TARGET_UID", cloudUserUid))
                                            Toast.makeText(context, "UID copiado al portapapeles", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.testTag("copy_uid_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copiar UID de Google",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            when (val live = state.cloudLiveStatus) {
                                is CloudLiveStatus.Loading -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Text(
                                            "Descargando el histórico en memoria RAM…",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                is CloudLiveStatus.Error -> {
                                    Text(
                                        live.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = errorAccentColor()
                                    )
                                }
                                is CloudLiveStatus.Loaded -> {
                                    Text(
                                        "Cargadas en memoria: ${live.convocatoriasCount} convocatorias (${live.plazasCount} plazas de las 4 especialidades)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                is CloudLiveStatus.SignedOut -> Unit
                            }
                            when (cloudState) {
                                is CloudSyncUiState.Error -> {
                                    Text(
                                        cloudState.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = errorAccentColor()
                                    )
                                }
                                is CloudSyncUiState.Success -> {
                                    val totalCloudPlazas = cloudState.data.sumOf { it.matchingRowsExtracted }
                                    Text(
                                        "Guardadas en tu Firestore: ${cloudState.data.size} convocatorias ($totalCloudPlazas plazas)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                is CloudSyncUiState.Loading, null -> Unit
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    ToggleRow(
                        title = "Guardar automáticamente en Firestore",
                        subtitle = "Cada vez que entre una convocatoria nueva, la sube por lotes a Firestore sin gastar apenas cuota gratuita.",
                        checked = p.autoFirestoreBackup,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(autoFirestoreBackup = v) } }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onUploadToFirestore,
                            enabled = !isCloudSyncing,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("firestore_upload_button")
                        ) {
                            if (isCloudSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Subir")
                        }
                        FilledTonalButton(
                            onClick = onRestoreFromFirestore,
                            enabled = !isCloudSyncing,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("firestore_restore_button")
                        ) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restaurar")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onSignOutGoogle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("google_sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Desconectar cuenta de Google")
                    }
                }
            }
        }

        // 1b. Historical 2020-2026 AI PDF importer (146 official Maestros URLs)
        item {
            HistoricalImportCard(
                state = historicalImportState,
                isSignedIn = cloudUserEmail != null,
                onStartImport = onStartHistoricalImport,
                onStopImport = onStopHistoricalImport,
                onRetryFailed = onRetryHistoricalFailed
            )
        }

        // 2. Notifications
        item {
            SettingsCard("Notificaciones") {
                ToggleRow(
                    title = "Avisar de nuevos documentos con plazas",
                    subtitle = "Desactívalo si no quieres recibir notificaciones cuando se publique un nuevo listado.",
                    checked = p.notifyOnNewDocument,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(notifyOnNewDocument = v) } },
                    switchModifier = Modifier.testTag("toggle_notify_new_document")
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    "Avisar para estas especialidades",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (p.notifyOnNewDocument) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpecialtyGroup.entries.forEach { g ->
                        FilterChip(
                            enabled = p.notifyOnNewDocument,
                            selected = g.name in p.notifiedSpecialties,
                            onClick = {
                                onUpdatePrefs { cur ->
                                    val next = if (g.name in cur.notifiedSpecialties) cur.notifiedSpecialties - g.name else cur.notifiedSpecialties + g.name
                                    cur.copy(notifiedSpecialties = next)
                                }
                            },
                            label = { Text(g.shortLabel) }
                        )
                    }
                }
                ToggleRow(
                    title = "Avisar de versiones actualizadas",
                    subtitle = "Notifica si el PDF del mismo día cambia de contenido.",
                    checked = p.notifyOnUpdatedVersion,
                    enabled = p.notifyOnNewDocument,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(notifyOnUpdatedVersion = v) } }
                )
                ToggleRow(
                    title = "Avisos silenciosos",
                    subtitle = "Sin sonido ni vibración.",
                    checked = p.silentMode,
                    enabled = p.notifyOnNewDocument,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(silentMode = v) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = onTestNotification,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("test_notification_button")
                ) {
                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Enviar notificación de prueba")
                }
            }
        }

        // 3. Appearance & Accessibility
        item {
            SettingsCard("Apariencia y accesibilidad") {
                Text("Tema", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = p.themeMode == mode,
                            onClick = { onUpdatePrefs { it.copy(themeMode = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }
                ToggleRow(
                    title = "Texto más grande",
                    subtitle = "Aumenta la legibilidad de tarjetas y listados.",
                    checked = p.textScaleLarge,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(textScaleLarge = v) } }
                )
            }
        }

        // 4. Specialty Equivalences
        item {
            SettingsCard("Especialidades activas (Maestros)") {
                Text(
                    "Esta app filtra exclusivamente las 4 especialidades oficiales de Maestros: 120 (Infantil), 121 (Inglés), 128 (Primaria) y 153 (FPA - Maestros). El resto de códigos quedan excluidos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                state.especialidades.forEach { esp ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${esp.codigo} · ${esp.nombreOficial}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("${esp.cuerpoEsperado} → ${esp.grupo}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = esp.enabled,
                            onCheckedChange = { onToggleEspecialidad(esp, it) }
                        )
                    }
                }
            }
        }

        // 5. Backup & Exports
        item {
            SettingsCard("Copias de seguridad y exportación") {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = onExportBackup,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("export_backup_button")
                    ) {
                        Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copia JSON")
                    }
                    OutlinedButton(
                        onClick = onPickRestoreBackup,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("restore_backup_button")
                    ) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restaurar")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onExportCsv,
                    enabled = state.filteredPlazas.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Exportar plazas filtradas a CSV")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onSyncGeo,
                    enabled = !state.isSyncingGeo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isSyncingGeo) "Sincronizando colegios…" else "Sincronizar ubicaciones de colegios")
                }
                Text(
                    "Obtiene coordenadas y barrios automáticamente desde GVA Dades Obertes, Open Data València, ICV y OpenStreetMap Nominatim (sin claves API ni pagos).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        // 7. Recent Check Logs
        item {
            SettingsCard("Registro de comprobaciones (${state.checkLogs.size})") {
                if (state.checkLogs.isEmpty()) {
                    Text("Aún no hay registros.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    state.checkLogs.take(15).forEach { log ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                "${MadridTime.formatDateTime(log.timestampMillis)} · ${log.trigger} · ${log.result}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(log.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // 7b. App self-updates (GitHub Releases / HTTPS JSON — 100% free)
        item {
            SettingsCard("Actualizaciones de la app") {
                Text(
                    "Versión instalada: v${BuildConfig.VERSION_NAME} (código ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                ToggleRow(
                    title = "Comprobar al abrir la app",
                    subtitle = "Si publicas una versión nueva, avisará y permitirá actualizar sin perder datos.",
                    checked = p.autoCheckUpdates,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(autoCheckUpdates = v) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = updateSourceDraft,
                    onValueChange = { updateSourceDraft = it },
                    label = { Text("Repo GitHub o URL HTTPS version.json") },
                    placeholder = { Text("usuario/repo o https://…/version.json") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("update_source_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onUpdatePrefs { it.copy(updateSourceUrl = updateSourceDraft.trim()) }
                        },
                        enabled = updateSourceDraft.trim() != p.updateSourceUrl.trim(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("update_save_source_button")
                    ) {
                        Text("Guardar origen")
                    }
                    Button(
                        onClick = {
                            val trimmed = updateSourceDraft.trim()
                            if (trimmed != p.updateSourceUrl.trim()) {
                                onUpdatePrefs { it.copy(updateSourceUrl = trimmed) }
                            }
                            onCheckUpdate(trimmed)
                        },
                        enabled = state.updateState !is UpdateUiState.Checking,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("update_check_now_button")
                    ) {
                        if (state.updateState is UpdateUiState.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.updateState is UpdateUiState.Checking) "Buscando…" else "Comprobar")
                    }
                }
                when (val u = state.updateState) {
                    is UpdateUiState.UpToDate -> {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(u.message, style = MaterialTheme.typography.bodySmall, color = vacanteColor())
                    }
                    is UpdateUiState.Error -> {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(u.message, style = MaterialTheme.typography.bodySmall, color = errorAccentColor())
                    }
                    is UpdateUiState.Available -> {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Disponible v${u.info.displayVersion}. Pulsa «Actualizar ahora» en el aviso.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    else -> Unit
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Gratis y sin servidor: descarga desde GitHub Releases. Si una versión anterior da «conflicto con un paquete», desinstálala una sola vez para pasar a la firma unificada; las siguientes actualizarán encima sin borrar datos.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 8. Cost-zero & privacy info
        item {
            SettingsCard("Privacidad, coste cero y licencias") {
                Text(
                    "100% gratuita: sin publicidad ni suscripciones. Todas las convocatorias y plazas se leen en directo desde Firebase Firestore en memoria RAM (sin guardar copia local en el teléfono) protegidas por tu cuenta de Google.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Librerías libres: Jetpack Compose / Material 3 / Room / WorkManager / DataStore (Apache 2.0), OkHttp (Apache 2.0), jsoup (MIT), PDFBox-Android (Apache 2.0), osmdroid (Apache 2.0). Mapas gratuitos sin clave API: © Esri, © OpenStreetMap contributors e IGN España / PNOA (CC BY 4.0 scne.es).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    switchModifier: Modifier = Modifier
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = switchModifier
        )
    }
}
