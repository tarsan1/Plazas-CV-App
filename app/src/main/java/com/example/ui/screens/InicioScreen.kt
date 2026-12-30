package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiQueryUiState
import com.example.ai.AssistantAction
import com.example.ai.AssistantActionType
import com.example.data.db.ConvocatoriaEntity
import com.example.data.holidays.MadridTime
import com.example.data.model.GlobalSpecialtyScope
import com.example.ui.AppTab
import com.example.ui.MainUiState
import com.example.ui.components.MetricCard
import com.example.ui.components.specialtyColor
import com.example.ui.theme.BadgeError
import com.example.ui.theme.BadgeSustitucion
import com.example.ui.theme.BadgeWarning
import com.example.ui.theme.BadgeWarningBg

@Composable
fun InicioScreen(
    state: MainUiState,
    onCheckNow: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenTab: (AppTab) -> Unit,
    onOpenPdfArchive: () -> Unit = {},
    onSelectGlobalScope: (GlobalSpecialtyScope) -> Unit = {},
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
    val latestConv = state.convocatorias.firstOrNull { it.isActiveVersion }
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
        // 1. Clean, friendly Hero Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.secondary
                            )
                        )
                    )
                    .padding(20.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Plazas Docentes CV",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Próxima revisión: ${state.nextWindowLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.2f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.windowStatus.inWindow) Icons.Outlined.CheckCircle else Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (state.windowStatus.inWindow) "Activa" else "En espera",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onCheckNow,
                            enabled = !state.isCheckingWeb && !state.isProcessingPdf,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("check_now_button")
                        ) {
                            if (state.isCheckingWeb) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Buscando…", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Comprobar", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        FilledTonalButton(
                            onClick = onImportPdf,
                            enabled = !state.isProcessingPdf,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.22f),
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("import_pdf_button")
                        ) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = "Subir PDF", modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Subir PDF", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 2. Global Specialty Selector (simple & friendly)
        item {
            GlobalSpecialtyScopeCard(
                selectedScope = activeScope,
                totalAll = state.allPlazas.size,
                countsByGroup = countsAllByGroup,
                onSelect = onSelectGlobalScope
            )
        }

        // 3. Clean 2-KPI Summary Row (tappable to open Plazas)
        item {
            val sustCount = remember(state.scopedPlazas) {
                state.scopedPlazas.count { it.plaza.esSustitucionConfirmada }
            }
            val vacCount = remember(state.scopedPlazas) {
                state.scopedPlazas.count { it.plaza.tipoPlaza.contains("VACANTE", true) }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricCard(
                    title = activeScope.shortLabel,
                    value = state.scopedPlazas.size.toString(),
                    subtitle = if (activeScope == GlobalSpecialtyScope.TODAS) "plazas en total" else "de ${state.allPlazas.size} plazas",
                    icon = Icons.Outlined.School,
                    accent = activeScope.groupName?.let { specialtyColor(it) } ?: MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onOpenTab(AppTab.PLAZAS) }
                )
                MetricCard(
                    title = "Sustituciones",
                    value = sustCount.toString(),
                    subtitle = "$vacCount vacantes",
                    icon = Icons.Outlined.CalendarToday,
                    accent = BadgeSustitucion,
                    modifier = Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onOpenTab(AppTab.PLAZAS) }
                )
            }
        }

        // 4. Compact Latest PDF Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Último listado",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (state.convocatorias.isNotEmpty()) {
                            TextButton(
                                onClick = onOpenPdfArchive,
                                modifier = Modifier.testTag("home_open_pdf_archive_button")
                            ) {
                                Text("Ver todos (${state.convocatorias.size})")
                            }
                        }
                    }

                    if (latestConv == null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Aún no hay ningún listado guardado. Pulsa «Comprobar» o sube un PDF desde tu móvil.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = latestConv.titulo,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = buildString {
                                append(MadridTime.formatDisplayDate(latestConv.fechaDocumento))
                                if (latestConv.pdfPageCount > 0) {
                                    append(" · ${latestConv.pdfPageCount} hojas útiles")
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
                            FilledTonalButton(
                                onClick = { onOpenTab(AppTab.PLAZAS) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ver plazas", maxLines = 1)
                            }
                            if (latestConv.pdfLocalPath.isNotBlank() || latestConv.pdfUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { onOpenConvocatoriaPdf(latestConv) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (latestConv.pdfLocalPath.isNotBlank()) "Abrir PDF" else "PDF web", maxLines = 1)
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

        // Optional warning only when holiday calendar needs updating
        if (state.windowStatus.isCalendarOutdated) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = BadgeWarningBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = BadgeWarning)
                        Text(
                            text = "Calendario de festivos cargado hasta ${state.updatedThroughYear}. Puedes revisarlo en Ajustes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BadgeWarning
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSpecialtyScopeCard(
    selectedScope: GlobalSpecialtyScope,
    totalAll: Int,
    countsByGroup: Map<String, Int>,
    onSelect: (GlobalSpecialtyScope) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "¿Qué plazas quieres ver?",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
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
                    val chipAccent = scope.groupName?.let { specialtyColor(it) } ?: MaterialTheme.colorScheme.primary
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelect(scope) },
                        label = {
                            Text(
                                text = if (totalAll > 0) "${scope.shortLabel} ($count)" else scope.shortLabel,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = chipAccent,
                            selectedLabelColor = Color.White
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("global_scope_chip_${scope.name.lowercase()}")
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
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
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
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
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
                                tint = if (voiceReplyEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (voiceReplyEnabled) "Voz" else "Texto",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (voiceReplyEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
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
                    label = { Text("Pregunta") },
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
                    label = { Text("Crear PDF") },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("ai_mode_document_chip")
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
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
                        color = if (docMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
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
                                tint = if (docMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (docMode) "Generar" else "Preguntar",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (docMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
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
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = BadgeError.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "No se pudo consultar la IA",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = BadgeError,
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
                                        color = BadgeError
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
