package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.domain.MobileRecycledMaterial
import com.ecosuma.app.mobile.domain.MobileRecyclingMonth
import com.ecosuma.app.mobile.domain.groupByReportedUnit
import com.ecosuma.app.mobile.theme.MobileAccent
import com.ecosuma.app.mobile.theme.mobileStatusColors
import kotlin.math.roundToInt

@Composable
internal fun MobileActivityChart(months: List<MobileRecyclingMonth>) {
    CitizenCard(Modifier.fillMaxWidth()) {
        CitizenHeading("Actividad mensual")
        val maximum = months.maxOfOrNull { it.deliveries } ?: 0
        if (maximum <= 0L) {
            Text("Aún no hay entregas validadas en este periodo.", style = MaterialTheme.typography.bodyMedium)
        } else {
            val colors = MaterialTheme.colorScheme
            val totalDeliveries = months.sumOf { it.deliveries.coerceAtLeast(0L) }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colors.secondary, CircleShape))
                    Text("Entregas validadas", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    "Total: ${totalDeliveries.citizenNumber()}",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant
                )
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom
            ) {
                for (month in months) {
                    val deliveries = month.deliveries.citizenNumber()
                    Column(
                        Modifier.widthIn(min = 44.dp).clearAndSetSemantics {
                            contentDescription = "${month.period.monthSpoken()}, $deliveries entregas validadas"
                        },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(deliveries, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        Canvas(Modifier.size(width = 30.dp, height = 82.dp)) {
                            val line = size.height - 1.dp.toPx()
                            val ratio = (month.deliveries.toDouble() / maximum).coerceIn(0.0, 1.0)
                            if (ratio > 0.0) {
                                val height = (line * ratio).toFloat().coerceAtLeast(2.dp.toPx())
                                drawRoundRect(
                                    colors.secondary,
                                    Offset(0f, line - height),
                                    Size(size.width, height),
                                    CornerRadius(4.dp.toPx())
                                )
                            }
                            drawLine(colors.outlineVariant, Offset(0f, line), Offset(size.width, line), strokeWidth = 1.dp.toPx())
                        }
                        Text(month.period.monthLabel(), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MobileMaterialsChart(materials: List<MobileRecycledMaterial>) {
    CitizenCard(Modifier.fillMaxWidth()) {
        CitizenHeading("Materiales reciclados")
        if (materials.isEmpty()) {
            Text("Aún no hay materiales asociados a entregas validadas.", style = MaterialTheme.typography.bodyMedium)
        } else {
            val groups = materials.groupByReportedUnit()
            if (groups.size > 1) {
                Text(
                    "Cantidades agrupadas por unidad de medida",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            groups.entries.forEachIndexed { index, (unit, group) ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MaterialQuantityGroup(unit, group)
            }
        }
    }
}

@Composable
private fun MaterialQuantityGroup(unit: String, materials: List<MobileRecycledMaterial>) {
    val scheme = MaterialTheme.colorScheme
    val status = mobileStatusColors
    val fifthColor = if (scheme.background.luminance() < 0.5f) MobileAccent.Lavender.darkAction else MobileAccent.Lavender.brandColor
    val palette = listOf(scheme.secondary, status.information, status.warning, scheme.error, fifthColor)
    val proportions = materialChartProportions(unit, materials.map { it.quantity })
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val description = unit.ifBlank { "Unidad no disponible" }
        Text(description, style = MaterialTheme.typography.titleSmall)
        if (proportions.isNotEmpty()) {
            Canvas(Modifier.size(112.dp).align(Alignment.CenterHorizontally).padding(10.dp).clearAndSetSemantics {}) {
                var angle = -90f
                val stroke = Stroke(width = 14.dp.toPx())
                val radiusInset = stroke.width / 2
                val segmentSize = Size(size.width - stroke.width, size.height - stroke.width)
                proportions.forEachIndexed { index, sweep ->
                    drawArc(
                        color = palette[index % palette.size],
                        startAngle = angle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(radiusInset, radiusInset),
                        size = segmentSize,
                        style = stroke
                    )
                    angle += sweep
                }
            }
        }
        for ((index, material) in materials.withIndex()) {
            val percentageLabel = proportions.getOrNull(index)
                ?.takeIf { it > 0f && proportions.size > 1 }
                ?.let { "${(it / 360f * 100f).roundToInt()}%" }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (proportions.isNotEmpty()) {
                    Box(Modifier.size(10.dp).background(palette[index % palette.size], CircleShape))
                }
                Text(material.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                val quantityText = listOf(material.quantity.citizenNumber(), unit).filter(String::isNotBlank).joinToString(" ")
                Text(
                    if (percentageLabel != null) "$quantityText · $percentageLabel" else quantityText,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

internal fun materialChartProportions(unit: String, quantities: List<Double>): List<Float> {
    if (unit.isBlank()) return emptyList()
    val safe = quantities.map { it.takeIf { q -> q.isFinite() && q > 0.0 } ?: 0.0 }
    val biggest = safe.maxOrNull() ?: 0.0
    if (biggest <= 0.0) return emptyList()
    val scaled = safe.map { it / biggest }
    val total = scaled.sum()
    return if (total > 0.0) scaled.map { (it / total * 360.0).toFloat() } else emptyList()
}

private val monthNames = listOf(
    "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"
)

private fun String.monthName(): String? =
    split('-').getOrNull(1)?.toIntOrNull()?.let { monthNames.getOrNull(it - 1) }

private fun String.monthLabel(): String = monthName()?.take(3) ?: this

private fun String.monthSpoken(): String {
    val parts = split('-')
    val year = parts.firstOrNull().orEmpty()
    val month = parts.getOrNull(1)?.toIntOrNull()?.let { monthNames.getOrNull(it - 1) }
    return if (month != null && year.isNotBlank()) "$month de $year" else this
}
