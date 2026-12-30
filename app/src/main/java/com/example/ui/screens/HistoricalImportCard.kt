package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.cloud.HistoricalBatchUiState
import com.example.data.cloud.HistoricalImportStatus
import com.example.ui.components.appCardBorder
import com.example.ui.components.appCardColors
import com.example.ui.components.appCardElevation
import com.example.ui.theme.errorAccentColor
import com.example.ui.theme.nuevaColor
import com.example.ui.theme.sustitucionColor
import com.example.ui.theme.vacanteColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoricalImportCard(
    state: HistoricalBatchUiState,
    isSignedIn: Boolean,
    onStartImport: () -> Unit,
    onStopImport: () -> Unit,
    onRetryFailed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showLog by remember { mutableStateOf(false) }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Histórico GVA 2020–2026 con IA",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = "Analiza con IA y guarda de forma anónima (sin nombres ni DNI) los ${state.totalCount} enlaces oficiales del Cuerpo de Maestros (sin lis_sec ni difícil cobertura). Conserva versiones distintas sin mezclar provisionales ni definitivos, mide qué plazas se cubren enseguida o se repiten y registra cualquier enlace que falle.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (state.fatalError != null) {
                Text(
                    text = state.fatalError,
                    style = MaterialTheme.typography.bodySmall,
                    color = errorAccentColor()
                )
            }

            if (state.totalCount > 0) {
                val progress = (state.doneCount.toFloat() / state.totalCount.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactCountBadge("Guardados: ${state.savedCount}", vacanteColor())
                    CompactCountBadge("Filas: ${state.totalPlazasSaved}", MaterialTheme.colorScheme.secondary)
                    if (state.duplicateCount > 0) {
                        CompactCountBadge("Duplicados: ${state.duplicateCount}", nuevaColor())
                    }
                    if (state.excludedCount > 0) {
                        CompactCountBadge("Excluidos: ${state.excludedCount}", sustitucionColor())
                    }
                    if (state.errorCount > 0) {
                        CompactCountBadge("Errores: ${state.errorCount}", errorAccentColor())
                    }
                    CompactCountBadge("Pend.: ${state.pendingCount}", MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (state.isRunning && state.currentLabel.isNotBlank()) {
                Text(
                    text = "Procesando ${state.currentIndex}/${state.totalInRun}: ${state.currentLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSignedIn) {
                Text(
                    text = "Inicia sesión con tu cuenta de Google en la tarjeta superior para importar los PDFs a tu Firestore.",
                    style = MaterialTheme.typography.labelSmall,
                    color = errorAccentColor()
                )
            } else if (state.isRunning) {
                OutlinedButton(
                    onClick = onStopImport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("historical_import_stop_button")
                ) {
                    Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Detener importación")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartImport,
                        enabled = state.pendingCount > 0 || state.errorCount > 0,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("historical_import_start_button")
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (state.doneCount > 0 && state.pendingCount > 0) "Continuar con IA"
                            else if (state.pendingCount == 0 && state.errorCount == 0) "Todo revisado"
                            else "Importar con IA",
                            maxLines = 1
                        )
                    }
                    if (state.errorCount > 0) {
                        FilledTonalButton(
                            onClick = onRetryFailed,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("historical_import_retry_button")
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reintentar (${state.errorCount})", maxLines = 1)
                        }
                    }
                }
            }

            if (state.items.any { it.status != HistoricalImportStatus.PENDING }) {
                TextButton(
                    onClick = { showLog = !showLog },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        if (showLog) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (showLog) "Ocultar registro de enlaces" else "Ver registro de enlaces y errores")
                }
            }

            if (showLog) {
                val relevant = state.items.filter { it.status != HistoricalImportStatus.PENDING }
                    .sortedBy {
                        when (it.status) {
                            HistoricalImportStatus.ERROR -> 0
                            HistoricalImportStatus.EXCLUDED_NON_MAESTROS -> 1
                            HistoricalImportStatus.SAVED -> 2
                            else -> 3
                        }
                    }
                    .take(40)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    relevant.forEach { item ->
                        val badgeColor = when (item.status) {
                            HistoricalImportStatus.SAVED -> vacanteColor()
                            HistoricalImportStatus.DUPLICATE -> nuevaColor()
                            HistoricalImportStatus.EXCLUDED_NON_MAESTROS -> sustitucionColor()
                            HistoricalImportStatus.ERROR -> errorAccentColor()
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = "${item.entry.declaredDate} · ${item.entry.fileName} (${item.status.name})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (item.message.isNotBlank()) {
                                    Text(
                                        text = item.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (state.items.count { it.status != HistoricalImportStatus.PENDING } > 40) {
                        Text(
                            text = "Mostrando los 40 registros prioritarios (errores primero).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactCountBadge(label: String, color: Color) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
