package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileWorkshop
import com.ecosuma.app.mobile.domain.MobileWorkshopModality
import com.ecosuma.app.mobile.domain.MobileWorkshopStatus
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.theme.mobileStatusColors
import com.ecosuma.app.mobile.ui.MobileCitizenLoad

@Composable
internal fun MobileWorkshopsScreen(
    workshops: MobileCitizenLoad<List<MobileWorkshop>>,
    onOpenWorkshop: (MobileWorkshop) -> Unit,
    hasMore: Boolean,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (workshops.loading || workshops.failure != null) {
                item { CitizenLoadFeedback(workshops, "talleres", onRefresh) }
            }
            val list = workshops.content
            when {
                list?.isEmpty() == true -> item {
                    CitizenEmpty("No hay talleres programados en este momento.", MobileCitizenIcon.Calendar)
                }
                list != null -> items(list, key = { it.id }) { workshop ->
                    WorkshopRow(workshop) { onOpenWorkshop(workshop) }
                }
            }
            if (hasMore) item {
                Button(onClick = onLoadMore, enabled = !workshops.loading) { Text("Cargar más talleres") }
            }
        }
    }
}

@Composable
private fun WorkshopRow(workshop: MobileWorkshop, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = MobileComponentShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CitizenBadge(MobileCitizenIcon.Calendar)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(workshop.title, style = MaterialTheme.typography.titleSmall)
                Text(workshop.description, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WorkshopStatusBadge(workshop.status)
                    ModalityBadge(workshop.modality)
                }
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MobileWorkshopDetailScreen(
    detail: MobileCitizenLoad<MobileWorkshop>,
    cachedWorkshop: MobileWorkshop?,
    onVerifyRegistration: ((String) -> Unit) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current

    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val workshop = if (hidden) null else detail.content ?: cachedWorkshop
        CitizenLoadFeedback(detail, "este taller", onRefresh)

        if (workshop != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                CitizenHeading(workshop.title)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WorkshopStatusBadge(workshop.status)
                    ModalityBadge(workshop.modality)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MobileProgramImage(workshop.imageUrl)
                DetailField("Descripción", workshop.description)
                workshop.location?.let { loc ->
                    DetailField("Ubicación", loc)
                }
                workshop.startDate?.let { start ->
                    DetailField("Fecha de inicio", start.citizenDate())
                }
                workshop.endDate?.let { end ->
                    DetailField("Fecha de finalización", end.citizenDate())
                }
                workshop.capacity?.let { cap ->
                    DetailField("Capacidad informativa", "$cap personas")
                }

                val verified = detail.content?.takeUnless { detail.loading || detail.failure != null }
                if (verified?.registrationLink(System.currentTimeMillis()) != null) {
                    Button(
                        onClick = {
                            onVerifyRegistration { link ->
                                runCatching { uriHandler.openUri(link) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Abrir enlace de inscripción seguro en navegador externo" }
                    ) {
                        Text("Abrir Enlace de Inscripción")
                    }
                }
            }
        } else if (!detail.loading && detail.failure == null) {
            CitizenEmpty("La información de este taller no está disponible.", MobileCitizenIcon.Calendar)
        }
    }
}

@Composable
internal fun WorkshopStatusBadge(status: MobileWorkshopStatus?) {
    val semantics = mobileStatusColors
    val (bg, fg) = when (status) {
        MobileWorkshopStatus.Upcoming -> semantics.pending to semantics.onPending
        MobileWorkshopStatus.InProgress -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        MobileWorkshopStatus.Finished -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        MobileWorkshopStatus.Canceled -> semantics.rejected to semantics.onRejected
        null -> MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurface
    }
    Surface(color = bg, contentColor = fg, shape = MobileComponentShapes.button) {
        Text(status?.label ?: "Vigencia sin indicar", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun ModalityBadge(modality: MobileWorkshopModality?) {
    val label = modality?.label ?: return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MobileComponentShapes.button
    ) {
        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
