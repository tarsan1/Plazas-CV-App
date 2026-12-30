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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.example.data.db.ConvocatoriaEntity
import com.example.data.holidays.MadridTime
import com.example.data.model.SpecialtyGroup
import com.example.ui.MainUiState
import com.example.ui.components.EmptyStateBox
import com.example.ui.components.EvolutionLineChart
import com.example.ui.components.HorizontalBarRanking
import com.example.ui.components.MetricCard
import com.example.ui.components.StatusPill
import com.example.ui.components.specialtyColor
import com.example.ui.theme.BadgeSustitucion
import com.example.ui.theme.BadgeVacante
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HistoricoScreen(
    state: MainUiState,
    onSelectTab: (Int) -> Unit = {},
    onOpenLocalPdf: (String) -> Unit = {},
    onOpenConvocatoriaPdf: (ConvocatoriaEntity) -> Unit = { onOpenLocalPdf(it.pdfLocalPath) },
    onShareLocalPdf: (String, String) -> Unit = { _, _ -> },
    onReprocess: (Long) -> Unit,
    onSelectColegio: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val s = state.summary
    val tabIndex = state.historicoInitialTab.coerceIn(0, 1)
    var pdfQuery by remember { mutableStateOf("") }

    if (state.allPlazas.isEmpty() && state.convocatorias.isEmpty()) {
        EmptyStateBox(
            icon = Icons.Outlined.Analytics,
            title = "Sin histórico todavía",
            description = "Cuando descargues o importes convocatorias oficiales verás la evolución, rankings y el archivo completo de PDFs publicados (solo con las hojas útiles).",
            modifier = modifier.fillMaxSize()
        )
        return
    }

    val plazasByConv = remember(state.allPlazas) {
        state.allPlazas.groupBy { it.plaza.convocatoriaId }
    }

    val filteredConvs = remember(state.convocatorias, pdfQuery) {
        val q = pdfQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) state.convocatorias
        else state.convocatorias.filter { c ->
            listOf(
                c.titulo,
                c.fechaAdjudicacion,
                MadridTime.formatDisplayDate(c.fechaAdjudicacion),
                MadridTime.formatDisplayDate(c.fechaDocumento),
                c.source,
                "v${c.versionNumber}"
            ).any { it.lowercase(Locale.ROOT).contains(q) }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SegmentedButton(
                selected = tabIndex == 0,
                onClick = { onSelectTab(0) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                modifier = Modifier.testTag("historico_tab_stats")
            ) {
                Text("Estadísticas")
            }
            SegmentedButton(
                selected = tabIndex == 1,
                onClick = { onSelectTab(1) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                modifier = Modifier.testTag("historico_tab_pdfs")
            ) {
                Text("PDFs publicados (${state.convocatorias.size})")
            }
        }

        if (tabIndex == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Text(
                        text = "Resumen histórico · ${state.preferences.globalSpecialtyScope.fullLabel}" +
                            if (state.filter.activeFilterCount > 0) " (filtros aplicados)" else "",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Distinción estricta: «plazas ofertadas» incluye vacantes y sustituciones confirmadas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCard(
                            title = "Plazas ofertadas",
                            value = s.totalPlazasOfertadas.toString(),
                            subtitle = "${s.convocatoriasDistintas} convocatorias",
                            icon = Icons.Outlined.School,
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Vacantes",
                            value = s.totalVacantes.toString(),
                            subtitle = "${s.jornadaCompletaCount} completas (23 h)",
                            icon = Icons.Outlined.CalendarToday,
                            accent = BadgeVacante,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetricCard(
                            title = "Sust. determinada",
                            value = s.totalSustitucionesDeterminadas.toString(),
                            subtitle = "De ${s.totalSustitucionesConfirmadas} sust. totales",
                            icon = Icons.Outlined.Analytics,
                            accent = BadgeSustitucion,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Sust. indeterminada",
                            value = s.totalSustitucionesIndeterminadas.toString(),
                            subtitle = "${s.centrosDistintos} centros · ${s.localidadesDistintas} loc.",
                            icon = Icons.Outlined.School,
                            accent = Color(0xFFA8325D),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (s.evolucionPorConvocatoria.isNotEmpty()) {
                    item {
                        SectionCard("Evolución por convocatoria") {
                            EvolutionLineChart(points = s.evolucionPorConvocatoria)
                        }
                    }
                }

                if (s.porEspecialidad.isNotEmpty()) {
                    item {
                        SectionCard("Por especialidad") {
                            HorizontalBarRanking(
                                items = s.porEspecialidad,
                                barColor = MaterialTheme.colorScheme.primary,
                                secondaryLabel = "sust."
                            )
                        }
                    }
                }

                if (s.porProvincia.isNotEmpty()) {
                    item {
                        SectionCard("Por provincia") {
                            HorizontalBarRanking(
                                items = s.porProvincia,
                                barColor = MaterialTheme.colorScheme.secondary,
                                secondaryLabel = "sust."
                            )
                        }
                    }
                }

                if (s.distribucionHoras.isNotEmpty()) {
                    item {
                        SectionCard("Distribución por jornada (horas/semana)") {
                            HorizontalBarRanking(
                                items = s.distribucionHoras,
                                barColor = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }

                if (s.topCentrosOfertadas.isNotEmpty()) {
                    item {
                        SectionCard("Top centros · plazas ofertadas (pulsa para historial)") {
                            HorizontalBarRanking(
                                items = s.topCentrosOfertadas.take(10),
                                barColor = MaterialTheme.colorScheme.primary,
                                secondaryLabel = "sust.",
                                onItemClick = { if (it.key.isNotBlank()) onSelectColegio(it.key) }
                            )
                        }
                    }
                }

                if (s.topCentrosSustituciones.isNotEmpty()) {
                    item {
                        SectionCard("Top centros · sustituciones confirmadas") {
                            HorizontalBarRanking(
                                items = s.topCentrosSustituciones.take(10),
                                barColor = BadgeSustitucion,
                                secondaryLabel = "tot.",
                                onItemClick = { if (it.key.isNotBlank()) onSelectColegio(it.key) }
                            )
                        }
                    }
                }

                if (s.topLocalidades.isNotEmpty()) {
                    item {
                        SectionCard("Top localidades") {
                            HorizontalBarRanking(
                                items = s.topLocalidades.take(10),
                                barColor = BadgeVacante,
                                secondaryLabel = "sust."
                            )
                        }
                    }
                }

                if (s.topBarriosValencia.isNotEmpty()) {
                    item {
                        SectionCard("Top barrios de València ciudad") {
                            HorizontalBarRanking(
                                items = s.topBarriosValencia.take(10),
                                barColor = MaterialTheme.colorScheme.secondary,
                                secondaryLabel = "sust."
                            )
                        }
                    }
                }

                item {
                    OutlinedButton(
                        onClick = { onSelectTab(1) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ver todos los PDFs publicados (${state.convocatorias.size})")
                    }
                }
            }
        } else {
            val totalSavedPages = state.convocatorias.sumOf { it.pdfPageCount }
            val totalSavedBytes = state.convocatorias.sumOf { it.pdfFileSize }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Archivo de convocatorias publicadas",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${state.convocatorias.size} documentos · $totalSavedPages hojas guardadas · ${formatFileSize(totalSavedBytes)} en móvil",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Las convocatorias procesadas en GitHub se guardan en texto ligero sin ocupar PDFs en tu móvil. Los PDFs locales solo conservan las hojas útiles.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = pdfQuery,
                        onValueChange = { pdfQuery = it },
                        placeholder = { Text("Buscar por fecha, título, versión…") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (pdfQuery.isNotEmpty()) {
                                IconButton(onClick = { pdfQuery = "" }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Limpiar búsqueda")
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pdf_archive_search")
                    )
                }

                if (filteredConvs.isEmpty()) {
                    item {
                        EmptyStateBox(
                            icon = Icons.Outlined.PictureAsPdf,
                            title = "Sin PDFs que coincidan",
                            description = "Prueba con otra fecha o limpia la búsqueda."
                        )
                    }
                } else {
                    items(filteredConvs, key = { it.id }) { conv ->
                        val convPlazas = plazasByConv[conv.id].orEmpty()
                        val byGroup = convPlazas.groupingBy { it.plaza.especialidadGrupo }.eachCount()
                        PdfArchiveCard(
                            conv = conv,
                            byGroup = byGroup,
                            onOpen = { onOpenConvocatoriaPdf(conv) },
                            onShare = { onShareLocalPdf(conv.pdfLocalPath, conv.titulo) },
                            onReprocess = { onReprocess(conv.id) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PdfArchiveCard(
    conv: ConvocatoriaEntity,
    byGroup: Map<String, Int>,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onReprocess: () -> Unit
) {
    val sourceLabel = when (conv.source) {
        "WEB_AUTO" -> "Web auto"
        "WEB_MANUAL" -> "Web manual"
        "GITHUB_ARCHIVE" -> "Nube GitHub (0 MB PDF)"
        "IMPORT_LOCAL" -> "Importado"
        else -> conv.source
    }
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pdf_archive_card_${conv.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Outlined.PictureAsPdf,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        conv.titulo,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                StatusPill(
                    label = if (conv.isActiveVersion) "v${conv.versionNumber} activa" else "v${conv.versionNumber} ant.",
                    color = if (conv.isActiveVersion) BadgeVacante else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val sizeSummary = if (conv.pdfLocalPath.isNotBlank() && conv.pdfFileSize > 0L) {
                "${conv.pdfPageCount} hojas · ${formatFileSize(conv.pdfFileSize)} en móvil"
            } else {
                "${conv.pdfPageCount} hojas · Solo datos (0 MB PDF)"
            }
            Text(
                "Doc.: ${MadridTime.formatDisplayDate(conv.fechaDocumento)} · $sourceLabel · $sizeSummary",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "${conv.matchingRowsExtracted} plazas guardadas de ${conv.totalRowsInPdf} filas del listado oficial",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (byGroup.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SpecialtyGroup.entries.forEach { g ->
                        val count = byGroup[g.name] ?: 0
                        if (count > 0) {
                            StatusPill(
                                label = "${g.shortLabel}: $count",
                                color = specialtyColor(g.name)
                            )
                        }
                    }
                }
            }

            if (conv.versionNumber > 1) {
                Text(
                    "Cambios vs versión previa: +${conv.addedCount} nuevas, ${conv.modifiedCount} mod., ${conv.removedCount} retiradas",
                    style = MaterialTheme.typography.labelSmall,
                    color = BadgeSustitucion
                )
            }

            val hasLocal = conv.pdfLocalPath.isNotBlank()
            val hasRemoteUrl = conv.pdfUrl.startsWith("https://", ignoreCase = true)
            if (hasLocal || hasRemoteUrl) {
                Spacer(modifier = Modifier.height(2.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onOpen,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (hasLocal) "Abrir PDF" else "Abrir PDF web")
                    }
                    if (hasLocal) {
                        OutlinedButton(
                            onClick = onShare,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Compartir")
                        }
                        OutlinedButton(
                            onClick = onReprocess,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reprocesar")
                        }
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(Locale.forLanguageTag("es-ES"), "%.0f KB", kb)
    } else {
        String.format(Locale.forLanguageTag("es-ES"), "%.1f MB", kb / 1024.0)
    }
}

@Composable
private fun SectionCard(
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
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}
