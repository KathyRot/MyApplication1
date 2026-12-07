package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page

@Composable
internal fun MobileInformationScreen(
    onOpenRoute: (MobileCitizenRoute) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    CitizenPage(modifier) {
        CitizenHeading("Educación e Información Ambiental")

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            CitizenLink("Anuncios oficiales", MobileCitizenIcon.Bell) { onOpenRoute(Page.Announcements) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            CitizenLink("Consejos ecológicos", MobileCitizenIcon.Leaf) { onOpenRoute(Page.Tips) }
        }

        PrimaryTabRow(selectedTabIndex = selectedTab, modifier = Modifier.fillMaxWidth()) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Residuos") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Reciclaje") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Reducción") })
            Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Composta") })
            Tab(selected = selectedTab == 4, onClick = { selectedTab = 4 }, text = { Text("Agua") })
            Tab(selected = selectedTab == 5, onClick = { selectedTab = 5 }, text = { Text("Consumo") })
        }

        when (selectedTab) {
            0 -> WasteSeparationGuide()
            1 -> ResponsibleRecyclingGuide()
            2 -> ReductionReuseGuide()
            3 -> CompostingGuide()
            4 -> WaterCareGuide()
            5 -> ResponsibleConsumptionGuide()
        }
    }
}

@Composable
private fun WasteSeparationGuide() {
    CitizenCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CitizenBadge(MobileCitizenIcon.Leaf)
            CitizenHeading("1. Separación de Residuos")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        InfoSection("Organicos", "Restos de comida, frutas, verduras, cáscaras, hojas secas y residuos de jardín. Útiles para la elaboración de composta casera.")
        InfoSection("Inorgánicos Reciclables", "PET, plásticos HDPE/PP, papel, cartón limpio, latas de aluminio, hojalata y envases de vidrio.")
        InfoSection("Inorgánicos No Reciclables", "Papel higiénico, servilletas usadas, colillas de cigarro, pañales y envases de unicel contaminados.")
    }
}

@Composable
private fun ResponsibleRecyclingGuide() {
    CitizenCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CitizenBadge(MobileCitizenIcon.Points)
            CitizenHeading("2. Reciclaje Responsable")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        InfoSection("Limpio y Seco", "Asegúrate de entregar las botellas y envases libres de líquidos o restos de comida para evitar malos olores y contaminación en el centro.")
        InfoSection("Aplastado y Compacto", "Compacta las botellas de plástico y cajas de cartón para optimizar el espacio de almacenamiento y transporte.")
        InfoSection("Separado por Categoría", "Organiza tus materiales por plástico, papel/cartón, aluminio y vidrio antes de acudir al centro de acopio EcoSuma.")
    }
}

@Composable
private fun ReductionReuseGuide() {
    CitizenCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CitizenBadge(MobileCitizenIcon.Refresh)
            CitizenHeading("3. Reducción y Reutilización")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        InfoSection("Bolsas y Envases Reutilizables", "Lleva tus propias bolsas de tela al hacer compras y utiliza termos o botellas reutilizables de agua.")
        InfoSection("Compras a Granel", "Opta por alimentos y productos de limpieza a granel para reducir los empaques plásticos de un solo uso.")
        InfoSection("Reutilización Creativa", "Da una segunda vida a frascos de vidrio, cajas y contenedores para almacenamiento u organización en el hogar.")
    }
}

@Composable
private fun CompostingGuide() {
    CitizenCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CitizenBadge(MobileCitizenIcon.Leaf)
            CitizenHeading("4. Elaboración de Composta")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        InfoSection("Materia Verde (Nitrógeno)", "Cáscaras de frutas, restos de verduras y posos de café.")
        InfoSection("Materia Café (Carbono)", "Hojas secas, cartón sin tinta, aserrín y ramas pequeñas.")
        InfoSection("Proceso Casero", "Alterna capas de materia verde y café en una compostera o recipiente ventilado, manteniendo una humedad moderada y volteando semanalmente.")
    }
}

@Composable
private fun WaterCareGuide() {
    CitizenCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CitizenBadge(MobileCitizenIcon.Info)
            CitizenHeading("5. Cuidado del Agua")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        InfoSection("Ahorro en el Hogar", "Repara fugas de inmediato, reduce el tiempo en la regadera y utiliza una cubeta para recolectar agua fría mientras calienta.")
        InfoSection("Protección de Drenajes", "No viertas aceite usado de cocina por el fregadero; guárdalo en botellas cerradas para su correcto reciclaje.")
        InfoSection("Uso Eficiente", "Aprovecha el agua de lluvia para regar plantas y limpiar patios durante las horas de menor radiación solar.")
    }
}

@Composable
private fun ResponsibleConsumptionGuide() {
    CitizenCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CitizenBadge(MobileCitizenIcon.Heart)
            CitizenHeading("6. Consumo Responsable")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        InfoSection("Comercio Local y de Temporada", "Elige productos agrícolas locales y de temporada para reducir la huella de carbono asociada al transporte.")
        InfoSection("Productos Biodegradables", "Prefiere detergentes ecológicos, cepillos biodegradables y productos sostenibles.")
        InfoSection("Compra Consciente", "Antes de comprar, pregúntate si realmente lo necesitas y considera opciones de reparación o segunda mano.")
    }
}

@Composable
private fun InfoSection(subtitle: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        Text(subtitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(body, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun MobileAnnouncementsScreen(modifier: Modifier = Modifier) {
    CitizenPage(modifier) {
        CitizenHeading("Anuncios Oficiales")
        CitizenCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CitizenBadge(MobileCitizenIcon.Bell)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Jornada comunitaria de reciclaje", style = MaterialTheme.typography.titleMedium)
                    Text("Este fin de semana se habilitarán contenedores especiales en la plaza principal.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
internal fun MobileTipsScreen(modifier: Modifier = Modifier) {
    CitizenPage(modifier) {
        CitizenHeading("Consejos Ecológicos")
        CitizenCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CitizenBadge(MobileCitizenIcon.Leaf)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Tip del día: Rechaza los plásticos de un solo uso", style = MaterialTheme.typography.titleMedium)
                    Text("Llevar tus propios cubiertos y recipiente cuando pidas comida para llevar ahorra cientos de residuos al año.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
