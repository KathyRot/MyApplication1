package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileCollectionCenter
import com.ecosuma.app.mobile.domain.MobileMaterial
import com.ecosuma.app.mobile.theme.MobileAccent
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.ui.MobileCitizenLoad
import com.ecosuma.app.mobile.ui.availableCategories
import com.ecosuma.app.mobile.ui.filterMobileMaterials

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MobileMaterialsScreen(
    materials: MobileCitizenLoad<List<MobileMaterial>>,
    query: String,
    selectedCategory: String?,
    onQueryChange: (String) -> Unit,
    onCategoryChange: (String?) -> Unit,
    onMaterial: (MobileMaterial) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val entries = materials.content
    val categories = remember(entries) { entries?.availableCategories().orEmpty() }
    val shown = remember(entries, query, selectedCategory) {
        entries?.filterMobileMaterials(query, selectedCategory).orEmpty()
    }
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
                                contentDescription = "Buscar materiales por nombre o categoría"
                            },
                            label = { Text("Buscar materiales") },
                            placeholder = { Text("Ej. cartón, plástico, aluminio") },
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
                        if (categories.size >= 2) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = selectedCategory == null,
                                    onClick = { onCategoryChange(null) },
                                    label = { Text("Todas") }
                                )
                                for (category in categories) {
                                    FilterChip(
                                        selected = selectedCategory == category,
                                        onClick = {
                                            onCategoryChange(if (selectedCategory == category) null else category)
                                        },
                                        label = { Text(category) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (materials.loading || materials.failure != null) {
                item { CitizenLoadFeedback(materials, "materiales", onRefresh) }
            }
            when {
                entries?.isEmpty() == true -> item {
                    CitizenEmpty("Aún no hay materiales disponibles en el catálogo.", MobileCitizenIcon.Leaf)
                }
                entries != null && shown.isEmpty() -> item {
                    CitizenEmpty("No hay materiales que coincidan con tu búsqueda.", MobileCitizenIcon.Search)
                }
                else -> items(shown, key = { it.id }) { material ->
                    MaterialCatalogRow(material) { onMaterial(material) }
                }
            }
        }
    }
}

@Composable
private fun MaterialCatalogRow(material: MobileMaterial, onOpen: () -> Unit) {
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
            MaterialCategoryBadge(material.category, material.name)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(material.name, style = MaterialTheme.typography.titleSmall)
                material.category?.let { category ->
                    Text(
                        category,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                MaterialPointsBadge(material)
            }
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MobileMaterialDetailScreen(
    detail: MobileCitizenLoad<MobileMaterial>,
    cachedMaterial: MobileMaterial?,
    onOpenCenter: (MobileCollectionCenter) -> Unit,
    onOpenCenters: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    CitizenPage(modifier) {
        val hidden = detail.failure == Failure.NotFound || detail.failure == Failure.Forbidden
        val material = if (hidden) null else detail.content ?: cachedMaterial
        CitizenLoadFeedback(detail, "este material", onRefresh)
        if (material != null) {
            CitizenCard(Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MaterialCategoryBadge(material.category, material.name, size = 48)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CitizenHeading(material.name)
                        Text(
                            material.category ?: "Sin categoría",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MaterialDetailField("EcoPuntos por unidad", material.pointsSummary())
                MaterialDetailField(
                    "Unidad de medida",
                    material.unit ?: "Definida por el centro y el catálogo del backend"
                )
                MaterialDetailField(
                    "Descripción",
                    material.description ?: "La descripción detallada aún no está disponible."
                )
            }

            CitizenHeading("Centros que reciben este material")
            if (material.acceptedCenters.isEmpty()) {
                CitizenEmpty(
                    "La relación de centros por material todavía no está disponible en el servidor.",
                    MobileCitizenIcon.Pin
                )
                CitizenLink("Consultar centros de acopio", MobileCitizenIcon.Pin, onOpenCenters)
            } else {
                for (center in material.acceptedCenters) {
                    CenterCatalogRow(center) { onOpenCenter(center) }
                }
            }
        } else if (!detail.loading && detail.failure == null) {
            CitizenEmpty("La información de este material no está disponible.", MobileCitizenIcon.Leaf)
        }
    }
}

@Composable
private fun MaterialDetailField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MaterialPointsBadge(material: MobileMaterial) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MobileComponentShapes.button
    ) {
        Text(
            material.pointsSummary(),
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium
        )
    }
}

internal fun MobileMaterial.pointsSummary(): String {
    val points = pointsPerUnit?.citizenNumber() ?: return "Tarifa no disponible"
    val unitSuffix = unit?.let { " / $it" } ?: " por unidad"
    return "$points EcoPuntos$unitSuffix"
}

@Composable
internal fun MaterialCategoryBadge(category: String?, name: String, size: Int = 40) {
    val key = "${category.orEmpty()} $name".lowercase()
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (accent, icon) = when {
        "plast" in key || "pet" in key || "hdpe" in key -> MobileAccent.Blue to MobileCitizenIcon.Leaf
        "papel" in key || "cart" in key -> MobileAccent.Terracotta to MobileCitizenIcon.Leaf
        "metal" in key || "alumin" in key || "lata" in key -> MobileAccent.Lavender to MobileCitizenIcon.Weight
        "vidrio" in key -> MobileAccent.Forest to MobileCitizenIcon.Points
        "electr" in key || "raee" in key -> MobileAccent.Blue to MobileCitizenIcon.Info
        else -> MobileAccent.Forest to MobileCitizenIcon.Leaf
    }
    val container = if (dark) accent.darkContainer else accent.lightContainer
    val content = if (dark) Color(0xFFEAF0ED) else Color(0xFF18362A)
    Box(
        Modifier.size(size.dp).background(container, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        CitizenIcon(icon, Modifier.size((size * 0.5f).dp), color = content)
    }
}
