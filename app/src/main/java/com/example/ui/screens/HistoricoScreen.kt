package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.holidays.MadridTime
import com.example.ui.MainUiState
import com.example.ui.components.EmptyStateBox
import com.example.ui.components.EvolutionLineChart
import com.example.ui.components.HorizontalBarRanking
import com.example.ui.components.MetricCard
import com.example.ui.components.StatusPill
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.BadgeSustitucion
import com.example.ui.theme.BadgeVacante

@Composable
fun HistoricoScreen(
    state: MainUiState,
    onOpenLocalPdf: (String) -> Unit,
    onReprocess: (Long) -> Unit,
    onSelectColegio: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val s = state.summary

    if (state.allPlazas.isEmpty() && state.convocatorias.isEmpty()) {
        EmptyStateBox(
            icon = Icons.Outlined.Analytics,
            title = "Sin histórico todavía",
            description = "Cuando descargues o importes convocatorias oficiales verás la evolución, rankings por centro/localidad/barrio y la distinción real entre vacantes y sustituciones confirmadas.",
            modifier = modifier.fillMaxSize()
        )
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Resumen histórico" + if (state.filter.activeFilterCount > 0) " (filtros aplicados)" else "",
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
                SectionCard("Top barrios de València") {
                    HorizontalBarRanking(
                        items = s.topBarriosValencia.take(10),
                        barColor = MaterialTheme.colorScheme.secondary,
                        secondaryLabel = "sust."
                    )
                }
            }
        }

        item {
            Text("Archivo de convocatorias (PDFs locales)", style = MaterialTheme.typography.titleMedium)
        }

        items(state.convocatorias, key = { it.id }) { conv ->
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(conv.titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        StatusPill(
                            label = if (conv.isActiveVersion) "v${conv.versionNumber} activa" else "v${conv.versionNumber} ant.",
                            color = if (conv.isActiveVersion) BadgeVacante else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "${conv.matchingRowsExtracted} de ${conv.totalRowsInPdf} filas · ${conv.pdfPageCount} pág. · ${conv.source}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (conv.versionNumber > 1) {
                        Text(
                            "Cambios vs versión previa: +${conv.addedCount} nuevas, ${conv.modifiedCount} mod., ${conv.removedCount} retiradas",
                            style = MaterialTheme.typography.labelSmall,
                            color = BadgeSustitucion
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (conv.pdfLocalPath.isNotBlank()) {
                            FilledTonalButton(
                                onClick = { onOpenLocalPdf(conv.pdfLocalPath) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Abrir PDF")
                            }
                            FilledTonalButton(
                                onClick = { onReprocess(conv.id) },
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
