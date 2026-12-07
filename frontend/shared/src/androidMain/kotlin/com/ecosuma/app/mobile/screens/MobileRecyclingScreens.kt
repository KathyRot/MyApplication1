package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileDelivery
import com.ecosuma.app.mobile.domain.MobileDeliveryStatus
import com.ecosuma.app.mobile.domain.MobileEcoPoints
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.theme.mobileStatusColors
import com.ecosuma.app.mobile.ui.MobileCitizenLoad
import com.ecosuma.app.mobile.ui.filterMobileDeliveries

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MobileHistoryScreen(
    history: MobileCitizenLoad<List<MobileDelivery>>,
    query: String,
    filter: MobileDeliveryStatus?,
    onQueryChange: (String) -> Unit,
    onFilterChange: (MobileDeliveryStatus?) -> Unit,
    onDelivery: (MobileDelivery) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val entries = history.content
    val shown = remember(entries, query, filter) { entries?.filterMobileDeliveries(query, filter).orEmpty() }
    Box(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!entries.isNullOrEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            modifier = Modifier.fillMaxWidth().semantics {
                                contentDescription = "Buscar entregas por material, centro, folio o fecha"
                            },
                            label = { Text("Buscar entregas") },
                            placeholder = { Text("Material, centro, folio o fecha") },
                            leadingIcon = { CitizenIcon(MobileCitizenIcon.Search, Modifier.size(20.dp)) },
                            trailingIcon = if (query.isNotEmpty()) {
                                { TextButton(onClick = { onQueryChange("") }) { Text("Borrar") } }
                            } else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            shape = MobileComponentShapes.textField,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.secondary,
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface
                            )
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val statuses = listOf(MobileDeliveryStatus.Pending, MobileDeliveryStatus.Validated, MobileDeliveryStatus.Rejected)
                            FilterChip(selected = filter == null, onClick = { onFilterChange(null) }, label = { Text("Todas") })
                            for (status in statuses) {
                                FilterChip(
                                    selected = filter == status,
                                    onClick = { onFilterChange(if (filter == status) null else status) },
                                    label = { Text(status.label) }
                                )
                            }
                        }
                    }
                }
            }
            if (history.loading || history.failure != null) {
                item { CitizenLoadFeedback(history, "historial", onRefresh) }
            }
            when {
                entries?.isEmpty() == true -> item { CitizenEmpty("Aún no tienes entregas registradas.") }
                entries != null && shown.isEmpty() -> item { CitizenEmpty("No hay entregas que coincidan con tu búsqueda.") }
                else -> items(shown, key = { it.id }) { entry -> CitizenDeliveryRow(entry) { onDelivery(entry) } }
            }
        }
    }
}

@Composable
internal fun CitizenDeliveryRow(delivery: MobileDelivery, compact: Boolean = false, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = MobileComponentShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CitizenBadge(MobileCitizenIcon.Leaf)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(delivery.material ?: "Material no disponible", style = MaterialTheme.typography.titleSmall)
                if (!compact) {
                    Text(delivery.center ?: "Centro no disponible", style = MaterialTheme.typography.bodyMedium)
                    val quantity = delivery.quantity?.citizenNumber()
                    val amount = when {
                        quantity == null -> "Cantidad no disponible"
                        delivery.unit == null -> "$quantity · Unidad no disponible"
                        else -> "$quantity ${delivery.unit}"
                    }
                    Text(amount, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        delivery.points?.let { "${it.citizenNumber()} EcoPuntos obtenidos" } ?: "EcoPuntos no disponibles",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    delivery.date?.citizenDate() ?: "Fecha no disponible",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DeliveryStatusBadge(delivery.status)
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MobileDeliveryScreen(
    detail: MobileCitizenLoad<MobileDelivery>,
    historyEntry: MobileDelivery?,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val delivery = if (hidden) null else detail.content ?: historyEntry
        CitizenLoadFeedback(detail, "esta entrega", onRefresh)
        if (delivery != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CitizenBadge(MobileCitizenIcon.Leaf)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CitizenHeading("Entrega #${delivery.id}")
                        DeliveryStatusBadge(delivery.status)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DeliveryField("Material", delivery.material)
                DeliveryField("Centro de acopio", delivery.center)
                DeliveryField("Cantidad registrada", delivery.quantity?.citizenNumber())
                DeliveryField("Unidad de medida", delivery.unit)
                DeliveryField("EcoPuntos obtenidos", delivery.points?.citizenNumber())
                DeliveryField("Fecha de la entrega", delivery.date?.citizenDate())
            }
        } else if (!detail.loading && detail.failure == null) {
            CitizenEmpty("La información de esta entrega no está disponible.")
        }
    }
}

@Composable
private fun DeliveryField(label: String, value: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: CITIZEN_UNAVAILABLE, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DeliveryStatusBadge(status: MobileDeliveryStatus) {
    val colors = MaterialTheme.colorScheme
    val semantic = mobileStatusColors
    val (background, foreground) = when (status) {
        MobileDeliveryStatus.Pending -> semantic.pending to semantic.onPending
        MobileDeliveryStatus.Validated -> colors.primaryContainer to colors.onPrimaryContainer
        MobileDeliveryStatus.Rejected -> colors.errorContainer to colors.onErrorContainer
        MobileDeliveryStatus.Unknown -> colors.surfaceVariant to colors.onSurfaceVariant
    }
    Surface(color = background, contentColor = foreground, shape = MobileComponentShapes.button) {
        Text(status.label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun MobileEcoPointsScreen(
    points: MobileCitizenLoad<MobileEcoPoints>,
    onRefresh: () -> Unit,
    onBenefits: () -> Unit,
    modifier: Modifier = Modifier
) {
    CitizenPage(modifier) {
        CitizenLoadFeedback(points, "EcoPuntos", onRefresh)
        points.content?.let { balance ->
            CitizenPointsHero(balance.available.citizenNumber())
            CitizenCard(Modifier.fillMaxWidth()) {
                CitizenHeading("Movimientos de EcoPuntos")
                DeliveryField("Acumulados", balance.accumulated.citizenNumber())
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DeliveryField("Canjeados netos", balance.redeemed.citizenNumber())
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DeliveryField("Devueltos", balance.returned.citizenNumber())
            }
            if (!balance.hasMovements) CitizenEmpty("El saldo y los totales reportados son cero.", MobileCitizenIcon.Points)
        }
        CitizenCard(Modifier.fillMaxWidth()) {
            CitizenHeading("Cómo obtienes EcoPuntos")
            Text(
                "Lleva materiales reciclables a un centro de acopio. Los EcoPuntos se registran cuando el centro valida tu entrega.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        CitizenLink("Beneficios y canjes", MobileCitizenIcon.Gift, onBenefits)
    }
}
