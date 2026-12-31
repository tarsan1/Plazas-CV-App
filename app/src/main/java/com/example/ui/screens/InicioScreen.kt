package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.example.ai.getOrGenerateAppCheckDebugToken
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiQueryUiState
import com.example.ai.AssistantAction
import com.example.ai.AssistantActionType
import com.example.data.cloud.CloudLiveStatus
import com.example.data.db.ConvocatoriaEntity
import com.example.data.geo.ValenciaGeoCatalog
import com.example.data.holidays.MadridTime
import com.example.data.model.GlobalSpecialtyScope
import com.example.data.model.PlazaTypes
import com.example.ui.AppTab
import com.example.ui.MainUiState
import com.example.ui.components.MetricCard
import com.example.ui.components.StatusPill
import com.example.ui.components.appCardBorder
import com.example.ui.components.appCardColors
import com.example.ui.components.appCardElevation
import com.example.ui.theme.errorAccentColor
import com.example.ui.theme.indeterminadaColor
import com.example.ui.theme.nuevaColor
import com.example.ui.theme.sustitucionColor
import com.example.ui.theme.vacanteColor

@Composable
fun InicioScreen(
    state: MainUiState,
    onOpenTab: (AppTab) -> Unit,
    onOpenPdfArchive: () -> Unit = {},
    onSelectGlobalScope: (GlobalSpecialtyScope) -> Unit = {},
    onToggleShowAllHistory: (Boolean) -> Unit = {},
    onOpenLocalPdf: (String) -> Unit,
    onOpenConvocatoriaPdf: (ConvocatoriaEntity) -> Unit = { onOpenLocalPdf(it.pdfLocalPath) },
    onAskAi: (String) -> Unit = {},
    onGenerateAiDocument: (String) -> Unit = {},
    onShareAiDocument: (String, String, String) -> Unit = { _, _, _ -> },
    onStartVoiceAsk: () -> Unit = {},
    onToggleSpeakAi: () -> Unit = {},
    onToggleVoiceReply: () -> Unit = {},
    onRunAiAction: (AssistantAction) -> Unit = {},
    onDismissAi: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val activeScope = state.preferences.globalSpecialtyScope
    val showAllHistory = state.preferences.showAllHistory
    val latestOfferedConv = state.latestOfferedConv
    val matchingResolucionConv = state.latestResolucionForSameDate
    val countsAllByGroup = remember(state.allPlazas) {
        state.allPlazas.groupingBy { it.plaza.especialidadGrupo }.eachCount()
    }
    var aiInput by remember { mutableStateOf("") }
    var aiDocMode by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Global Specialty Selector + "Ver Todo Histórico" toggle (first element on Inicio)
        item {
            GlobalSpecialtyScopeCard(
                selectedScope = activeScope,
                totalAll = state.allPlazas.size,
                countsByGroup = countsAllByGroup,
                showAllHistory = showAllHistory,
                latestDateIso = latestOfferedConv?.fechaAdjudicacion,
                fullHistoryTotalCount = state.fullHistoryTotalCount,
                onSelect = onSelectGlobalScope,
                onToggleShowAllHistory = onToggleShowAllHistory
            )
        }

        // 2. Clean 2x2 KPI Summary (total, vacantes, sust. determinadas, sust. indeterminadas)
        item {
            val stats = remember(state.scopedPlazas) {
                var vacCount = 0
                var sustDetCount = 0
                var sustIndetCount = 0
                var valCiudad = 0
                var valProv = 0
                var alacant = 0
                var castello = 0
                state.scopedPlazas.forEach { item ->
                    val p = item.plaza
                    val c = item.centro
                    when {
                        p.tipoPlaza == PlazaTypes.VACANTE || p.tipoPlaza.contains("VACANTE", true) -> vacCount++
                        p.tipoPlaza == PlazaTypes.SUSTITUCION_DETERMINADA -> sustDetCount++
                        p.tipoPlaza == PlazaTypes.SUSTITUCION_INDETERMINADA -> sustIndetCount++
                    }
                    val effLoc = c?.localidad?.ifBlank { p.localidad } ?: p.localidad
                    val effPed = c?.pedania?.ifBlank { p.pedania } ?: p.pedania
                    val effProv = (c?.provincia?.ifBlank { p.provincia } ?: p.provincia).uppercase()
                    val isValCity = ValenciaGeoCatalog.isValenciaCiudadCenter(effLoc, effPed, c?.barrioValencia)
                    when {
                        isValCity -> valCiudad++
                        effProv.contains("VAL") -> valProv++
                        effProv.contains("ALAC") || effProv.contains("ALIC") -> alacant++
                        effProv.contains("CAST") -> castello++
                    }
                }
                HomeSummaryStats(
                    vacantes = vacCount,
                    sustDeterminadas = sustDetCount,
                    sustIndeterminadas = sustIndetCount,
                    valenciaCiudad = valCiudad,
                    valenciaProvincia = valProv,
                    alacant = alacant,
                    castello = castello
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MetricCard(
                        title = activeScope.shortLabel,
                        value = state.scopedPlazas.size.toString(),
                        subtitle = when {
                            activeScope != GlobalSpecialtyScope.TODAS -> "de ${state.allPlazas.size} plazas"
                            showAllHistory -> "plazas (todo histórico)"
                            latestOfferedConv != null -> "último listado (${MadridTime.formatDisplayDate(latestOfferedConv.fechaAdjudicacion)})"
                            else -> "plazas ofertadas"
                        },
                        icon = Icons.Outlined.School,
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onOpenTab(AppTab.PLAZAS) }
                    )
                    MetricCard(
                        title = "Vacantes",
                        value = stats.vacantes.toString(),
                        subtitle = "curso completo / vac.",
                        icon = Icons.Outlined.WorkOutline,
                        accent = vacanteColor(),
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onOpenTab(AppTab.PLAZAS) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MetricCard(
                        title = "Sust. determinadas",
                        value = stats.sustDeterminadas.toString(),
                        subtitle = "con fecha de fin",
                        icon = Icons.Outlined.EventAvailable,
                        accent = sustitucionColor(),
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onOpenTab(AppTab.PLAZAS) }
                    )
                    MetricCard(
                        title = "Sust. indeterminadas",
                        value = stats.sustIndeterminadas.toString(),
                        subtitle = "sin fecha fija",
                        icon = Icons.Outlined.EventRepeat,
                        accent = indeterminadaColor(),
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onOpenTab(AppTab.PLAZAS) }
                    )
                }
                ProvinceBreakdownCard(
                    stats = stats,
                    onClick = { onOpenTab(AppTab.PLAZAS) }
                )
            }
        }

        // 3. Compact Latest PDF Card (read-only; updates run automatically outside the app)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = appCardColors(),
                border = appCardBorder(),
                elevation = appCardElevation(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Último listado",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Próxima: ${state.nextWindowLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (state.convocatorias.isNotEmpty()) {
                            TextButton(
                                onClick = onOpenPdfArchive,
                                modifier = Modifier.testTag("home_open_pdf_archive_button")
                            ) {
                                Text("Ver todos (${state.convocatorias.size})")
                            }
                        } else {
                            StatusPill(
                                label = if (state.windowStatus.inWindow) "Activa" else "En espera",
                                color = if (state.windowStatus.inWindow) vacanteColor() else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (latestOfferedConv == null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val emptyText = when (state.cloudLiveStatus) {
                            is CloudLiveStatus.SignedOut ->
                                "No se guardan listados en el teléfono. Inicia sesión con tu cuenta de Google en Ajustes para cargar los datos en directo desde la base de datos."
                            is CloudLiveStatus.Loading ->
                                "Leyendo tus convocatorias directamente desde Firebase Firestore…"
                            is CloudLiveStatus.Error ->
                                "No se pudieron leer los datos en directo desde Firestore. Revisa tu conexión o tu cuenta en Ajustes."
                            is CloudLiveStatus.Loaded ->
                                "Aún no hay convocatorias disponibles en la base de datos. Se actualizarán automáticamente en cuanto se publique una nueva."
                        }
                        Text(
                            text = emptyText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.cloudLiveStatus is CloudLiveStatus.SignedOut) {
                            Spacer(modifier = Modifier.height(10.dp))
                            FilledTonalButton(
                                onClick = { onOpenTab(AppTab.AJUSTES) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("go_to_settings_for_google_button")
                            ) {
                                Text("Ir a Ajustes para iniciar sesión")
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(10.dp))
                        // 1. Siempre primero: adjudicación continua (plazas ofertadas)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatusPill(
                                label = "Adjudicación continua",
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = MadridTime.formatDisplayDate(latestOfferedConv.fechaAdjudicacion),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = latestOfferedConv.titulo,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = buildString {
                                append("Doc.: ").append(MadridTime.formatDisplayDate(latestOfferedConv.fechaDocumento))
                                if (latestOfferedConv.pdfPageCount > 0) {
                                    append(" · ${latestOfferedConv.pdfPageCount} hojas útiles")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onOpenTab(AppTab.PLAZAS) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ver plazas", maxLines = 1)
                            }
                            if (latestOfferedConv.pdfLocalPath.isNotBlank() || latestOfferedConv.pdfUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { onOpenConvocatoriaPdf(latestOfferedConv) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("home_open_latest_oferta_pdf")
                                ) {
                                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (latestOfferedConv.pdfLocalPath.isNotBlank()) "Abrir PDF" else "PDF (4 esp.)", maxLines = 1)
                                }
                            }
                        }

                        // 2. Opcional en segundo lugar: resolución de profesores de la MISMA fecha
                        if (matchingResolucionConv != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatusPill(
                                    label = "Resolución profesores",
                                    color = vacanteColor()
                                )
                                Text(
                                    text = MadridTime.formatDisplayDate(matchingResolucionConv.fechaAdjudicacion),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = matchingResolucionConv.titulo,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = buildString {
                                    append("Doc.: ").append(MadridTime.formatDisplayDate(matchingResolucionConv.fechaDocumento))
                                    if (matchingResolucionConv.matchingRowsExtracted > 0) {
                                        append(" · ${matchingResolucionConv.matchingRowsExtracted} adj. anonimizadas")
                                    }
                                    if (matchingResolucionConv.pdfPageCount > 0) {
                                        append(" · ${matchingResolucionConv.pdfPageCount} hojas útiles")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (matchingResolucionConv.pdfLocalPath.isNotBlank() || matchingResolucionConv.pdfUrl.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = { onOpenConvocatoriaPdf(matchingResolucionConv) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("home_open_latest_resolucion_pdf")
                                ) {
                                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (matchingResolucionConv.pdfLocalPath.isNotBlank()) {
                                            "Abrir resolución (PDF)"
                                        } else {
                                            "Ver resolución PDF (4 esp.)"
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Friendly AI Assistant Bar (no preset phrases)
        item {
            AiAssistantCard(
                input = aiInput,
                onInputChange = { aiInput = it },
                docMode = aiDocMode,
                onDocModeChange = { aiDocMode = it },
                aiState = state.aiState,
                onSubmit = { q ->
                    if (q.isNotBlank()) {
                        if (aiDocMode) onGenerateAiDocument(q) else onAskAi(q)
                        aiInput = ""
                    }
                },
                onOpenPdf = onOpenLocalPdf,
                onShareDoc = onShareAiDocument,
                onVoiceClick = onStartVoiceAsk,
                onToggleSpeak = onToggleSpeakAi,
                voiceReplyEnabled = state.preferences.voiceReplyEnabled,
                onToggleVoiceReply = onToggleVoiceReply,
                onRunAction = onRunAiAction,
                onDismiss = onDismissAi
            )
        }
    }
}

private data class HomeSummaryStats(
    val vacantes: Int,
    val sustDeterminadas: Int,
    val sustIndeterminadas: Int,
    val valenciaCiudad: Int,
    val valenciaProvincia: Int,
    val alacant: Int,
    val castello: Int
)

@Composable
private fun ProvinceBreakdownCard(
    stats: HomeSummaryStats,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("home_province_breakdown_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.LocationCity,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "Plazas por provincia",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "València ciudad separada de la provincia",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProvinceCountTile(
                    label = "València ciudad",
                    count = stats.valenciaCiudad,
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                ProvinceCountTile(
                    label = "València (prov.)",
                    count = stats.valenciaProvincia,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProvinceCountTile(
                    label = "Alacant",
                    count = stats.alacant,
                    accent = nuevaColor(),
                    modifier = Modifier.weight(1f)
                )
                ProvinceCountTile(
                    label = "Castelló",
                    count = stats.castello,
                    accent = sustitucionColor(),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ProvinceCountTile(
    label: String,
    count: Int,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(accent)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun GlobalSpecialtyScopeCard(
    selectedScope: GlobalSpecialtyScope,
    totalAll: Int,
    countsByGroup: Map<String, Int>,
    showAllHistory: Boolean,
    latestDateIso: String?,
    fullHistoryTotalCount: Int,
    onSelect: (GlobalSpecialtyScope) -> Unit,
    onToggleShowAllHistory: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "¿Qué plazas quieres ver?",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlobalSpecialtyScope.entries.forEach { scope ->
                    val isSelected = scope == selectedScope
                    val count = if (scope.groupName == null) totalAll else (countsByGroup[scope.groupName] ?: 0)
                    val chipAccent = MaterialTheme.colorScheme.secondary
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelect(scope) },
                        label = {
                            Text(
                                text = if (totalAll > 0) "${scope.shortLabel} ($count)" else scope.shortLabel,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                        },
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = MaterialTheme.colorScheme.outline,
                            selectedBorderColor = chipAccent,
                            borderWidth = 1.dp,
                            selectedBorderWidth = 1.5.dp
                        ),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            selectedContainerColor = chipAccent,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("global_scope_chip_${scope.name.lowercase()}")
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onToggleShowAllHistory(!showAllHistory) }
                    .padding(vertical = 2.dp)
                    .testTag("checkbox_show_all_history_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = showAllHistory,
                    onCheckedChange = onToggleShowAllHistory,
                    modifier = Modifier.testTag("checkbox_show_all_history")
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ver Todo Histórico",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when {
                            showAllHistory -> "Mostrando $fullHistoryTotalCount plazas de todo el histórico en Inicio, Plazas y Mapa."
                            !latestDateIso.isNullOrBlank() -> "Mostrando solo el último listado ofertado (${MadridTime.formatDisplayDate(latestDateIso)})."
                            else -> "Desmarcado: muestra solo el último listado ofertado."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AiAssistantCard(
    input: String,
    onInputChange: (String) -> Unit,
    docMode: Boolean,
    onDocModeChange: (Boolean) -> Unit,
    aiState: AiQueryUiState,
    onSubmit: (String) -> Unit,
    onOpenPdf: (String) -> Unit,
    onShareDoc: (String, String, String) -> Unit,
    onVoiceClick: () -> Unit,
    onToggleSpeak: () -> Unit,
    voiceReplyEnabled: Boolean,
    onToggleVoiceReply: () -> Unit,
    onRunAction: (AssistantAction) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (docMode) Icons.Outlined.PictureAsPdf else Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (docMode) "Crear documento con IA" else "Pregunta sobre tus plazas",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!docMode) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (voiceReplyEnabled) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (voiceReplyEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onToggleVoiceReply)
                            .testTag("ai_voice_reply_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (voiceReplyEnabled) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                                contentDescription = if (voiceReplyEnabled) "Desactivar respuesta por voz" else "Activar respuesta por voz",
                                tint = if (voiceReplyEnabled) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (voiceReplyEnabled) "Voz" else "Texto",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (voiceReplyEnabled) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !docMode,
                    onClick = { onDocModeChange(false) },
                    label = {
                        Text(
                            "Pregunta",
                            fontWeight = if (!docMode) FontWeight.Bold else FontWeight.SemiBold
                        )
                    },
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = !docMode,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                        borderWidth = 1.dp,
                        selectedBorderWidth = 1.5.dp
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("ai_mode_question_chip")
                )
                FilterChip(
                    selected = docMode,
                    onClick = { onDocModeChange(true) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            "Crear PDF",
                            fontWeight = if (docMode) FontWeight.Bold else FontWeight.SemiBold
                        )
                    },
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = docMode,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                        borderWidth = 1.dp,
                        selectedBorderWidth = 1.5.dp
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("ai_mode_document_chip")
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInputChange,
                        placeholder = {
                            Text(
                                text = if (docMode) "Explica qué documento quieres…" else "Escribe o usa el micro…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSubmit(input) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_question_input")
                    )
                    IconButton(
                        onClick = onVoiceClick,
                        modifier = Modifier.testTag("ai_voice_button")
                    ) {
                        Icon(
                            Icons.Outlined.Mic,
                            contentDescription = "Dictar por voz",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = input.isNotBlank() && aiState !is AiQueryUiState.Loading) {
                                onSubmit(input)
                            }
                            .testTag("ai_send_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (docMode) Icons.Outlined.PictureAsPdf else Icons.Outlined.AutoAwesome,
                                contentDescription = if (docMode) "Generar documento PDF" else "Preguntar",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (docMode) "Generar" else "Preguntar",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = aiState !is AiQueryUiState.Idle) {
                when (aiState) {
                    is AiQueryUiState.Idle -> Unit
                    is AiQueryUiState.Loading -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = aiState.question,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (aiState.isDocument) "Preparando tu documento PDF…" else "Buscando respuesta…",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                    is AiQueryUiState.DocumentSuccess -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_generated_doc_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = aiState.spec.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = buildString {
                                                if (aiState.spec.subtitle.isNotBlank()) {
                                                    append(aiState.spec.subtitle).append(" · ")
                                                }
                                                append("${aiState.pageCount} pág.")
                                                if (aiState.spec.tableRows.isNotEmpty()) {
                                                    append(" · ${aiState.spec.tableRows.size} filas")
                                                }
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = onDismiss) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar documento")
                                    }
                                }
                                if (aiState.spec.summary.isNotBlank()) {
                                    Text(
                                        text = aiState.spec.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onOpenPdf(aiState.pdfPath) },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("ai_doc_open_pdf_button")
                                    ) {
                                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Abrir PDF", maxLines = 1)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            onShareDoc(aiState.pdfPath, "application/pdf", aiState.spec.title)
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("ai_doc_share_pdf_button")
                                    ) {
                                        Text("Compartir", maxLines = 1)
                                    }
                                    if (!aiState.csvPath.isNullOrBlank()) {
                                        OutlinedButton(
                                            onClick = {
                                                onShareDoc(aiState.csvPath, "text/csv", aiState.spec.title)
                                            },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("ai_doc_share_csv_button")
                                        ) {
                                            Text("CSV", maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    is AiQueryUiState.Error -> {
                        val isAppCheck = aiState.message.contains("App Check", ignoreCase = true) ||
                            aiState.message.contains("appcheck", ignoreCase = true) ||
                            aiState.message.contains("token is invalid", ignoreCase = true)

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = errorAccentColor().copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, errorAccentColor().copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isAppCheck) "Firebase App Check no autorizado en este móvil" else "No se pudo consultar la IA",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = errorAccentColor(),
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = aiState.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    IconButton(onClick = onDismiss) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar aviso")
                                    }
                                }
                                if (isAppCheck) {
                                    val debugToken = remember(context) { getOrGenerateAppCheckDebugToken(context) }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    "Token App Check de tu teléfono:",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.secondary
                                                )
                                                Text(
                                                    debugToken,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    cm?.setPrimaryClip(ClipData.newPlainText("APPCHECK_DEBUG_TOKEN", debugToken))
                                                    Toast.makeText(context, "Token de App Check copiado al portapapeles", Toast.LENGTH_SHORT).show()
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ContentCopy,
                                                    contentDescription = "Copiar token",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        "Pasos para autorizarlo (solo se hace una vez):\n1. Copia el token de arriba pulsando el icono.\n2. Pulsa en Abrir consola de Firebase abajo.\n3. En Plazas Docentes CV, pulsa ⋮ > 'Administrar tokens de depuración', añade este token y dale a Guardar.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    FilledTonalButton(
                                        onClick = {
                                            val uri = Uri.parse("https://console.firebase.google.com/project/gen-lang-client-0066308437/appcheck/apps")
                                            val intent = Intent(Intent.ACTION_VIEW, uri)
                                            context.startActivity(intent)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Abrir consola de Firebase (App Check)", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                    is AiQueryUiState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = aiState.question,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = onDismiss) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar respuesta")
                                    }
                                }
                                Text(
                                    text = aiState.answer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!aiState.ttsError.isNullOrBlank()) {
                                    Text(
                                        text = "Voz: ${aiState.ttsError}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = errorAccentColor()
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = onToggleSpeak,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("ai_speak_button")
                                    ) {
                                        Icon(
                                            imageVector = if (aiState.isSpeaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                                            contentDescription = if (aiState.isSpeaking) "Detener voz" else "Escuchar respuesta",
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (aiState.isSpeaking) "Detener" else "Escuchar")
                                    }
                                    if (aiState.action.type != AssistantActionType.NONE) {
                                        Button(
                                            onClick = { onRunAction(aiState.action) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("ai_action_button")
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                aiState.action.label.ifBlank { "Ver" },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
