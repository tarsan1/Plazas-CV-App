package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.NamedCount
import com.example.data.model.SpecialtyGroup
import com.example.data.model.TimePoint
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.SpecFpaDark
import com.example.ui.theme.SpecFpaLight
import com.example.ui.theme.SpecInfantilDark
import com.example.ui.theme.SpecInfantilLight
import com.example.ui.theme.SpecInglesDark
import com.example.ui.theme.SpecInglesLight
import com.example.ui.theme.SpecPrimariaDark
import com.example.ui.theme.SpecPrimariaLight
import com.example.ui.theme.indeterminadaColor
import com.example.ui.theme.nuevaColor
import com.example.ui.theme.sustitucionColor
import com.example.ui.theme.vacanteColor

@Composable
@ReadOnlyComposable
fun appCardBorder(): BorderStroke = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

@Composable
fun appCardColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)

@Composable
fun appCardElevation() = CardDefaults.cardElevation(
    defaultElevation = if (LocalIsDarkTheme.current) 0.dp else 1.5.dp
)

@Composable
fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary
) {
    val isDark = LocalIsDarkTheme.current
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = appCardColors(),
        border = appCardBorder(),
        elevation = appCardElevation()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(accent.copy(alpha = if (isDark) 0.22f else 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkTheme.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = if (isDark) 0.20f else 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = if (isDark) 0.55f else 0.35f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
@ReadOnlyComposable
fun specialtyColor(grupo: String): Color {
    val dark = LocalIsDarkTheme.current
    return when (SpecialtyGroup.fromNameOrDefault(grupo)) {
        SpecialtyGroup.PRIMARIA -> if (dark) SpecPrimariaDark else SpecPrimariaLight
        SpecialtyGroup.INFANTIL -> if (dark) SpecInfantilDark else SpecInfantilLight
        SpecialtyGroup.INGLES -> if (dark) SpecInglesDark else SpecInglesLight
        SpecialtyGroup.FPA -> if (dark) SpecFpaDark else SpecFpaLight
    }
}

@Composable
@ReadOnlyComposable
fun tipoColor(tipo: String, esSustitucion: Boolean): Color = when {
    tipo.contains("INDETERMINAD", ignoreCase = true) -> indeterminadaColor()
    tipo.contains("DETERMINAD", ignoreCase = true) -> sustitucionColor()
    esSustitucion -> sustitucionColor()
    tipo.contains("VACANT", ignoreCase = true) -> vacanteColor()
    else -> nuevaColor()
}

@Composable
fun EmptyStateBox(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        if (action != null) {
            Spacer(modifier = Modifier.height(16.dp))
            action()
        }
    }
}

@Composable
fun HorizontalBarRanking(
    items: List<NamedCount>,
    barColor: Color,
    secondaryLabel: String? = null,
    onItemClick: ((NamedCount) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val maxVal = (items.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items.forEach { item ->
            val fraction = (item.count.toFloat() / maxVal.toFloat()).coerceIn(0.05f, 1f)
            val rowMod = if (onItemClick != null && item.key.isNotBlank()) {
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onItemClick(item) }
                    .padding(vertical = 6.dp, horizontal = 4.dp)
            } else {
                Modifier.fillMaxWidth()
            }
            Column(modifier = rowMod) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.subtitle.isNotBlank()) {
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (secondaryLabel != null && item.secondaryCount > 0) {
                            "${item.count} (${item.secondaryCount} $secondaryLabel)"
                        } else item.count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = barColor
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(barColor)
                    )
                }
            }
        }
    }
}

@Composable
fun EvolutionLineChart(
    points: List<TimePoint>,
    modifier: Modifier = Modifier
) {
    val lineOfertadas = MaterialTheme.colorScheme.primary
    val lineSust = sustitucionColor()
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val maxY = (points.maxOfOrNull { it.totalOfertadas } ?: 1).coerceAtLeast(1)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendDot(color = lineOfertadas, label = "Plazas ofertadas")
            LegendDot(color = lineSust, label = "Sustituciones confirmadas")
        }
        Spacer(modifier = Modifier.height(10.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
        ) {
            val w = size.width
            val h = size.height
            val padH = 16.dp.toPx()
            val padV = 12.dp.toPx()
            val plotW = (w - padH * 2).coerceAtLeast(1f)
            val plotH = (h - padV * 2).coerceAtLeast(1f)

            for (i in 0..3) {
                val y = padV + plotH * (i / 3f)
                drawLine(gridColor, Offset(padH, y), Offset(w - padH, y), strokeWidth = 1.dp.toPx())
            }

            if (points.isEmpty()) return@Canvas

            val stepX = if (points.size > 1) plotW / (points.size - 1) else 0f
            val pathTotal = Path()
            val pathSust = Path()

            points.forEachIndexed { idx, pt ->
                val x = if (points.size == 1) w / 2f else padH + stepX * idx
                val yTotal = padV + plotH * (1f - pt.totalOfertadas.toFloat() / maxY.toFloat())
                val ySust = padV + plotH * (1f - pt.sustituciones.toFloat() / maxY.toFloat())

                if (idx == 0) {
                    pathTotal.moveTo(x, yTotal)
                    pathSust.moveTo(x, ySust)
                } else {
                    pathTotal.lineTo(x, yTotal)
                    pathSust.lineTo(x, ySust)
                }

                drawCircle(lineOfertadas, radius = 4.dp.toPx(), center = Offset(x, yTotal))
                drawCircle(lineSust, radius = 3.5.dp.toPx(), center = Offset(x, ySust))
            }

            if (points.size > 1) {
                drawPath(pathTotal, lineOfertadas, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                drawPath(pathSust, lineSust, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = points.firstOrNull()?.label.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Máx: $maxY plazas",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = points.lastOrNull()?.label.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
