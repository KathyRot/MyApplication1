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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileCreateDonationRequestDto
import com.ecosuma.app.mobile.domain.MobileCampaignCenter
import com.ecosuma.app.mobile.domain.MobileCampaignStatus
import com.ecosuma.app.mobile.domain.MobileCampaign
import com.ecosuma.app.mobile.domain.MobileCollectionCenter
import com.ecosuma.app.mobile.domain.MobileDonation
import com.ecosuma.app.mobile.domain.MobileDonationStatus
import com.ecosuma.app.mobile.domain.MobileDonationType
import com.ecosuma.app.mobile.domain.MobileDonationUnit
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.theme.mobileStatusColors
import com.ecosuma.app.mobile.ui.MobileCitizenLoad
import com.ecosuma.app.mobile.ui.validateDonationQuantity

@Composable
internal fun MobileDonationsScreen(
    donations: MobileCitizenLoad<List<MobileDonation>>,
    onOpenDonation: (MobileDonation) -> Unit,
    onCreateDonation: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Button(
                    onClick = onCreateDonation,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Registrar nueva donación" }
                ) {
                    CitizenIcon(MobileCitizenIcon.Heart, Modifier.size(18.dp))
                    Text(" Nueva Donación", modifier = Modifier.padding(start = 8.dp))
                }
            }

            if (donations.loading || donations.failure != null) {
                item { CitizenLoadFeedback(donations, "donaciones", onRefresh) }
            }
            val list = donations.content
            when {
                list?.isEmpty() == true -> item {
                    CitizenEmpty("Aún no has registrado donaciones.", MobileCitizenIcon.Heart)
                }
                list != null -> items(list, key = { it.id }) { donation ->
                    DonationRow(donation) { onOpenDonation(donation) }
                }
            }
        }
    }
}

@Composable
private fun DonationRow(donation: MobileDonation, onOpen: () -> Unit) {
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
            CitizenBadge(MobileCitizenIcon.Heart)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Donación #${donation.id}", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${donation.quantity.citizenNumber()} ${donation.unit.label}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DonationStatusBadge(donation.status)
                    Text(donation.date.citizenDate(), style = MaterialTheme.typography.bodySmall)
                }
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MobileDonationDetailScreen(
    detail: MobileCitizenLoad<MobileDonation>,
    cachedDonation: MobileDonation?,
    cancelSubmitting: Boolean,
    cancelError: String?,
    onCancelDonation: (Long, String?) -> Unit,
    onClearCancelError: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCancelDialog by remember { mutableStateOf(false) }
    var cancelReason by remember { mutableStateOf("") }

    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val donation = if (hidden) null else detail.content ?: cachedDonation
        CitizenLoadFeedback(detail, "esta donación", onRefresh)

        if (cancelError != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MobileComponentShapes.card,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(cancelError, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onClearCancelError) { Text("Descartar") }
                }
            }
        }

        if (donation != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CitizenHeading("Donación #${donation.id}")
                    DonationStatusBadge(donation.status)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DetailField("Cantidad y unidad", "${donation.quantity.citizenNumber()} ${donation.unit.label}")
                DetailField("Centro de acopio", "#${donation.centerId}")
                donation.campaignId?.let { camp ->
                    DetailField("Campaña asociada", "#$camp")
                }
                DetailField("Descripción", donation.description)
                DetailField("Fecha de donación", donation.date.citizenDate())
                donation.cancelReason?.let { reason ->
                    DetailField("Motivo de cancelación", reason)
                }

                if (donation.status == MobileDonationStatus.Pending && detail.content != null && !detail.loading && detail.failure == null) {
                    OutlinedButton(
                        onClick = { showCancelDialog = true },
                        enabled = !cancelSubmitting,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(if (cancelSubmitting) "Cancelando…" else "Cancelar Donación Pendiente")
                    }
                }
            }
        }

        if (showCancelDialog && donation != null) {
            AlertDialog(
                onDismissRequest = { if (!cancelSubmitting) showCancelDialog = false },
                title = { Text("Cancelar Donación") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("¿Deseas cancelar esta donación pendiente? Puedes especificar un motivo opcional:")
                        OutlinedTextField(
                            value = cancelReason,
                            onValueChange = { cancelReason = it },
                            label = { Text("Motivo (opcional)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showCancelDialog = false
                            onCancelDonation(donation.id, cancelReason.takeIf(String::isNotBlank))
                        },
                        enabled = !cancelSubmitting
                    ) { Text("Confirmar cancelación") }
                },
                dismissButton = {
                    TextButton(onClick = { showCancelDialog = false }, enabled = !cancelSubmitting) { Text("Volver") }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileCreateDonationScreen(
    typesLoad: MobileCitizenLoad<List<MobileDonationType>>,
    centersLoad: MobileCitizenLoad<List<MobileCollectionCenter>>,
    campaignsLoad: MobileCitizenLoad<List<MobileCampaign>>,
    campaignDetails: Map<Long, MobileCitizenLoad<MobileCampaign>>,
    campaignCenters: Map<Long, MobileCitizenLoad<List<MobileCampaignCenter>>>,
    initialCampaignId: Long?,
    initialCenterId: Long?,
    pendingRequest: MobileCreateDonationRequestDto?,
    pendingLoading: Boolean,
    submitting: Boolean,
    receipt: MobileDonation?,
    errorMessage: String?,
    onCampaignSelected: (Long) -> Unit,
    onSubmitDonation: (Long, Long, Long?, String?, String) -> Unit,
    onRetryDonation: () -> Unit,
    onRefresh: () -> Unit,
    onClearFeedback: () -> Unit,
    onCreatedDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    var campaignId by remember(initialCampaignId) { mutableStateOf(initialCampaignId) }
    var centerId by remember(initialCenterId, initialCampaignId) { mutableStateOf(initialCenterId) }
    var typeId by remember { mutableStateOf<Long?>(null) }
    var quantity by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }

    LaunchedEffect(campaignId) { campaignId?.let(onCampaignSelected) }
    val types = typesLoad.content.orEmpty()
    val campaigns = campaignsLoad.content.orEmpty().filter { it.allowsDonations && it.status == MobileCampaignStatus.Active }
    val campaign = campaignId?.let { campaignDetails[it] }
    val associated = campaignId?.let { campaignCenters[it] }
    val centers = if (campaignId == null) {
        centersLoad.content.orEmpty().filter { it.active }.map { it.id to it.name }
    } else {
        associated?.content.orEmpty().filter(MobileCampaignCenter::canReceiveDonation).map { it.id to it.name }
    }
    val type = types.firstOrNull { it.id == typeId }
    val selectedCenter = centers.firstOrNull { it.first == centerId }
    val validation = type?.let { if (quantity.isBlank()) null else validateDonationQuantity(quantity, it.unit) }
    val selectedCampaign = campaign?.content ?: campaigns.firstOrNull { it.id == campaignId }
    val campaignReady = campaignId == null || (campaign?.content?.allowsDonations == true &&
        campaign.content.status == MobileCampaignStatus.Active && !campaign.loading && campaign.failure == null &&
        associated != null && !associated.loading && associated.failure == null)

    CitizenPage(modifier) {
        errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onClearFeedback) { Text("Descartar mensaje") }
        }
        if (pendingLoading || submitting) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (receipt != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                CitizenHeading(if (receipt.applied == true) "Donación registrada" else "Donación recuperada")
                Text("Donación #${receipt.id}")
                DonationStatusBadge(receipt.status)
                Button(onClick = { onClearFeedback(); onCreatedDone() }) { Text("Ver mis donaciones") }
            }
            return@CitizenPage
        }
        if (pendingRequest != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                CitizenHeading("Solicitud guardada")
                val pendingType = types.firstOrNull { it.id == pendingRequest.idTipoDonacion }
                Text(pendingType?.name ?: "Tipo #${pendingRequest.idTipoDonacion}")
                Text("Centro #${pendingRequest.idCentro}")
                pendingRequest.idCampana?.let { Text("Campaña #$it") }
                Text(pendingRequest.descripcion)
                Text("Cantidad: ${pendingRequest.cantidad.toPlainString()}")
                Button(onClick = onRetryDonation, enabled = !submitting) { Text("Repetir la misma solicitud") }
                TextButton(onClick = onCreatedDone, enabled = !submitting) { Text("Consultar mis donaciones") }
            }
            return@CitizenPage
        }
        CitizenLoadFeedback(typesLoad, "tipos de donación", onRefresh)
        if (campaignId == null) CitizenLoadFeedback(centersLoad, "centros de acopio", onRefresh)
        associated?.let { CitizenLoadFeedback(it, "centros de la campaña", onRefresh) }
        campaign?.let { CitizenLoadFeedback(it, "campaña", onRefresh) }
        val enabled = !submitting && !pendingLoading
        CitizenCard(Modifier.fillMaxWidth()) {
            DonationDropdown("Tipo de donación", type?.name, types, { "${it.name} (${it.unit.label})" },
                enabled && !typesLoad.loading && typesLoad.failure == null) { typeId = it.id }
            val campaignChoices = listOf<MobileCampaign?>(null) + campaigns
            DonationDropdown("Campaña opcional",
                selectedCampaign?.title ?: campaignId?.let { "Campaña #$it" } ?: "Donación general",
                campaignChoices, { it?.title ?: "Donación general" }, enabled) {
                campaignId = it?.id
                centerId = null
            }
            DonationDropdown("Centro de acopio", selectedCenter?.second, centers, { it.second }, enabled && campaignReady) {
                centerId = it.first
            }
            OutlinedTextField(
                value = quantity, onValueChange = { quantity = it }, enabled = enabled,
                label = { Text(type?.let { "Cantidad (${it.unit.label})" } ?: "Cantidad") },
                isError = validation != null,
                supportingText = {
                    val help = validation ?: when (type?.unit) {
                        MobileDonationUnit.Kg -> "Hasta 2 decimales."
                        MobileDonationUnit.Piece, MobileDonationUnit.Pair -> "Cantidad entera."
                        null -> null
                    }
                    help?.let { Text(it) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description, onValueChange = { description = it }, enabled = enabled,
                label = { Text("Descripción") }, modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    if (type != null && selectedCenter != null) {
                        onSubmitDonation(type.id, selectedCenter.first, campaignId, description, quantity)
                    }
                },
                enabled = enabled && type != null && typesLoad.failure == null && !typesLoad.loading &&
                    selectedCenter != null && (campaignId != null || (!centersLoad.loading && centersLoad.failure == null)) &&
                    description.isNotBlank() && quantity.isNotBlank() && validation == null && campaignReady,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Registrar donación") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> DonationDropdown(
    label: String, value: String?, options: List<T>, display: (T) -> String,
    enabled: Boolean, onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (enabled) expanded = it }) {
        OutlinedTextField(
            value = value.orEmpty(), onValueChange = {}, readOnly = true, enabled = enabled,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled).fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(display(option)) }, onClick = {
                    onSelect(option)
                    expanded = false
                })
            }
        }
    }
}

@Composable
internal fun DonationStatusBadge(status: MobileDonationStatus) {
    val semantics = mobileStatusColors
    val (bg, fg) = when (status) {
        MobileDonationStatus.Pending -> semantics.pending to semantics.onPending
        MobileDonationStatus.Confirmed -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        MobileDonationStatus.Rejected -> semantics.rejected to semantics.onRejected
        MobileDonationStatus.Canceled -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant

    }
    Surface(color = bg, contentColor = fg, shape = MobileComponentShapes.button) {
        Text(status.label, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
