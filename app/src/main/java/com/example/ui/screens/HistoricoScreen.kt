package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import com.example.ui.components.appCardBorder
import com.example.ui.components.appCardColors
import com.example.ui.components.appCardElevation
import com.example.ui.components.specialtyColor
import com.example.ui.theme.indeterminadaColor
import com.example.ui.theme.sustitucionColor
import com.example.ui.theme.vacanteColor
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
    onSyncGeo: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val s = state.historicalSummary
    val allHistoricalColegios = state.historicalColegios
    val allHistoricalOffered = state.fullHistoryPlazas
    val tabIndex = state.historicoInitialTab.coerceIn(0, 2)
    var pdfQuery by remember { mutableStateOf("") }
    var centroQuery by remember { mutableStateOf("") }
    var centroFilter by remember { mutableStateOf(0) } // 0 = Todos, 1 = Con plazas, 2 = Sin plazas

    if (allHistoricalOffered.isEmpty() && state.convocatorias.isEmpty() && allHistoricalColegios.isEmpty() && !state.isSyncingGeo) {
        EmptyStateBox(
            icon = Icons.Outlined.Analytics,
            title = "Sin histórico todavía",
            description = "Cuando se carguen las convocatorias o el catálogo oficial de centros públicos verás la evolución, el directorio completo y los PDFs publicados.",
            modifier = modifier.fillMaxSize()
        )
        return
    }

    val plazasByConv = remember(allHistoricalOffered, state.adjudicatedPlazas) {
        (allHistoricalOffered + state.adjudicatedPlazas).groupBy { it.plaza.convocatoriaId }
    }

    val filteredConvs = remember(state.convocatorias, pdfQuery) {
        val q = pdfQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) state.convocatorias
        else state.convocatorias.filter { c ->
            listOf(
                c.titulo,
                c.fechaAdjudicacion,
                c.tipoDocumento,
                c.caracter,
                MadridTime.formatDisplayDate(c.fechaAdjudicacion),
                MadridTime.formatDisplayDate(c.fechaDocumento),
                c.source,
                "v${c.versionNumber}"
            ).any { it.lowercase(Locale.ROOT).contains(q) }
        }
    }

    val filteredCentros = remember(allHistoricalColegios, centroQuery, centroFilter) {
        val q = centroQuery.trim().lowercase(Locale.ROOT)
        allHistoricalColegios.filter { c ->
            val matchesFilter = when (centroFilter) {
                1 -> c.totalOfertadas > 0
                2 -> c.totalOfertadas == 0
                else -> true
            }
            if (!matchesFilter) return@filter false
            if (q.isEmpty()) true
            else listOfNotNull(
                c.nombre,
                c.codigo,
                c.localidad,
                c.provincia,
                c.barrioValencia,
                c.distritoValencia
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
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                modifier = Modifier.testTag("historico_tab_stats")
            ) {
                Text("Resumen", maxLines = 1)
            }
            SegmentedButton(
                selected = tabIndex == 1,
                onClick = { onSelectTab(1) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                modifier = Modifier.testTag("historico_tab_centros")
            ) {
                Text("Centros", maxLines = 1)
            }
            SegmentedButton(
                selected = tabIndex == 2,
                onClick = { onSelectTab(2) },
                shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                modifier = Modifier.testTag("historico_tab_pdfs")
            ) {
                Text("PDFs (${state.convocatorias.size})", maxLines = 1)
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
                            accent = vacanteColor(),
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
                            accent = sustitucionColor(),
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Sust. indeterminada",
                            value = s.totalSustitucionesIndeterminadas.toString(),
                            subtitle = "${s.centrosDistintos} centros · ${s.localidadesDistintas} loc.",
                            icon = Icons.Outlined.School,
                            accent = indeterminadaColor(),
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
                                barColor = sustitucionColor(),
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
                                barColor = vacanteColor(),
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
                        Icon(Icons.Outlined.School, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ver todos los centros públicos (${allHistoricalColegios.size})")
                    }
                }

                item {
                    OutlinedButton(
                        onClick = { onSelectTab(2) },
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
        } else if (tabIndex == 1) {
            val withPlazasCount = remember(allHistoricalColegios) { allHistoricalColegios.count { it.totalOfertadas > 0 } }
            val withoutPlazasCount = (allHistoricalColegios.size - withPlazasCount).coerceAtLeast(0)

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = appCardColors(),
                        border = appCardBorder(),
                        elevation = appCardElevation(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Centros públicos (${allHistoricalColegios.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                IconButton(
                                    onClick = onSyncGeo,
                                    enabled = !state.isSyncingGeo,
                                    modifier = Modifier.testTag("historico_sync_centros_button")
                                ) {
                                    if (state.isSyncingGeo) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Outlined.Sync, contentDescription = "Actualizar centros públicos")
                                    }
                                }
                            }
                            Text(
                                text = "Solo centros públicos (sin concertados ni privados). $withPlazasCount con plazas ofertadas · $withoutPlazasCount sin plazas aún.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.isSyncingGeo && !state.geoSyncProgress.isNullOrBlank()) {
                                Text(
                                    text = state.geoSyncProgress.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = centroQuery,
                        onValueChange = { centroQuery = it },
                        placeholder = { Text("Buscar centro, código, localidad, barrio…") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (centroQuery.isNotEmpty()) {
                                IconButton(onClick = { centroQuery = "" }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Limpiar búsqueda")
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("historico_centros_search")
                    )
                }

                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val chipColors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                        FilterChip(
                            selected = centroFilter == 0,
                            onClick = { centroFilter = 0 },
                            colors = chipColors,
                            label = { Text("Todos (${allHistoricalColegios.size})") },
                            modifier = Modifier.height(48.dp)
                        )
                        FilterChip(
                            selected = centroFilter == 1,
                            onClick = { centroFilter = 1 },
                            colors = chipColors,
                            label = { Text("Con plazas ($withPlazasCount)") },
                            modifier = Modifier.height(48.dp)
                        )
                        FilterChip(
                            selected = centroFilter == 2,
                            onClick = { centroFilter = 2 },
                            colors = chipColors,
                            label = { Text("Sin plazas ($withoutPlazasCount)") },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                if (filteredCentros.isEmpty()) {
                    item {
                        EmptyStateBox(
                            icon = Icons.Outlined.School,
                            title = if (state.isSyncingGeo) "Cargando centros públicos…" else "Sin centros que coincidan",
                            description = if (state.isSyncingGeo) {
                                "Descargando el catálogo oficial de centros públicos de la Comunitat Valenciana."
                            } else {
                                "Prueba con otro filtro o actualiza el catálogo con el botón superior."
                            }
                        )
                    }
                } else {
                    items(filteredCentros, key = { it.codigo }) { c ->
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = appCardColors(),
                            border = appCardBorder(),
                            elevation = appCardElevation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectColegio(c.codigo) }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = c.nombre.ifBlank { c.codigo },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.LocationOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = buildString {
                                            append(c.codigo)
                                            if (c.localidad.isNotBlank()) append(" · ").append(c.localidad)
                                            if (c.provincia.isNotBlank()) append(" (").append(c.provincia).append(")")
                                            if (!c.barrioValencia.isNullOrBlank()) append(" · ").append(c.barrioValencia)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (c.totalOfertadas > 0) {
                                        StatusPill(label = "${c.totalOfertadas} ofertadas", color = MaterialTheme.colorScheme.primary)
                                        if (c.vacantes > 0) {
                                            StatusPill(label = "${c.vacantes} vac.", color = vacanteColor())
                                        }
                                        val totalSust = c.sustitucionesDeterminadas + c.sustitucionesIndeterminadas
                                        if (totalSust > 0) {
                                            StatusPill(label = "$totalSust sust.", color = sustitucionColor())
                                        }
                                    } else {
                                        StatusPill(
                                            label = "Sin plazas aún",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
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
                                text = "Pulsa cualquier convocatoria para descargar y ver únicamente las hojas de tus 4 especialidades (120, 121, 128 y 153). Nunca se guarda el PDF completo.",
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
    val isResolucion = conv.tipoDocumento == "ADJUDICACION_MAESTROS" || conv.tipoDocumento == "ANEXO_ADJUDICACION"
    val sourceLabel = when (conv.source) {
        "WEB_AUTO" -> "Web auto"
        "WEB_MANUAL" -> "Web manual"
        "GITHUB_ARCHIVE" -> "Nube GitHub (0 MB PDF)"
        "HISTORICO_GVA_BACKFILL", "GVA_ADMIN_SYNC" -> "Histórico GVA"
        "IMPORT_LOCAL" -> "Importado"
        else -> conv.source
    }
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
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
                        tint = if (isResolucion) vacanteColor() else MaterialTheme.colorScheme.primary
                    )
                    Text(
                        conv.titulo,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                StatusPill(
                    label = if (isResolucion) "Resolución" else "Oferta v${conv.versionNumber}",
                    color = if (isResolucion) vacanteColor() else MaterialTheme.colorScheme.secondary
                )
            }

            val hasLocal = conv.pdfLocalPath.isNotBlank() && java.io.File(conv.pdfLocalPath).exists()
            val hasRemoteUrl = conv.pdfUrl.trim().let {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            }
            val sizeSummary = if (hasLocal && conv.pdfFileSize > 0L) {
                "PDF recortado (4 esp.) · ${formatFileSize(conv.pdfFileSize)}"
            } else {
                "${conv.pdfPageCount} hojas PDF origen · Recorte 4 esp. bajo demanda"
            }
            Text(
                "Doc.: ${MadridTime.formatDisplayDate(conv.fechaDocumento)} · $sourceLabel · $sizeSummary",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                if (isResolucion) {
                    "${conv.matchingRowsExtracted} adjudicaciones anonimizadas (120, 121, 128, 153) de ${conv.totalRowsInPdf} filas"
                } else {
                    "${conv.matchingRowsExtracted} plazas guardadas (120, 121, 128, 153) de ${conv.totalRowsInPdf} filas"
                },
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
                    color = sustitucionColor()
                )
            }

            if (hasLocal || hasRemoteUrl) {
                Spacer(modifier = Modifier.height(2.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onOpen,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("open_trimmed_pdf_${conv.id}")
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (hasLocal) "Abrir PDF (4 esp.)" else "Ver PDF (4 esp.)")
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
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}
