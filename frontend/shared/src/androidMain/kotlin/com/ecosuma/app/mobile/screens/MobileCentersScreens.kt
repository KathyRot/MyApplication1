package com.ecosuma.app.mobile.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileLocationFailure
import com.ecosuma.app.mobile.domain.MobileCollectionCenter
import com.ecosuma.app.mobile.domain.MobileGeoPoint
import com.ecosuma.app.mobile.domain.MobileMaterial
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.ui.MobileCitizenLoad
import com.ecosuma.app.mobile.ui.MobileLocationState
import com.ecosuma.app.mobile.ui.filterMobileCenters

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MobileCentersScreen(
    centers: MobileCitizenLoad<List<MobileCollectionCenter>>,
    nearbyCenters: MobileCitizenLoad<List<MobileCollectionCenter>>,
    showingNearby: Boolean,
    query: String,
    locationState: MobileLocationState,
    onQueryChange: (String) -> Unit,
    onShowAll: () -> Unit,
    onSearchNearby: () -> Unit,
    onCancelLocation: () -> Unit,
    onOpenCenter: (MobileCollectionCenter) -> Unit,
    onOpenMap: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    DisposableEffect(Unit) {
        onDispose { onCancelLocation() }
    }

    val activeLoad = if (showingNearby) nearbyCenters else centers
    val entries = activeLoad.content
    val shown = remember(entries, query) { entries?.filterMobileCenters(query).orEmpty() }

    Box(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = "Buscar centros de acopio por nombre o dirección"
                        },
                        label = { Text("Buscar centros de acopio") },
                        placeholder = { Text("Nombre, calle o colonia") },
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
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = !showingNearby,
                            onClick = onShowAll,
                            label = { Text("Todos") }
                        )
                        FilterChip(
                            selected = showingNearby,
                            onClick = onSearchNearby,
                            leadingIcon = { CitizenIcon(MobileCitizenIcon.Gps, Modifier.size(16.dp)) },
                            label = { Text("Cercanos") }
                        )
                        OutlinedButton(
                            onClick = onOpenMap,
                            shape = MobileComponentShapes.button
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CitizenIcon(MobileCitizenIcon.Map, Modifier.size(18.dp))
                                Text("Ver mapa")
                            }
                        }
                    }
                }
            }

            if (locationState is MobileLocationState.Requesting || locationState is MobileLocationState.Failed) {
                item {
                    LocationStatusCard(
                        locationState = locationState,
                        onRetry = onSearchNearby,
                        onCancel = onCancelLocation
                    )
                }
            }

            if (activeLoad.loading || activeLoad.failure != null) {
                item {
                    CitizenLoadFeedback(
                        state = activeLoad,
                        subject = if (showingNearby) "centros cercanos" else "centros de acopio",
                        onRetry = onRefresh
                    )
                }
            }

            when {
                entries?.isEmpty() == true && showingNearby -> item {
                    CitizenEmpty(
                        "No se encontraron centros cercanos con coordenadas registradas.",
                        MobileCitizenIcon.Pin
                    )
                }
                entries?.isEmpty() == true -> item {
                    CitizenEmpty("Aún no hay centros de acopio disponibles.", MobileCitizenIcon.Pin)
                }
                entries != null && shown.isEmpty() -> item {
                    CitizenEmpty("No hay centros que coincidan con tu búsqueda.", MobileCitizenIcon.Search)
                }
                else -> items(shown, key = { it.id }) { center ->
                    CenterCatalogRow(center) { onOpenCenter(center) }
                }
            }
        }
    }
}

@Composable
internal fun CenterCatalogRow(center: MobileCollectionCenter, onOpen: () -> Unit) {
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
            CitizenBadge(MobileCitizenIcon.Pin)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(center.name, style = MaterialTheme.typography.titleSmall)
                Text(center.address, style = MaterialTheme.typography.bodyMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CitizenIcon(
                        MobileCitizenIcon.Clock,
                        Modifier.size(15.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        center.schedule ?: "Horario no disponible",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    center.distanceKm?.let { km ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = MobileComponentShapes.button
                        ) {
                            Text(
                                "${km.citizenNumber()} km",
                                Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    if (center.location == null) {
                        Text(
                            "Sin coordenadas de mapa",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MobileCenterDetailScreen(
    detail: MobileCitizenLoad<MobileCollectionCenter>,
    cachedCenter: MobileCollectionCenter?,
    onOpenMapForCenter: (MobileCollectionCenter) -> Unit,
    onOpenMaterial: (MobileMaterial) -> Unit,
    onOpenMaterialsCatalog: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val center = if (hidden) null else detail.content ?: cachedCenter
        CitizenLoadFeedback(detail, "este centro", onRefresh)

        if (center != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CitizenBadge(MobileCitizenIcon.Pin)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CitizenHeading(center.name)
                        center.distanceKm?.let { km ->
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                shape = MobileComponentShapes.button
                            ) {
                                Text(
                                    "A ${km.citizenNumber()} km de tu ubicación",
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                CenterDetailField("Dirección", center.address)
                CenterDetailField("Horarios", center.schedule ?: "No disponible")
                CenterDetailField("Teléfono", center.phone ?: "No disponible")
                center.location?.let { point ->
                    CenterDetailField(
                        "Coordenadas registradas",
                        "${point.latitude}, ${point.longitude}"
                    )
                }
            }

            if (center.location == null) {
                CitizenEmpty(
                    "Este centro aún no tiene coordenadas registradas para mostrarse en el mapa.",
                    MobileCitizenIcon.Map
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                center.location?.let { point ->
                    Button(
                        onClick = { onOpenMapForCenter(center) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MobileComponentShapes.button
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CitizenIcon(MobileCitizenIcon.Map, Modifier.size(18.dp))
                            Text("Ver ubicación en el mapa")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            actionFeedback = openExternalMapDirections(context, center.name, point)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MobileComponentShapes.button
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CitizenIcon(MobileCitizenIcon.ExternalLink, Modifier.size(18.dp))
                            Text("Abrir indicaciones externas")
                        }
                    }
                }
                center.phone?.let { phone ->
                    OutlinedButton(
                        onClick = {
                            actionFeedback = openPhoneDialer(context, phone)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MobileComponentShapes.button
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CitizenIcon(MobileCitizenIcon.Phone, Modifier.size(18.dp))
                            Text("Abrir marcador ($phone)")
                        }
                    }
                }
            }

            actionFeedback?.let { feedback ->
                CitizenEmpty(feedback, MobileCitizenIcon.Info)
            }

            CitizenHeading("Materiales aceptados")
            if (center.acceptedMaterials.isEmpty()) {
                CitizenEmpty(
                    "La lista de materiales aceptados por este centro aún no está disponible en el servidor.",
                    MobileCitizenIcon.Leaf
                )
                CitizenLink("Consultar catálogo de materiales", MobileCitizenIcon.Leaf, onOpenMaterialsCatalog)
            } else {
                for (material in center.acceptedMaterials) {
                    CitizenLink(material.name, MobileCitizenIcon.Leaf) { onOpenMaterial(material) }
                }
            }
        } else if (!detail.loading && detail.failure == null) {
            CitizenEmpty("La información de este centro de acopio no está disponible.", MobileCitizenIcon.Pin)
        }
    }
}

@Composable
internal fun MobileCentersMapScreen(
    centers: MobileCitizenLoad<List<MobileCollectionCenter>>,
    selectedCenterId: Long?,
    locationState: MobileLocationState,
    onSelectCenter: (Long) -> Unit,
    onCenterOnUser: () -> Unit,
    onCancelLocation: () -> Unit,
    onOpenCenterDetail: (MobileCollectionCenter) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var mapActionMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { onCancelLocation() }
    }

    val allCenters = centers.content.orEmpty()
    val mappableCenters = remember(allCenters) {
        allCenters.mapNotNull { center ->
            center.location?.let { point ->
                center to MobileMapCenter(
                    id = center.id,
                    name = center.name,
                    address = center.address,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    distanceKm = center.distanceKm
                )
            }
        }
    }
    val selectedCenter = remember(allCenters, selectedCenterId) {
        allCenters.firstOrNull { it.id == selectedCenterId && it.location != null }
            ?: mappableCenters.firstOrNull()?.first
    }
    val userPoint = (locationState as? MobileLocationState.Available)?.point

    CitizenPage(modifier) {
        CitizenLoadFeedback(centers, "centros en el mapa", onRefresh)

        if (locationState is MobileLocationState.Requesting || locationState is MobileLocationState.Failed) {
            LocationStatusCard(
                locationState = locationState,
                onRetry = onCenterOnUser,
                onCancel = onCancelLocation
            )
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                when {
                    centers.content == null -> "Consultando centros…"
                    mappableCenters.isEmpty() -> "Sin centros con coordenadas válidas"
                    else -> "${mappableCenters.size} centros en mapa"
                },
                style = MaterialTheme.typography.titleSmall
            )
            OutlinedButton(
                onClick = onCenterOnUser,
                shape = MobileComponentShapes.button
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CitizenIcon(MobileCitizenIcon.Gps, Modifier.size(18.dp))
                    Text("Mi ubicación")
                }
            }
        }

        if (centers.content != null && mappableCenters.isEmpty()) {
            CitizenEmpty(
                "Ningún centro de acopio tiene coordenadas válidas registradas para mostrarse en el mapa.",
                MobileCitizenIcon.Map
            )
        } else if (mappableCenters.isNotEmpty() || userPoint != null) {
            val renderer = MobileMapBridge.renderMap
            Surface(
                modifier = Modifier.fillMaxWidth().height(340.dp),
                shape = MobileComponentShapes.card,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surface
            ) {
                if (renderer != null) {
                    renderer(
                        MobileMapProps(
                            centers = mappableCenters.map { it.second },
                            selectedCenterId = selectedCenter?.id,
                            userLatitude = userPoint?.latitude,
                            userLongitude = userPoint?.longitude,
                            onSelectCenter = onSelectCenter
                        )
                    )
                } else {
                    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "El mapa interactivo de OpenStreetMap se muestra en la aplicación Android.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Text(
                "Mapa © OpenStreetMap contributors · Requiere conexión a internet para descargar teselas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val missingCount = allCenters.size - mappableCenters.size
            if (missingCount > 0) {
                Text(
                    "$missingCount centro(s) sin coordenadas no se muestran en el mapa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        selectedCenter?.let { center ->
            CitizenCard(Modifier.fillMaxWidth()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CitizenBadge(MobileCitizenIcon.Pin)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(center.name, style = MaterialTheme.typography.titleMedium)
                        Text(center.address, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            center.schedule ?: "Horario no disponible",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onOpenCenterDetail(center) },
                        modifier = Modifier.weight(1f),
                        shape = MobileComponentShapes.button
                    ) {
                        Text("Ver ficha")
                    }
                    center.location?.let { point ->
                        OutlinedButton(
                            onClick = {
                                mapActionMessage = openExternalMapDirections(context, center.name, point)
                            },
                            modifier = Modifier.weight(1f),
                            shape = MobileComponentShapes.button
                        ) {
                            Text("Cómo llegar")
                        }
                    }
                }
            }
        }

        mapActionMessage?.let { msg ->
            CitizenEmpty(msg, MobileCitizenIcon.Info)
        }
    }
}

@Composable
private fun LocationStatusCard(
    locationState: MobileLocationState,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    when (locationState) {
        MobileLocationState.Requesting -> {
            CitizenCard(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Obteniendo tu ubicación…", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = onCancel) { Text("Cancelar") }
                    }
                }
            }
        }
        is MobileLocationState.Failed -> {
            val message = when (locationState.reason) {
                MobileLocationFailure.PermissionDenied ->
                    "No concediste permiso de ubicación. Puedes seguir consultando el catálogo completo."
                MobileLocationFailure.GpsDisabled ->
                    "El GPS o la ubicación del dispositivo está desactivada. Actívala para buscar centros cercanos."
                MobileLocationFailure.Unavailable ->
                    "No se pudo determinar tu ubicación actual en este momento."
                MobileLocationFailure.Unsupported ->
                    "La geolocalización no está disponible en este entorno."
            }
            Surface(
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                shape = MobileComponentShapes.card,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 4.dp)) {
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onRetry) {
                        Text("Reintentar ubicación", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun CenterDetailField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun openPhoneDialer(context: Context, phone: String): String? {
    val sanitized = phone.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
    if (sanitized.isEmpty()) return "El número telefónico no es válido."
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitized"))
    return try {
        context.startActivity(intent)
        null
    } catch (_: ActivityNotFoundException) {
        "No hay una aplicación de teléfono disponible en este dispositivo."
    }
}

private fun openExternalMapDirections(context: Context, name: String, point: MobileGeoPoint): String? {
    val label = Uri.encode(name)
    val uri = Uri.parse("geo:${point.latitude},${point.longitude}?q=${point.latitude},${point.longitude}($label)")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    return try {
        context.startActivity(intent)
        null
    } catch (_: ActivityNotFoundException) {
        "No hay una aplicación de mapas instalada para abrir indicaciones."
    }
}
