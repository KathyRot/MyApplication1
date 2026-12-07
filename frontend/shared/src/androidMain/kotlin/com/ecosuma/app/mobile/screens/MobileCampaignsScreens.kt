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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileCampaign
import com.ecosuma.app.mobile.domain.MobileCampaignStatus
import com.ecosuma.app.mobile.domain.MobileCampaignCenter
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.theme.mobileStatusColors
import com.ecosuma.app.mobile.ui.MobileCitizenLoad

@Composable
internal fun MobileCampaignsScreen(
    campaigns: MobileCitizenLoad<List<MobileCampaign>>,
    onOpenCampaign: (MobileCampaign) -> Unit,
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
            if (campaigns.loading || campaigns.failure != null) {
                item { CitizenLoadFeedback(campaigns, "campañas", onRefresh) }
            }
            val list = campaigns.content
            when {
                list?.isEmpty() == true -> item {
                    CitizenEmpty("No hay campañas ambientales disponibles en este momento.", MobileCitizenIcon.Flag)
                }
                list != null -> items(list, key = { it.id }) { campaign ->
                    CampaignRow(campaign) { onOpenCampaign(campaign) }
                }
            }
            if (hasMore) item {
                Button(onClick = onLoadMore, enabled = !campaigns.loading) { Text("Cargar más campañas") }
            }
        }
    }
}

@Composable
private fun CampaignRow(campaign: MobileCampaign, onOpen: () -> Unit) {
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
            CitizenBadge(MobileCitizenIcon.Flag)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(campaign.title, style = MaterialTheme.typography.titleSmall)
                Text(campaign.environmentalGoal, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CampaignStatusBadge(campaign.status)
                    if (campaign.allowsDonations) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = MobileComponentShapes.button
                        ) {
                            Text("Admite Donaciones", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MobileCampaignDetailScreen(
    detail: MobileCitizenLoad<MobileCampaign>,
    cachedCampaign: MobileCampaign?,
    centersLoad: MobileCitizenLoad<List<MobileCampaignCenter>>,
    onDonateToCampaign: (Long) -> Unit,
    onOpenCenter: (MobileCampaignCenter) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val campaign = if (hidden) null else detail.content ?: cachedCampaign
        CitizenLoadFeedback(detail, "esta campaña", onRefresh)

        if (campaign != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                CitizenHeading(campaign.title)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CampaignStatusBadge(campaign.status)
                    if (campaign.allowsDonations) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = MobileComponentShapes.button
                        ) {
                            Text("Admite Donaciones", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MobileProgramImage(campaign.imageUrl)
                DetailField("Objetivo ambiental", campaign.environmentalGoal)
                DetailField("Descripción", campaign.description)
                campaign.location?.let { DetailField("Ubicación", it) }
                campaign.startDate?.let { start ->
                    DetailField("Fecha de inicio", start.citizenDate())
                }
                campaign.endDate?.let { end ->
                    DetailField("Fecha de término", end.citizenDate())
                }
                campaign.conditions?.let { cond ->
                    DetailField("Condiciones de participación", cond)
                }

                val hasEligibleCenter = centersLoad.content.orEmpty().any(MobileCampaignCenter::canReceiveDonation)
                if (detail.content?.allowsDonations == true && !detail.loading && detail.failure == null &&
                    campaign.status == MobileCampaignStatus.Active && hasEligibleCenter &&
                    !centersLoad.loading && centersLoad.failure == null
                ) {
                    Button(
                        onClick = { onDonateToCampaign(campaign.id) },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Ir al formulario de donación para esta campaña" }
                    ) {
                        Text("Donar a esta Campaña")
                    }
                }
            }

            CitizenHeading("Centros participantes")
            CitizenLoadFeedback(centersLoad, "centros participantes", onRefresh)
            val centersList = centersLoad.content
            when {
                centersList?.isEmpty() == true -> {
                    CitizenEmpty("Esta campaña no tiene centros participantes asignados aún.", MobileCitizenIcon.Pin)
                }
                centersList != null -> {
                    for (center in centersList) {
                        CitizenCard(Modifier.fillMaxWidth()) {
                            if (center.centerActive) CitizenLink(center.name, MobileCitizenIcon.Pin) { onOpenCenter(center) }
                            else Text(center.name, style = MaterialTheme.typography.titleSmall)
                            if (!center.canReceiveDonation) {
                                Text("Actualmente no recibe donaciones para esta campaña.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        } else if (!detail.loading && detail.failure == null) {
            CitizenEmpty("La información de esta campaña no está disponible.", MobileCitizenIcon.Flag)
        }
    }
}

@Composable
internal fun CampaignStatusBadge(status: MobileCampaignStatus?) {
    val semantics = mobileStatusColors
    val (bg, fg) = when (status) {
        MobileCampaignStatus.Upcoming -> semantics.pending to semantics.onPending
        MobileCampaignStatus.Active -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        MobileCampaignStatus.Finished -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        MobileCampaignStatus.Canceled -> semantics.rejected to semantics.onRejected
        null -> MaterialTheme.colorScheme.surfaceContainer to MaterialTheme.colorScheme.onSurface
    }
    Surface(color = bg, contentColor = fg, shape = MobileComponentShapes.button) {
        Text(status?.label ?: "Vigencia sin indicar", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
