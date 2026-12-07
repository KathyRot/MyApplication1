package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.domain.MobileDashboard
import com.ecosuma.app.mobile.domain.MobileHighlightedAnnouncement
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.ecosuma.app.mobile.domain.MobileDelivery
import com.ecosuma.app.mobile.domain.MobileUser
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.ui.MobileCitizenLoad

@Composable
internal fun MobileHomeScreen(
    user: MobileUser,
    dashboard: MobileCitizenLoad<MobileDashboard>,
    history: MobileCitizenLoad<List<MobileDelivery>>,
    onOpen: (Page) -> Unit,
    onDelivery: (MobileDelivery) -> Unit,
    customization: MobileCustomization? = null,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: MobileHighlightedAnnouncement? = null,
    onAnnouncement: (Long) -> Unit = {}
) {
    CitizenPage(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            customization?.let { MobileEcoPersonajeArt(it, Modifier.size(72.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val name = user.nombre.ifBlank { user.fullName }
            Text(
                if (name.isBlank()) "¡Bienvenido!" else "¡Hola, $name!",
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium
            )
            user.colonia?.takeIf(String::isNotBlank)?.let { colony ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CitizenIcon(MobileCitizenIcon.Pin, Modifier.size(18.dp), color = MaterialTheme.colorScheme.secondary)
                    Text(colony, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
        }

        highlighted?.let { item -> MobileAnnouncementPanel(item) { onAnnouncement(item.id) } }
        CitizenLoadFeedback(dashboard, "resumen", onRefresh)
        val summary = dashboard.content
        if (summary != null) {
            CitizenPointsHero(summary.points.available.citizenNumber()) { onOpen(Page.Points) }
            DashboardMetrics(summary)
            MobileActivityChart(summary.months)
            MobileMaterialsChart(summary.materials)
        } else {
            CitizenLink("Consultar EcoPuntos", MobileCitizenIcon.Points) { onOpen(Page.Points) }
        }

        CitizenHeading("Actividad reciente")
        CitizenLoadFeedback(history, "entregas recientes", onRefresh)
        history.content?.let { entries ->
            if (entries.isEmpty()) {
                CitizenEmpty("Aún no tienes entregas registradas.")
            } else {
                for (entry in entries.take(3)) CitizenDeliveryRow(entry, compact = true) { onDelivery(entry) }
            }
        }
        CitizenLink("Ver historial de reciclaje", MobileCitizenIcon.History) { onOpen(Page.History) }

        CitizenHeading("Explora EcoSuma")
        CitizenLink("Materiales", MobileCitizenIcon.Leaf) { onOpen(Page.Materials) }
        CitizenLink("Centros de acopio", MobileCitizenIcon.Pin) { onOpen(Page.Centers) }
        CitizenLink("Talleres", MobileCitizenIcon.Calendar) { onOpen(Page.Workshops) }
        CitizenLink("Campañas", MobileCitizenIcon.Flag) { onOpen(Page.Campaigns) }
        CitizenLink("Anuncios", MobileCitizenIcon.Bell) { onOpen(Page.Announcements) }
        CitizenLink("Consejos ambientales", MobileCitizenIcon.Leaf) { onOpen(Page.Tips) }
    }
}

@Composable
internal fun CitizenPointsHero(balance: String, onOpen: (() -> Unit)? = null) {
    val forest = Color(0xFF174A36)
    val tint = Color(0xFFE4F2DF)
    val action = onOpen?.let { Modifier.clickable(role = Role.Button, onClickLabel = "Ver detalle de EcoPuntos", onClick = it) }
        ?: Modifier
    Box(
        Modifier.fillMaxWidth().clip(MobileComponentShapes.card)
            .background(Brush.horizontalGradient(listOf(Color(0xFF123E2D), Color(0xFF276045))))
            .then(action)
    ) {
        Canvas(Modifier.matchParentSize()) {
            val tip = Offset(size.width + 10.dp.toPx(), size.height * 0.12f)
            val stem = Offset(size.width - 94.dp.toPx(), size.height + 14.dp.toPx())
            val leaf = Path().apply {
                moveTo(stem.x, stem.y)
                cubicTo(stem.x - 30.dp.toPx(), tip.y + 20.dp.toPx(), tip.x - 50.dp.toPx(), tip.y, tip.x, tip.y)
                cubicTo(tip.x + 8.dp.toPx(), stem.y - 16.dp.toPx(), stem.x + 50.dp.toPx(), stem.y, stem.x, stem.y)
            }
            drawPath(leaf, tint.copy(alpha = 0.10f))
            drawLine(tint.copy(alpha = 0.15f), stem, tip, strokeWidth = 1.dp.toPx())
        }
        Row(
            Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(46.dp).background(tint, MobileComponentShapes.button),
                contentAlignment = Alignment.Center
            ) {
                CitizenIcon(MobileCitizenIcon.Points, color = forest)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("EcoPuntos disponibles", color = tint, style = MaterialTheme.typography.titleSmall)
                Text(balance, color = Color.White, style = MaterialTheme.typography.headlineLarge)
            }
            if (onOpen != null) CitizenIcon(MobileCitizenIcon.Chevron, color = Color.White)
        }
    }
}

@Composable
private fun DashboardMetrics(dashboard: MobileDashboard) {
    val rows = listOf(
        DashboardMetric("Kilogramos reciclados", dashboard.kilograms.citizenNumber(), MobileCitizenIcon.Weight),
        DashboardMetric("Entregas realizadas", dashboard.deliveries.citizenNumber(), MobileCitizenIcon.Leaf),
        DashboardMetric("Beneficios canjeados", dashboard.redeemedBenefits.citizenNumber(), MobileCitizenIcon.Gift)
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        if (maxWidth >= 340.dp && fontScale < 1.2f) {
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (metric in rows) DashboardMetricCard(metric, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (metric in rows) {
                    CitizenCard(Modifier.fillMaxWidth()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CitizenBadge(metric.icon)
                            Column(Modifier.weight(1f)) {
                                Text(metric.label, style = MaterialTheme.typography.bodyMedium)
                                Text(metric.value, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

private class DashboardMetric(val label: String, val value: String, val icon: MobileCitizenIcon)

@Composable
private fun DashboardMetricCard(metric: DashboardMetric, modifier: Modifier) {
    CitizenCard(modifier) {
        CitizenBadge(metric.icon)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(metric.value, style = MaterialTheme.typography.titleLarge)
            Text(
                metric.label, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
