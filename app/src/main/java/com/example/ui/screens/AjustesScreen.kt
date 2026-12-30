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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.cloud.CloudSyncUiState
import com.example.data.cloud.ConvocatoriaCloudDoc
import com.example.data.db.EspecialidadEquivalenciaEntity
import com.example.data.db.FestivoEntity
import com.example.data.holidays.MadridTime
import com.example.data.model.AppPreferences
import com.example.data.model.SpecialtyGroup
import com.example.data.model.ThemeMode
import com.example.data.update.UpdateUiState
import com.example.ui.MainUiState
import com.example.ui.auth.GoogleSignInButton
import com.example.ui.theme.BadgeError
import com.example.ui.theme.BadgeVacante
import com.example.ui.theme.BadgeWarning
import com.example.ui.theme.BadgeWarningBg
import java.util.Calendar

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AjustesScreen(
    state: MainUiState,
    onUpdatePrefs: ((AppPreferences) -> AppPreferences) -> Unit,
    onToggleEspecialidad: (EspecialidadEquivalenciaEntity, Boolean) -> Unit,
    onAddHoliday: (String, String) -> Unit,
    onToggleHoliday: (FestivoEntity, Boolean) -> Unit,
    onDeleteHoliday: (String) -> Unit,
    onTestNotification: () -> Unit,
    onExportCsv: () -> Unit,
    onExportBackup: () -> Unit,
    onPickRestoreBackup: () -> Unit,
    onSyncGeo: () -> Unit = {},
    onClearLocalStorage: () -> Unit = {},
    onCheckUpdate: (String) -> Unit = {},
    cloudUserEmail: String? = null,
    cloudState: CloudSyncUiState<List<ConvocatoriaCloudDoc>>? = null,
    isCloudSyncing: Boolean = false,
    onUploadToFirestore: () -> Unit = {},
    onRestoreFromFirestore: () -> Unit = {},
    onSignOutGoogle: () -> Unit = {},
    onCloudAuthSuccess: () -> Unit = {},
    onCloudAuthError: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val p = state.preferences
    var showAddHolidayDialog by remember { mutableStateOf(false) }
    var updateSourceDraft by remember(p.updateSourceUrl) { mutableStateOf(p.updateSourceUrl) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Monitoring schedule (external GitHub Actions only)
        item {
            SettingsCard("Monitorización externa (0 datos en el móvil)") {
                Text(
                    "La comprobación automática cada 30 minutos (lunes y miércoles, hora Europe/Madrid) se ejecuta únicamente fuera de tu teléfono, en los servidores gratuitos de GitHub Actions. Tu móvil nunca usa datos móviles ni Wi-Fi para comprobar periódicamente si ha salido el documento.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Cuando el documento sale publicado ese día, GitHub Actions deja de consultar la GVA hasta el próximo lunes o miércoles. Para recibir aviso push instantáneo desde GitHub sin que la app sondee, añade el secreto gratuito NTFY_TOPIC en tu repositorio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    title = "Solo mediante Wi-Fi (descargas manuales)",
                    subtitle = "Evita consumir datos móviles al pulsar «Comprobar ahora».",
                    checked = p.wifiOnly,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(wifiOnly = v) } }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    title = "Leer estado desde GitHub al comprobar",
                    subtitle = "Al pulsar «Comprobar ahora» consulta primero el listado ligero en GitHub antes de acceder a la web de la GVA.",
                    checked = p.useServerFeed,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(useServerFeed = v) } }
                )
            }
        }

        // 1b. Firestore Cloud Database (Free Spark Plan) & Local trimmed PDFs
        item {
            SettingsCard("Base de datos en Firebase Firestore (Plan gratuito)") {
                Text(
                    "Los datos semanales se guardan únicamente con las 4 especialidades (120, 121, 128 y 153/156) y se respaldan en tu base de datos Firebase Firestore (plan Spark gratuito). Conecta tu cuenta de Google para sincronizar tus convocatorias en la nube:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (cloudUserEmail == null) {
                    GoogleSignInButton(
                        label = "Iniciar sesión con Google (opcional)",
                        onAuthSuccess = onCloudAuthSuccess,
                        onAuthError = onCloudAuthError
                    )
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
                                    tint = BadgeVacante,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "Conectada: $cloudUserEmail",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            when (cloudState) {
                                is CloudSyncUiState.Loading, null -> {
                                    Text(
                                        "Consultando convocatorias guardadas en Firestore…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                is CloudSyncUiState.Error -> {
                                    Text(
                                        cloudState.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BadgeError
                                    )
                                }
                                is CloudSyncUiState.Success -> {
                                    val totalCloudPlazas = cloudState.data.sumOf { it.matchingRowsExtracted }
                                    Text(
                                        "Guardadas en tu Firestore: ${cloudState.data.size} convocatorias ($totalCloudPlazas plazas de las 4 especialidades)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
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

        // 1c. Local trimmed PDFs & GitHub archive
        item {
            SettingsCard("PDFs recortados y espacio en el móvil") {
                val usage = state.storageUsage
                Text(
                    "Al procesar un PDF, se descartan todas las hojas de otras especialidades y solo se conserva un PDF ligero con las hojas donde salen tus 4 especialidades (120, 121, 128, 153/156).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            "Espacio ocupado ahora en este móvil",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "${usage.localPdfCount} PDFs recortados (${formatBytesLabel(usage.localPdfBytes)}) · Caché mapa y temporales (${formatBytesLabel(usage.mapCacheBytes + usage.tempCacheBytes)})",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                ToggleRow(
                    title = "Conservar solo el último PDF recortado",
                    subtitle = "Actívalo si prefieres borrar automáticamente los PDFs de semanas anteriores y quedarte únicamente con sus datos en la base de datos.",
                    checked = p.keepOnlyLatestLocalPdf,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(keepOnlyLatestLocalPdf = v) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onClearLocalStorage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("clear_local_storage_button")
                ) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Vaciar PDFs locales y caché del móvil")
                }
            }
        }

        // 2. Notifications
        item {
            SettingsCard("Notificaciones") {
                Text("Avisar para estas especialidades", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpecialtyGroup.entries.forEach { g ->
                        FilterChip(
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
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(notifyOnUpdatedVersion = v) } }
                )
                ToggleRow(
                    title = "Avisos silenciosos",
                    subtitle = "Sin sonido ni vibración.",
                    checked = p.silentMode,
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
                    "Esta app filtra exclusivamente las especialidades oficiales de Maestros: 120 (Infantil), 121 (Inglés), 128 (Primaria), 153 (FPA - Maestros) y 156 (FPA Comunicación - Inglés). El resto de códigos quedan excluidos.",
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

        // 5. Official Holidays 2026-2027
        item {
            SettingsCard("Festivos nacionales y CV (${state.festivos.size})") {
                if (state.windowStatus.isCalendarOutdated) {
                    Surface(shape = MaterialTheme.shapes.small, color = BadgeWarningBg, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = BadgeWarning)
                            Text("Calendario oficial cargado hasta ${state.updatedThroughYear}. Añade los festivos nuevos manualmente.", style = MaterialTheme.typography.bodySmall, color = BadgeWarning)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Text(
                    "Cargados 2026 (Decreto 100/2025 DOGV) y 2027 (Decreto 42/2026 DOGV núm. 10329). Sin festivos locales municipales ni años inventados.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showAddHolidayDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Añadir festivo manual")
                }
                Spacer(modifier = Modifier.height(8.dp))
                state.festivos.forEach { f ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${MadridTime.formatDisplayDate(f.fecha)} · ${f.nombre}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text(f.ambito, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (f.ambito == "MANUAL") {
                            IconButton(onClick = { onDeleteHoliday(f.fecha) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Eliminar festivo")
                            }
                        } else {
                            Switch(checked = f.enabled, onCheckedChange = { onToggleHoliday(f, it) })
                        }
                    }
                }
            }
        }

        // 6. Backup & Exports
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
                        Text(u.message, style = MaterialTheme.typography.bodySmall, color = BadgeVacante)
                    }
                    is UpdateUiState.Error -> {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(u.message, style = MaterialTheme.typography.bodySmall, color = BadgeError)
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
                    "Gratis y sin servidor: sube el nuevo APK a GitHub Releases (ej. usuario/repositorio) o publica un version.json en HTTPS.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 8. Cost-zero & privacy info
        item {
            SettingsCard("Privacidad, coste cero y licencias") {
                Text(
                    "100% gratuita: sin publicidad ni suscripciones. Puedes usar toda la app sin registro; si activas la copia en Firebase Firestore (plan gratuito Spark), solo inicia sesión con Google para proteger tu biblioteca privada. De los PDFs solo se guardan las hojas con plazas de tus 4 especialidades.",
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

    if (showAddHolidayDialog) {
        var dateInput by remember { mutableStateOf("2028-01-01") }
        var nameInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddHolidayDialog = false },
            title = { Text("Añadir festivo manual") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = dateInput,
                        onValueChange = { dateInput = it },
                        label = { Text("Fecha (AAAA-MM-DD o DD/MM/AAAA)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Nombre del festivo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val iso = MadridTime.parseSpanishDateToIso(dateInput)
                        if (iso != null) {
                            onAddHoliday(iso, nameInput)
                            showAddHolidayDialog = false
                        }
                    }
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddHolidayDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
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
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun formatBytesLabel(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(java.util.Locale.forLanguageTag("es-ES"), "%.0f KB", kb)
    } else {
        String.format(java.util.Locale.forLanguageTag("es-ES"), "%.1f MB", kb / 1024.0)
    }
}
