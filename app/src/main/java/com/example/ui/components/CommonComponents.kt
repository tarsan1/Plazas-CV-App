package com.example.ui.components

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
import com.example.ui.theme.BadgeNueva
import com.example.ui.theme.BadgeSustitucion
import com.example.ui.theme.BadgeVacante

@Composable
fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accent.copy(alpha = 0.14f)),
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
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
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

fun specialtyColor(grupo: String): Color = when (SpecialtyGroup.fromNameOrDefault(grupo)) {
    SpecialtyGroup.PRIMARIA -> Color(0xFF0D586B)
    SpecialtyGroup.INFANTIL -> Color(0xFF1F7A73)
    SpecialtyGroup.INGLES -> Color(0xFF2F6B9A)
    SpecialtyGroup.FPA -> Color(0xFF6B5B95)
}

fun tipoColor(tipo: String, esSustitucion: Boolean): Color = when {
    tipo.contains("INDETERMINAD", ignoreCase = true) -> Color(0xFFA8325D)
    tipo.contains("DETERMINAD", ignoreCase = true) -> BadgeSustitucion
    esSustitucion -> BadgeSustitucion
    tipo.contains("VACANT", ignoreCase = true) -> BadgeVacante
    else -> BadgeNueva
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
    val lineSust = BadgeSustitucion
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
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
