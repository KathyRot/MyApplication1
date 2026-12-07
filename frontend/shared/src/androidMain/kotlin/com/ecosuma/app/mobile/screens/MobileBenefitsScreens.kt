package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileBenefit
import com.ecosuma.app.mobile.domain.MobileEcoPoints
import com.ecosuma.app.mobile.domain.MobileRedemption
import com.ecosuma.app.mobile.domain.MobileRedemptionStatus
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.theme.mobileStatusColors
import com.ecosuma.app.mobile.ui.MobileCitizenLoad

@Composable
internal fun MobileBenefitsScreen(
    benefits: MobileCitizenLoad<List<MobileBenefit>>,
    redemptions: MobileCitizenLoad<List<MobileRedemption>>,
    points: MobileEcoPoints?,
    onOpenBenefit: (MobileBenefit) -> Unit,
    onOpenRedemption: (MobileRedemption) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    initialHistory: Boolean = false,
    pendingBenefits: Set<Long> = emptySet(),
    onOpenPending: (Long) -> Unit = {}
) {
    var selectedTab by remember(initialHistory) { mutableIntStateOf(if (initialHistory) 1 else 0) }
    Box(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                CitizenCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("EcoPuntos disponibles", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                points?.available?.citizenNumber() ?: "Cargando…",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        CitizenBadge(MobileCitizenIcon.Gift)
                    }
                }
            }
            item {
                PrimaryTabRow(selectedTabIndex = selectedTab, modifier = Modifier.fillMaxWidth()) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Catálogo de beneficios") }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Mis canjes") }
                    )
                }
            }

            if (selectedTab == 0) {
                if (benefits.loading || benefits.failure != null) {
                    item { CitizenLoadFeedback(benefits, "beneficios", onRefresh) }
                }
                val list = benefits.content
                when {
                    list?.isEmpty() == true -> item {
                        CitizenEmpty("No hay beneficios disponibles en este momento.", MobileCitizenIcon.Gift)
                    }
                    list != null -> items(list, key = { it.id }) { benefit ->
                        BenefitRow(benefit) { onOpenBenefit(benefit) }
                    }
                }
            } else {
                if (pendingBenefits.isNotEmpty()) item { CitizenHeading("Solicitudes por verificar") }
                items(pendingBenefits.sorted(), key = { "pending-$it" }) { benefitId ->
                    val name = benefits.content.orEmpty().firstOrNull { it.id == benefitId }?.name ?: "Beneficio #$benefitId"
                    CitizenLink(name, MobileCitizenIcon.History) { onOpenPending(benefitId) }
                }
                if (redemptions.loading || redemptions.failure != null) {
                    item { CitizenLoadFeedback(redemptions, "canjes", onRefresh) }
                }
                val list = redemptions.content
                when {
                    list?.isEmpty() == true -> item {
                        CitizenEmpty("Aún no has realizado canjes de beneficios.", MobileCitizenIcon.History)
                    }
                    list != null -> items(list, key = { it.id }) { redemption ->
                        RedemptionRow(redemption) { onOpenRedemption(redemption) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BenefitRow(benefit: MobileBenefit, onOpen: () -> Unit) {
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
            CitizenBadge(MobileCitizenIcon.Gift)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(benefit.name, style = MaterialTheme.typography.titleSmall)
                benefit.description?.let { desc ->
                    Text(desc, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MobileComponentShapes.button
                    ) {
                        Text(
                            "${benefit.pointsRequired.citizenNumber()} pts",
                            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    AvailabilityBadge(benefit.available, benefit.stock)
                }
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun RedemptionRow(redemption: MobileRedemption, onOpen: () -> Unit) {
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
            CitizenBadge(MobileCitizenIcon.History)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(redemption.benefitName, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RedemptionStatusBadge(redemption.status)
                    Text(redemption.date.citizenDate(), style = MaterialTheme.typography.bodySmall)
                }
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MobileBenefitDetailScreen(
    detail: MobileCitizenLoad<MobileBenefit>,
    cachedBenefit: MobileBenefit?,
    benefitId: Long,
    pendingRequest: Boolean,
    submitting: Boolean,
    message: String?,
    errorMessage: String?,
    onOpenHistory: () -> Unit,
    onSubmitRedemption: (Long) -> Unit,
    onClearFeedback: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConfirmDialog by remember { mutableStateOf(false) }
    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val benefit = if (hidden) null else detail.content ?: cachedBenefit
        CitizenLoadFeedback(detail, "este beneficio", onRefresh)

        if (message != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MobileComponentShapes.card,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(message, style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = onClearFeedback) { Text("Entendido") }
                }
            }
        }
        if (errorMessage != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MobileComponentShapes.card,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(errorMessage, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onClearFeedback) { Text("Descartar") }
                }
            }
        }

        if (benefit != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                CitizenHeading(benefit.name)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MobileComponentShapes.button
                    ) {
                        Text(
                            "${benefit.pointsRequired.citizenNumber()} EcoPuntos",
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    AvailabilityBadge(benefit.available, benefit.stock)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Descripción", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(benefit.description ?: "Sin descripción detallada.", style = MaterialTheme.typography.bodyLarge)
                Text("Disponible desde: ${benefit.registrationDate.citizenDate()}", style = MaterialTheme.typography.bodySmall)

                val canRequest = detail.content?.available == true && detail.failure == null && !detail.loading
                if (!pendingRequest) {
                    Button(
                        onClick = { showConfirmDialog = true },
                        enabled = canRequest && !submitting,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (submitting) "Enviando solicitud…" else "Solicitar canje") }
                }
            }
        }

        if (pendingRequest) {
            CitizenCard(Modifier.fillMaxWidth()) {
                Text("Hay una solicitud guardada para este beneficio.")
                Button(onClick = { showConfirmDialog = true }, enabled = !submitting) {
                    Text(if (submitting) "Verificando solicitud…" else "Repetir la misma solicitud")
                }
                TextButton(onClick = onOpenHistory) { Text("Consultar mis canjes") }
            }
        }

        if (showConfirmDialog && (benefit != null || pendingRequest)) {
            AlertDialog(
                onDismissRequest = { if (!submitting) showConfirmDialog = false },
                title = { Text(if (pendingRequest) "¿Repetir la solicitud?" else "Confirmar solicitud de canje") },
                text = {
                    Text(if (pendingRequest) "Se enviará la misma solicitud guardada."
                    else "¿Solicitar el canje de ${benefit?.name} por ${benefit?.pointsRequired?.citizenNumber()} EcoPuntos?")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showConfirmDialog = false
                            onSubmitRedemption(benefitId)
                        },
                        enabled = !submitting
                    ) { Text("Confirmar") }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showConfirmDialog = false },
                        enabled = !submitting
                    ) { Text("Cancelar") }
                }
            )
        }
    }
}

@Composable
internal fun MobileRedemptionDetailScreen(
    detail: MobileCitizenLoad<MobileRedemption>,
    cachedRedemption: MobileRedemption?,
    cancelSubmitting: Boolean,
    cancelError: String?,
    onCancelRedemption: (Long, String) -> Unit,
    onClearCancelError: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCancelDialog by remember { mutableStateOf(false) }
    var cancelReason by remember { mutableStateOf("") }

    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val redemption = if (hidden) null else detail.content ?: cachedRedemption
        CitizenLoadFeedback(detail, "este canje", onRefresh)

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

        if (redemption != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CitizenHeading(redemption.benefitName)
                    RedemptionStatusBadge(redemption.status)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DetailField("Puntos utilizados", "${redemption.pointsUsed.citizenNumber()} EcoPuntos")
                DetailField("Fecha de canje", redemption.date.citizenDate())
                redemption.expirationDate?.let { exp ->
                    DetailField("Fecha de vencimiento", exp.citizenDate())
                }
                redemption.cancelReason?.let { reason ->
                    DetailField("Motivo de cancelación", reason)
                }

                redemption.confirmationDate?.let { DetailField("Fecha de confirmación", it.citizenDate()) }
                redemption.cancellationDate?.let { DetailField("Fecha de cancelación", it.citizenDate()) }
                redemption.cancelSource?.let { DetailField("Origen de cancelación", it) }

                if (redemption.status == MobileRedemptionStatus.Pending && detail.content != null && !detail.loading && detail.failure == null) {
                    OutlinedButton(
                        onClick = { showCancelDialog = true },
                        enabled = !cancelSubmitting,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(if (cancelSubmitting) "Cancelando…" else "Cancelar Canje")
                    }
                }
            }
        }

        if (showCancelDialog && redemption != null) {
            AlertDialog(
                onDismissRequest = { if (!cancelSubmitting) showCancelDialog = false },
                title = { Text("Motivo de cancelación") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Ingresa el motivo obligatorio para cancelar este canje:")
                        OutlinedTextField(
                            value = cancelReason,
                            onValueChange = { cancelReason = it },
                            label = { Text("Motivo de cancelación") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (cancelReason.isNotBlank()) {
                                showCancelDialog = false
                                onCancelRedemption(redemption.id, cancelReason)
                            }
                        },
                        enabled = cancelReason.isNotBlank() && !cancelSubmitting
                    ) { Text("Confirmar cancelación") }
                },
                dismissButton = {
                    TextButton(onClick = { showCancelDialog = false }, enabled = !cancelSubmitting) { Text("Volver") }
                }
            )
        }
    }
}

@Composable
internal fun AvailabilityBadge(available: Boolean, stock: Int) {
    val (label, bg, fg) = if (available) {
        Triple("Disponible ($stock)", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    } else {
        Triple("No disponible", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Surface(color = bg, contentColor = fg, shape = MobileComponentShapes.button) {
        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun RedemptionStatusBadge(status: MobileRedemptionStatus) {
    val semantics = mobileStatusColors
    val (bg, fg) = when (status) {
        MobileRedemptionStatus.Pending -> semantics.pending to semantics.onPending
        MobileRedemptionStatus.Confirmed -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer

        MobileRedemptionStatus.Canceled -> semantics.rejected to semantics.onRejected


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
