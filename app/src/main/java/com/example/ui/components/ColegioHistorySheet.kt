package com.example.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.CentroEntity
import com.example.data.db.PlazaConCentro
import com.example.data.geo.ValenciaGeoCatalog
import com.example.data.holidays.MadridTime
import com.example.data.model.ColegioSummary
import com.example.data.model.SpecialtyGroup
import com.example.data.pdf.CoverageStatus
import com.example.data.pdf.PlazaPersistenceAnalyzer
import com.example.data.pdf.PlazaPersistenceMetric
import com.example.data.pdf.SchoolPersistenceSummary
import com.example.ui.theme.indeterminadaColor
import com.example.ui.theme.sustitucionColor
import com.example.ui.theme.vacanteColor
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ColegioHistorySheet(
    colegio: ColegioSummary,
    plazas: List<PlazaConCentro>,
    centroEntity: CentroEntity?,
    persistenceSummary: SchoolPersistenceSummary? = null,
    persistenceMetricsByKey: Map<String, PlazaPersistenceMetric> = emptyMap(),
    onDismiss: () -> Unit,
    onOpenMap: (CentroEntity) -> Unit,
    onOpenPdfForConv: (Long) -> Unit
) {
    val context = LocalContext.current
    val sortedPlazas = plazas.sortedWith(
        compareByDescending<PlazaConCentro> { it.plaza.fechaAdjudicacion }
            .thenBy { it.plaza.especialidadCodigo }
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.School, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Código ${colegio.codigo}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = colegio.nombre.ifBlank { colegio.codigo },
                style = MaterialTheme.typography.headlineSmall
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Outlined.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = buildString {
                        append(colegio.localidad)
                        if (colegio.pedania.isNotBlank()) append(" (${colegio.pedania})")
                        append(" · ").append(colegio.provincia)
                        if (!colegio.barrioValencia.isNullOrBlank()) {
                            append(" · ").append(colegio.barrioValencia)
                            if (!colegio.distritoValencia.isNullOrBlank()) {
                                append(" (${colegio.distritoValencia})")
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (colegio.totalOfertadas > 0) {
                    StatusPill(label = "${colegio.totalOfertadas} ofertadas", color = MaterialTheme.colorScheme.primary)
                    StatusPill(label = "${colegio.vacantes} vacantes", color = vacanteColor())
                    StatusPill(label = "${colegio.sustitucionesDeterminadas} sust. det.", color = sustitucionColor())
                    StatusPill(label = "${colegio.sustitucionesIndeterminadas} sust. indet.", color = indeterminadaColor())
                } else {
                    StatusPill(label = "Centro público · Sin plazas ofertadas aún", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (sortedPlazas.isNotEmpty() && persistenceSummary != null && persistenceSummary.plazasUnicas > 0) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (persistenceSummary.cubiertasInmediatas > 0) {
                        StatusPill(
                            label = "${persistenceSummary.cubiertasInmediatas} cubiertas en 1.ª",
                            color = vacanteColor()
                        )
                    }
                    if (persistenceSummary.reiteradasSinCubrir > 0) {
                        StatusPill(
                            label = "${persistenceSummary.reiteradasSinCubrir} repetidas sin cubrir",
                            color = sustitucionColor()
                        )
                    }
                    if (persistenceSummary.cubiertasTrasReiteracion > 0) {
                        StatusPill(
                            label = "${persistenceSummary.cubiertasTrasReiteracion} cubiertas tras repetir",
                            color = indeterminadaColor()
                        )
                    }
                    if (persistenceSummary.desiertasEnResolucion > 0) {
                        StatusPill(
                            label = "${persistenceSummary.desiertasEnResolucion} sin adjudicar",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            val effCentro = centroEntity ?: CentroEntity(
                codigo = colegio.codigo,
                nombre = colegio.nombre,
                localidad = colegio.localidad,
                pedania = colegio.pedania,
                provincia = colegio.provincia,
                latitud = colegio.latitud,
                longitud = colegio.longitud,
                barrioValencia = colegio.barrioValencia,
                distritoValencia = colegio.distritoValencia,
                geoSource = colegio.geoSource
            )

            if (effCentro.latitud != null && effCentro.longitud != null) {
                FilledTonalButton(
                    onClick = { onOpenMap(effCentro) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Outlined.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ver en mapa")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        ValenciaGeoCatalog.openSchoolInGoogleMaps(
                            context = context,
                            nombre = effCentro.nombre,
                            localidad = effCentro.localidad,
                            provincia = effCentro.provincia,
                            codigo = effCentro.codigo
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("colegio_google_maps_button")
                ) {
                    Icon(Icons.Outlined.Directions, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Google Maps", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = {
                        ValenciaGeoCatalog.openSchoolInGoogleBrowser(
                            context = context,
                            nombre = effCentro.nombre,
                            localidad = effCentro.localidad,
                            provincia = effCentro.provincia,
                            codigo = effCentro.codigo
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("colegio_google_search_button")
                ) {
                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ver en Google", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            HorizontalDivider()
            Text(
                text = "Historial de plazas ofertadas (${sortedPlazas.size})",
                style = MaterialTheme.typography.titleMedium
            )

            if (sortedPlazas.isEmpty()) {
                Text(
                    text = "Todavía no han salido plazas en las convocatorias cargadas para este centro público.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            sortedPlazas.forEach { item ->
                val p = item.plaza
                val horasLabel = if (p.horasInferidaCompleta) {
                    "23 h (completa)"
                } else {
                    "${String.format(Locale.forLanguageTag("es-ES"), "%.1f", p.horas).removeSuffix(",0")} h/sem"
                }
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = MadridTime.formatDisplayDate(p.fechaAdjudicacion),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Lloc ${p.lloc}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusPill(
                                label = "${SpecialtyGroup.fromNameOrDefault(p.especialidadGrupo).shortLabel} (${p.especialidadCodigo})",
                                color = specialtyColor(p.especialidadGrupo)
                            )
                            StatusPill(
                                label = p.tipoPlaza,
                                color = tipoColor(p.tipoPlaza, p.esSustitucionConfirmada)
                            )
                            StatusPill(
                                label = horasLabel,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            if (p.reqLing.isNotBlank()) {
                                StatusPill(label = p.reqLing, color = MaterialTheme.colorScheme.secondary)
                            }
                            if (p.itinerante) {
                                StatusPill(label = "Itinerante", color = sustitucionColor())
                            }
                            val pKey = PlazaPersistenceAnalyzer.plazaKeyFor(
                                p.centroCodigo,
                                p.lloc,
                                p.especialidadCodigo
                            )
                            val pMetric = persistenceMetricsByKey[pKey]
                            if (pMetric != null) {
                                val badgeColor = when {
                                    pMetric.confirmadaPorResolucion -> vacanteColor()
                                    pMetric.estadoCobertura == CoverageStatus.REITERADA_NO_CUBIERTA -> sustitucionColor()
                                    pMetric.estadoCobertura == CoverageStatus.QUEDO_DESIERTA -> MaterialTheme.colorScheme.error
                                    pMetric.esNuevaRespectoAOtraDelCentro -> MaterialTheme.colorScheme.primary
                                    else -> indeterminadaColor()
                                }
                                StatusPill(
                                    label = PlazaPersistenceAnalyzer.detectSchoolTransitionNote(pMetric),
                                    color = badgeColor
                                )
                            }
                        }
                        if (p.observaciones.isNotBlank()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    Icons.Outlined.Notes,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = p.observaciones,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = { onOpenPdfForConv(p.convocatoriaId) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("PDF pág. ${p.pdfPage}")
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
