package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.PlazaConCentro
import com.example.data.geo.ValenciaGeoCatalog
import com.example.data.holidays.MadridTime
import com.example.data.model.ColegioSummary
import com.example.data.model.DateRangePreset
import com.example.data.model.JornadaFilter
import com.example.data.model.PlazaFilter
import com.example.data.model.PlazaSortOrder
import com.example.data.model.PlazaTypes
import com.example.data.model.SpecialtyGroup
import com.example.data.pdf.CoverageStatus
import com.example.data.pdf.GvaPdfExtractor
import com.example.data.pdf.PlazaPersistenceAnalyzer
import com.example.data.pdf.PlazaPersistenceMetric
import com.example.ui.MainUiState
import com.example.ui.components.EmptyStateBox
import com.example.ui.components.StatusPill
import com.example.ui.components.appCardBorder
import com.example.ui.components.appCardColors
import com.example.ui.components.appCardElevation
import com.example.ui.components.specialtyColor
import com.example.ui.components.tipoColor
import com.example.ui.theme.indeterminadaColor
import com.example.ui.theme.nuevaColor
import com.example.ui.theme.sustitucionColor
import com.example.ui.theme.vacanteColor
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlazasScreen(
    state: MainUiState,
    onUpdateFilter: ((PlazaFilter) -> PlazaFilter) -> Unit,
    onResetFilters: () -> Unit,
    onSelectPlaza: (PlazaConCentro?) -> Unit,
    onSelectColegio: (String) -> Unit,
    onExportCsv: () -> Unit,
    onOpenPdfForConv: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var modeIndex by remember { mutableIntStateOf(0) } // 0 = Plazas, 1 = Colegios
    var colegioQuery by remember { mutableStateOf("") }
    var showFiltersSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = showFiltersSheet || state.selectedPlaza != null) {
        if (state.selectedPlaza != null) onSelectPlaza(null)
        else showFiltersSheet = false
    }

    val filteredColegios = remember(state.colegios, colegioQuery) {
        val q = colegioQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) state.colegios
        else state.colegios.filter {
            it.nombre.lowercase(Locale.ROOT).contains(q) ||
                it.codigo.lowercase(Locale.ROOT).contains(q) ||
                it.localidad.lowercase(Locale.ROOT).contains(q) ||
                it.barrioValencia?.lowercase(Locale.ROOT)?.contains(q) == true
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Segmented toggle: Plazas / Colegios
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SegmentedButton(
                selected = modeIndex == 0,
                onClick = { modeIndex = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                modifier = Modifier.testTag("segment_plazas")
            ) {
                Text("Plazas (${state.filteredPlazas.size})")
            }
            SegmentedButton(
                selected = modeIndex == 1,
                onClick = { modeIndex = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                modifier = Modifier.testTag("segment_colegios")
            ) {
                Text("Colegios (${state.colegios.size})")
            }
        }

        if (modeIndex == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.filter.searchQuery,
                    onValueChange = { q -> onUpdateFilter { it.copy(searchQuery = q) } },
                    placeholder = { Text("Buscar centro, obs., localidad, lloc…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.filter.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onUpdateFilter { it.copy(searchQuery = "") } }) {
                                Icon(Icons.Outlined.Clear, contentDescription = "Limpiar búsqueda")
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("plazas_search_input")
                )

                IconButton(
                    onClick = { showFiltersSheet = true },
                    modifier = Modifier.testTag("plazas_filter_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (state.filter.activeFilterCount > 0) {
                                Badge { Text(state.filter.activeFilterCount.toString()) }
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.FilterList, contentDescription = "Filtros")
                    }
                }

                IconButton(
                    onClick = onExportCsv,
                    enabled = state.filteredPlazas.isNotEmpty(),
                    modifier = Modifier.testTag("export_csv_button")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = "Exportar CSV")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val scopeModeLabel = if (state.preferences.showAllHistory) {
                    "Todo histórico"
                } else {
                    state.latestOfferedConv?.let { "Listado ${MadridTime.formatDisplayDate(it.fechaAdjudicacion)}" } ?: "Último listado"
                }
                Text(
                    text = "${state.filteredPlazas.size} de ${state.scopedPlazas.size} plazas · $scopeModeLabel · ${state.preferences.globalSpecialtyScope.shortLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (state.filter.activeFilterCount > 0) {
                    TextButton(onClick = onResetFilters) { Text("Limpiar filtros") }
                }
            }

            if (state.filteredPlazas.isEmpty()) {
                EmptyStateBox(
                    icon = Icons.Outlined.School,
                    title = if (state.scopedPlazas.isEmpty()) "Aún no hay plazas" else "Sin resultados",
                    description = if (state.scopedPlazas.isEmpty()) {
                        "Conecta tu cuenta de Google en Inicio para leer tus convocatorias en directo desde Firestore, o pulsa «Comprobar» (solo 120, 121, 128 y 153)."
                    } else {
                        "Prueba a ajustar o limpiar los filtros activos."
                    },
                    action = if (state.filter.activeFilterCount > 0) {
                        { OutlinedButton(onClick = onResetFilters) { Text("Restablecer filtros") } }
                    } else null
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = state.filteredPlazas, key = { it.plaza.id }) { item ->
                        val pKey = PlazaPersistenceAnalyzer.plazaKeyFor(
                            item.plaza.centroCodigo,
                            item.plaza.lloc,
                            item.plaza.especialidadCodigo
                        )
                        PlazaCard(
                            item = item,
                            persistenceMetric = state.persistenceMetricsByKey[pKey],
                            onClick = { onSelectPlaza(item) }
                        )
                    }
                }
            }
        } else {
            // --- Directorio de Colegios ---
            OutlinedTextField(
                value = colegioQuery,
                onValueChange = { colegioQuery = it },
                placeholder = { Text("Buscar colegio, código, localidad o barrio…") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (colegioQuery.isNotEmpty()) {
                        IconButton(onClick = { colegioQuery = "" }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Limpiar búsqueda")
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("colegios_search_input")
            )

            if (filteredColegios.isEmpty()) {
                EmptyStateBox(
                    icon = Icons.Outlined.School,
                    title = "Sin colegios todavía",
                    description = "Cuando descargues o importes convocatorias aparecerán aquí todos los colegios con su historial completo de plazas y horas."
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = filteredColegios, key = { it.codigo }) { col ->
                        ColegioCard(colegio = col, onClick = { onSelectColegio(col.codigo) })
                    }
                }
            }
        }
    }

    if (showFiltersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFiltersSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            FiltersSheetContent(
                state = state,
                onUpdateFilter = onUpdateFilter,
                onResetFilters = onResetFilters,
                onClose = { showFiltersSheet = false }
            )
        }
    }

    val selected = state.selectedPlaza
    if (selected != null) {
        ModalBottomSheet(
            onDismissRequest = { onSelectPlaza(null) },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            val selKey = PlazaPersistenceAnalyzer.plazaKeyFor(
                selected.plaza.centroCodigo,
                selected.plaza.lloc,
                selected.plaza.especialidadCodigo
            )
            PlazaDetailSheet(
                item = selected,
                persistenceMetric = state.persistenceMetricsByKey[selKey],
                onOpenPdf = { onOpenPdfForConv(selected.plaza.convocatoriaId) },
                onOpenColegio = {
                    onSelectPlaza(null)
                    onSelectColegio(selected.plaza.centroCodigo)
                },
                onClose = { onSelectPlaza(null) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColegioCard(
    colegio: ColegioSummary,
    onClick: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = colegio.nombre.ifBlank { colegio.codigo },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(label = "${colegio.totalOfertadas} plazas", color = MaterialTheme.colorScheme.primary)
            }
            Text(
                text = buildString {
                    append(colegio.codigo).append(" · ").append(colegio.localidad)
                    if (!colegio.barrioValencia.isNullOrBlank()) append(" · ${colegio.barrioValencia}")
                    append(" · Última: ${MadridTime.formatDisplayDate(colegio.ultimaFecha)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(label = "Vac: ${colegio.vacantes}", color = vacanteColor())
                StatusPill(label = "Sust. det.: ${colegio.sustitucionesDeterminadas}", color = sustitucionColor())
                StatusPill(label = "Sust. indet.: ${colegio.sustitucionesIndeterminadas}", color = indeterminadaColor())
                val rangeText = if (colegio.horasMin == colegio.horasMax) {
                    "${String.format(Locale.forLanguageTag("es-ES"), "%.1f", colegio.horasMax).removeSuffix(",0")} h"
                } else {
                    "${String.format(Locale.forLanguageTag("es-ES"), "%.1f", colegio.horasMin).removeSuffix(",0")}–${String.format(Locale.forLanguageTag("es-ES"), "%.1f", colegio.horasMax).removeSuffix(",0")} h"
                }
                StatusPill(label = rangeText, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlazaCard(
    item: PlazaConCentro,
    persistenceMetric: PlazaPersistenceMetric? = null,
    onClick: () -> Unit
) {
    val p = item.plaza
    val c = item.centro
    val specAccent = specialtyColor(p.especialidadGrupo)
    val horasText = if (p.horasInferidaCompleta) {
        "23 h (completa)"
    } else {
        "${String.format(Locale.forLanguageTag("es-ES"), "%.1f", p.horas).removeSuffix(",0")} h"
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation(),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("plaza_card_${p.id}")
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(specAccent)
            )
            Column(modifier = Modifier.weight(1f).padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        label = "${SpecialtyGroup.fromNameOrDefault(p.especialidadGrupo).shortLabel} (${p.especialidadCodigo})",
                        color = specAccent
                    )
                    if (p.diffStatus == "NUEVA" || p.diffStatus == "MODIFICADA") {
                        StatusPill(
                            label = if (p.diffStatus == "NUEVA") "Nueva" else "Modificada",
                            color = if (p.diffStatus == "NUEVA") nuevaColor() else sustitucionColor()
                        )
                    }
                }
                Text(
                    text = MadridTime.formatDisplayDate(p.fechaAdjudicacion),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = p.centroNombre.ifBlank { p.centroCodigo },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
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
                        append(p.localidad)
                        if (p.pedania.isNotBlank()) append(" (${p.pedania})")
                        append(" · ").append(p.provincia)
                        if (!c?.barrioValencia.isNullOrBlank()) append(" · ${c?.barrioValencia}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(label = p.tipoPlaza, color = tipoColor(p.tipoPlaza, p.esSustitucionConfirmada))
                StatusPill(label = horasText, color = MaterialTheme.colorScheme.tertiary)
                if (p.reqLing.isNotBlank()) {
                    StatusPill(label = p.reqLing, color = MaterialTheme.colorScheme.secondary)
                }
                if (p.itinerante) {
                    StatusPill(label = "Itinerante", color = sustitucionColor())
                }
                if (persistenceMetric != null && (
                        persistenceMetric.confirmadaPorResolucion ||
                            persistenceMetric.estadoCobertura == CoverageStatus.REITERADA_NO_CUBIERTA ||
                            persistenceMetric.estadoCobertura == CoverageStatus.QUEDO_DESIERTA ||
                            persistenceMetric.esNuevaRespectoAOtraDelCentro
                        )
                ) {
                    val pColor = when {
                        persistenceMetric.confirmadaPorResolucion -> vacanteColor()
                        persistenceMetric.estadoCobertura == CoverageStatus.REITERADA_NO_CUBIERTA -> sustitucionColor()
                        persistenceMetric.estadoCobertura == CoverageStatus.QUEDO_DESIERTA -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                    StatusPill(
                        label = PlazaPersistenceAnalyzer.detectSchoolTransitionNote(persistenceMetric),
                        color = pColor
                    )
                }
            }

            if (p.observaciones.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Outlined.Notes,
                        contentDescription = "Observaciones",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = p.observaciones,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FiltersSheetContent(
    state: MainUiState,
    onUpdateFilter: ((PlazaFilter) -> PlazaFilter) -> Unit,
    onResetFilters: () -> Unit,
    onClose: () -> Unit
) {
    val f = state.filter
    val provincias = remember(state.allPlazas) {
        (state.allPlazas.map { it.plaza.provincia }.filter { it.isNotBlank() } + listOf("Alacant", "Castelló", "València"))
            .distinct().sorted()
    }
    // Always display all 3 canonical types even if a single PDF only contains one!
    val tipos = remember(state.allPlazas) {
        (PlazaTypes.CANONICAL_ORDER + state.allPlazas.map { it.plaza.tipoPlaza }.filter { it.isNotBlank() })
            .distinct()
    }
    val barrios = remember(state.allPlazas) {
        state.allPlazas.mapNotNull { item ->
            val loc = item.centro?.localidad ?: item.plaza.localidad
            val ped = item.centro?.pedania ?: item.plaza.pedania
            val b = item.centro?.barrioValencia?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!ValenciaGeoCatalog.isValenciaCiudadCenter(loc, ped, b)) return@mapNotNull null
            if (!ValenciaGeoCatalog.isUrbanBarrio(b, item.centro.distritoValencia.orEmpty())) return@mapNotNull null
            ValenciaGeoCatalog.canonicalUrbanBarrioLabel(b)
        }.distinct().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { ValenciaGeoCatalog.normalizeKey(it) })
    }
    val pueblos = remember(state.allPlazas) {
        state.allPlazas.mapNotNull { item ->
            val loc = (item.centro?.localidad?.ifBlank { item.plaza.localidad } ?: item.plaza.localidad).trim()
            val ped = item.centro?.pedania ?: item.plaza.pedania
            if (loc.isBlank() || ValenciaGeoCatalog.isValenciaCiudadCenter(loc, ped, item.centro?.barrioValencia)) {
                null
            } else {
                loc
            }
        }.distinct().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { ValenciaGeoCatalog.normalizeKey(it) })
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Filtros y ordenación", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onResetFilters) { Text("Limpiar") }
        }

        Text("Especialidad (Maestros)", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpecialtyGroup.entries.forEach { g ->
                FilterChip(
                    selected = g.name in f.specialties,
                    onClick = {
                        onUpdateFilter { cur ->
                            val next = if (g.name in cur.specialties) cur.specialties - g.name else cur.specialties + g.name
                            cur.copy(specialties = next)
                        }
                    },
                    label = { Text(g.shortLabel) }
                )
            }
        }

        Text("Tipo de plaza", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tipos.forEach { t ->
                FilterChip(
                    selected = t in f.tiposPlaza,
                    onClick = {
                        onUpdateFilter { cur ->
                            val next = if (t in cur.tiposPlaza) cur.tiposPlaza - t else cur.tiposPlaza + t
                            cur.copy(tiposPlaza = next)
                        }
                    },
                    label = { Text(t) }
                )
            }
        }

        Text("Provincia o València ciudad", style = MaterialTheme.typography.titleSmall)
        Text(
            "«València ciudad» incluye solo centros del casco urbano (sin pueblos de la provincia).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = f.onlyValenciaCiudad,
                onClick = {
                    onUpdateFilter { cur ->
                        cur.copy(onlyValenciaCiudad = !cur.onlyValenciaCiudad)
                    }
                },
                label = { Text("València ciudad") },
                modifier = Modifier.testTag("plazas_filter_valencia_ciudad")
            )
            provincias.forEach { prov ->
                FilterChip(
                    selected = prov in f.provincias,
                    onClick = {
                        onUpdateFilter { cur ->
                            val next = if (prov in cur.provincias) cur.provincias - prov else cur.provincias + prov
                            cur.copy(provincias = next)
                        }
                    },
                    label = { Text(if (prov.equals("València", ignoreCase = true)) "València (prov.)" else prov) }
                )
            }
        }

        Text("Jornada", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JornadaFilter.entries.forEach { j ->
                FilterChip(
                    selected = f.jornada == j,
                    onClick = { onUpdateFilter { it.copy(jornada = j) } },
                    label = { Text(j.label) }
                )
            }
        }

        Text("Periodo", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(DateRangePreset.TODAS, DateRangePreset.ULTIMA, DateRangePreset.DIAS_7, DateRangePreset.DIAS_30, DateRangePreset.MESES_3, DateRangePreset.MESES_12).forEach { preset ->
                FilterChip(
                    selected = f.datePreset == preset,
                    onClick = { onUpdateFilter { it.copy(datePreset = preset) } },
                    label = { Text(preset.label) }
                )
            }
        }

        Text("Características", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = f.soloSinReqLing,
                onClick = { onUpdateFilter { it.copy(soloSinReqLing = !it.soloSinReqLing) } },
                label = { Text("Sin req. lingüístico") }
            )
            FilterChip(
                selected = f.itinerante == true,
                onClick = { onUpdateFilter { it.copy(itinerante = if (it.itinerante == true) null else true) } },
                label = { Text("Solo itinerantes") }
            )
            FilterChip(
                selected = f.itinerante == false,
                onClick = { onUpdateFilter { it.copy(itinerante = if (it.itinerante == false) null else false) } },
                label = { Text("No itinerantes") }
            )
        }

        if (barrios.isNotEmpty()) {
            val selectedBarrioKeys = f.barriosValencia.map { ValenciaGeoCatalog.canonicalBarrioKey(it) }.toSet()
            val selectedBarrioCount = barrios.count {
                ValenciaGeoCatalog.canonicalBarrioKey(it) in selectedBarrioKeys
            }
            val allBarriosSelected = selectedBarrioCount == barrios.size
            val toggleAllState = when {
                selectedBarrioCount == 0 -> ToggleableState.Off
                allBarriosSelected -> ToggleableState.On
                else -> ToggleableState.Indeterminate
            }
            val toggleAllBarrios = {
                onUpdateFilter { cur ->
                    cur.copy(barriosValencia = if (allBarriosSelected) emptySet() else barrios.toSet())
                }
            }

            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Barrios de València ciudad (${barrios.size})", style = MaterialTheme.typography.titleSmall)
                if (f.barriosValencia.isNotEmpty()) {
                    TextButton(onClick = { onUpdateFilter { it.copy(barriosValencia = emptySet()) } }) {
                        Text("Desmarcar todos")
                    }
                }
            }
            Text(
                "Solo casco urbano · separados de los pueblos",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                onClick = toggleAllBarrios,
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TriStateCheckbox(state = toggleAllState, onClick = toggleAllBarrios)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (allBarriosSelected) "Desmarcar todos los barrios" else "Marcar todos los barrios (${barrios.size})",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                barrios.forEach { barrio ->
                    val sel = ValenciaGeoCatalog.isBarrioSelected(barrio, f.barriosValencia)
                    val key = ValenciaGeoCatalog.canonicalBarrioKey(barrio)
                    FilterChip(
                        selected = sel,
                        onClick = {
                            onUpdateFilter { cur ->
                                val next = if (sel) {
                                    cur.barriosValencia.filterNot {
                                        ValenciaGeoCatalog.canonicalBarrioKey(it) == key
                                    }.toSet()
                                } else {
                                    cur.barriosValencia + barrio
                                }
                                cur.copy(barriosValencia = next)
                            }
                        },
                        label = { Text(barrio) }
                    )
                }
            }
        }

        if (pueblos.isNotEmpty()) {
            HorizontalDivider()
            Text("Pueblos y municipios (${pueblos.size})", style = MaterialTheme.typography.titleSmall)
            Text(
                "Separados de los barrios de València ciudad",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pueblos.take(30).forEach { pueblo ->
                    FilterChip(
                        selected = pueblo in f.localidades,
                        onClick = {
                            onUpdateFilter { cur ->
                                val next = if (pueblo in cur.localidades) cur.localidades - pueblo else cur.localidades + pueblo
                                cur.copy(localidades = next)
                            }
                        },
                        label = { Text(pueblo) }
                    )
                }
            }
        }

        Text("Ordenación", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlazaSortOrder.entries.forEach { s ->
                FilterChip(
                    selected = f.sortOrder == s,
                    onClick = { onUpdateFilter { it.copy(sortOrder = s) } },
                    label = { Text(s.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text("Aplicar (${state.filteredPlazas.size} plazas)")
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun PlazaDetailSheet(
    item: PlazaConCentro,
    persistenceMetric: PlazaPersistenceMetric? = null,
    onOpenPdf: () -> Unit,
    onOpenColegio: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val p = item.plaza
    val c = item.centro
    val itinerantes = remember(p.itineranteDetalleJson) { GvaPdfExtractor.parseItineranteJson(p.itineranteDetalleJson) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatusPill(
            label = "${p.especialidadCodigo} · ${p.especialidadNombre}",
            color = specialtyColor(p.especialidadGrupo)
        )
        Text(p.centroNombre.ifBlank { p.centroCodigo }, style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "${p.localidad}${if (p.pedania.isNotBlank()) " - ${p.pedania}" else ""} · ${p.provincia}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!c?.barrioValencia.isNullOrBlank()) {
            Text(
                text = "Barrio de València: ${c?.barrioValencia}${if (!c?.distritoValencia.isNullOrBlank()) " (${c?.distritoValencia})" else ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        HorizontalDivider()
        DetailRow(Icons.Outlined.School, "Tipo / Código / Lloc", "${p.tipoPlaza} · ${p.centroCodigo} · Lloc ${p.lloc}")
        DetailRow(
            Icons.Outlined.Schedule,
            "Jornada",
            if (p.horasInferidaCompleta) "23,0 h/sem (jornada completa inferida: columna HORES vacía)" else "${p.horas} h/sem (original: ${p.horasRaw})"
        )
        DetailRow(
            Icons.Outlined.Translate,
            "Requisito lingüístico",
            p.reqLing.ifBlank { "Sin requisito adicional" }
        )
        DetailRow(
            Icons.Outlined.DirectionsCar,
            "Itinerante / Compartida",
            if (p.itinerante) "Sí" else "No"
        )
        if (p.observaciones.isNotBlank()) {
            DetailRow(Icons.Outlined.Notes, "Observaciones", p.observaciones)
        }
        if (persistenceMetric != null) {
            DetailRow(
                Icons.Outlined.Schedule,
                "Seguimiento en resoluciones",
                PlazaPersistenceAnalyzer.detectSchoolTransitionNote(persistenceMetric)
            )
        }
        DetailRow(
            Icons.Outlined.PictureAsPdf,
            "Origen PDF",
            "Adjudicación ${MadridTime.formatDisplayDate(p.fechaAdjudicacion)} · pág. ${p.pdfPage}, fila ${p.pdfRowNumber}"
        )

        if (itinerantes.isNotEmpty()) {
            HorizontalDivider()
            Text("Centros itinerantes / compartidos (${itinerantes.size})", style = MaterialTheme.typography.titleSmall)
            itinerantes.forEach { sub ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("${sub.codigo} · ${sub.nombre}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "${sub.localidad} · ${sub.horas} ${if (sub.especialidad.isNotBlank()) "· ${sub.especialidad}" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    ValenciaGeoCatalog.openSchoolInGoogleMaps(
                        context = context,
                        nombre = p.centroNombre,
                        localidad = p.localidad,
                        provincia = p.provincia,
                        codigo = p.centroCodigo
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("plaza_google_maps_button")
            ) {
                Icon(Icons.Outlined.Directions, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Google Maps", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = {
                    ValenciaGeoCatalog.openSchoolInGoogleBrowser(
                        context = context,
                        nombre = p.centroNombre,
                        localidad = p.localidad,
                        provincia = p.provincia,
                        codigo = p.centroCodigo
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("plaza_google_search_button")
            ) {
                Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Ver en Google", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onOpenColegio,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(Icons.Outlined.School, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Historial")
            }
            OutlinedButton(
                onClick = onOpenPdf,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Abrir PDF")
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun DetailRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
