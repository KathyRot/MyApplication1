package com.ecosuma.app.mobile.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileHighlightedAnnouncement
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.destination
import com.ecosuma.app.mobile.ui.MobileCitizenLoad
import com.ecosuma.app.mobile.ui.MobileNotificationState
import com.ecosuma.app.mobile.ui.MobileNotificationViewModel

@Composable
internal fun MobileNotificationScreen(
    state: MobileNotificationState, model: MobileNotificationViewModel, available: Boolean, allowed: () -> Boolean,
    deviceStatus: String?, refreshDevice: () -> Unit, open: (MobileCitizenRoute) -> Unit, modifier: Modifier
) {
    var permissionDenied by remember { mutableStateOf(false) }
    var permitted by remember { mutableStateOf(available && allowed()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permitted = available && allowed() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionDenied = !it
        permitted = it && allowed()
        if (it) refreshDevice()
    }
    CitizenPage(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!state.unreadOnly, { model.showUnreadOnly(false) }, { Text("Todas") })
            FilterChip(state.unreadOnly, { model.showUnreadOnly(true) }, { Text("No leídas") })
        }
        CitizenLink("Preferencias de avisos", MobileCitizenIcon.Bell) { open(MobileCitizenRoute.Page.NotificationPreferences) }
        if (available && !permitted) {
            Text("Permite recibir avisos de EcoSuma en este dispositivo. Tu historial seguirá disponible aquí.")
            if (Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("Permitir avisos")
            }
            if (permissionDenied || Build.VERSION.SDK_INT < 33) Text("Puedes habilitar los avisos desde los ajustes de Android.")
        }
        deviceStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        CitizenLoadFeedback(state.notices, "notificaciones") { model.loadNotices() }
        state.notices.content?.let { rows ->
            if (rows.isEmpty()) CitizenEmpty(if (state.unreadOnly) "No tienes avisos sin leer." else "No hay avisos en tu historial.")
            rows.forEach { item ->
                CitizenCard(Modifier.fillMaxWidth()) {
                    CitizenLink(item.title, MobileCitizenIcon.Bell) { open(MobileCitizenRoute.Notice(item.publicId)) }
                    Text(item.createdAt.citizenDate(), style = MaterialTheme.typography.bodySmall)
                    if (item.readAt == null) Text("Sin leer", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (state.noticeCursor != null) OutlinedButton(
            onClick = { model.loadNotices(append = true) }, enabled = !state.notices.loading
        ) { Text("Cargar más") }
    }
}

@Composable
internal fun MobileNoticeDetailScreen(
    id: String, state: MobileNotificationState, model: MobileNotificationViewModel,
    open: (MobileCitizenRoute) -> Unit, modifier: Modifier
) {
    CitizenPage(modifier) {
        val detail = state.details[id] ?: MobileCitizenLoad(loading = true)
        CitizenLoadFeedback(detail, "aviso") { model.loadDetail(id) }
        val notice = detail.content ?: return@CitizenPage
        CitizenCard(Modifier.fillMaxWidth()) {
            CitizenHeading(notice.title)
            Text(notice.message)
            Text(notice.createdAt.citizenDate(), style = MaterialTheme.typography.bodySmall)
            notice.readAt?.let { Text("Leído el ${it.citizenDate()}", style = MaterialTheme.typography.bodySmall) }
            if (notice.readAt == null) OutlinedButton(onClick = { model.markRead(id) }, enabled = id !in state.marking) {
                Text(if (id in state.marking) "Actualizando…" else "Marcar como leído")
            }
            state.readError?.let { Text("No se pudo confirmar la lectura.") }
            notice.destination()?.let { destination ->
                Button(onClick = { open(destination) }) { Text("Abrir en EcoSuma") }
            }
        }
    }
}

@Composable
internal fun MobileAnnouncementPanel(item: MobileHighlightedAnnouncement, open: () -> Unit) {
    CitizenCard(Modifier.fillMaxWidth()) {
        CitizenHeading(item.title)
        Text(item.message, maxLines = 3)
        if (item.canceled) Text("Anuncio cancelado")
        if (item.requiresConfirmation && item.confirmedAt == null) Text("Requiere confirmación de lectura")
        TextButton(onClick = open) { Text("Ver anuncio") }
    }
}

@Composable
internal fun MobileAnnouncements(
    state: MobileNotificationState, model: MobileNotificationViewModel,
    open: (MobileCitizenRoute) -> Unit, modifier: Modifier
) {
    CitizenPage(modifier) {
        FilterChip(state.includeConfirmed, { model.showConfirmed(!state.includeConfirmed) }, { Text("Incluir confirmados") })
        CitizenLoadFeedback(state.announcements, "anuncios") { model.loadAnnouncements() }
        state.announcements.content?.let { values ->
            if (values.isEmpty()) CitizenEmpty("No hay anuncios destacados disponibles.")
            values.forEach { item -> MobileAnnouncementPanel(item) { open(MobileCitizenRoute.Announcement(item.id)) } }
        }
        if (state.announcementCursor != null) OutlinedButton(
            onClick = { model.loadAnnouncements(append = true) }, enabled = !state.announcements.loading
        ) { Text("Cargar más anuncios") }
    }
}

@Composable
internal fun MobileAnnouncementDetail(
    id: Long, state: MobileNotificationState, model: MobileNotificationViewModel, modifier: Modifier
) {
    CitizenPage(modifier) {
        CitizenLoadFeedback(state.announcements, "anuncio") { model.loadAnnouncements(reveal = id) }
        val item = state.announcements.content?.firstOrNull { it.id == id }
        if (item == null) {
            if (!state.announcements.loading && state.announcements.failure == null) CitizenEmpty("El anuncio ya no está disponible.")
            return@CitizenPage
        }
        CitizenCard(Modifier.fillMaxWidth()) {
            CitizenHeading(item.title)
            if (item.canceled) Text("Anuncio cancelado")
            Text(item.message)
            item.location?.let { Text(it) }
            Text("Inicio · ${item.startsAt.citizenDate()}")
            item.endsAt?.let { Text("Fin · ${it.citizenDate()}") }
            item.confirmedAt?.let { Text("Confirmado el ${it.citizenDate()}") }
            if (state.confirmationError == Failure.Conflict) Text("El anuncio cambió. Revisa la versión actual antes de confirmar.")
            else if (state.confirmationError != null) Text("No se pudo confirmar la lectura.")
            if (item.requiresConfirmation && item.confirmedAt == null) {
                Button(
                    onClick = { model.confirm(id, item.confirmationVersion) },
                    enabled = !state.announcements.loading && state.confirming == null && state.blockedConfirmation != id
                ) { Text(if (state.confirming == id) "Confirmando…" else "Confirmar lectura") }
            }
        }
    }
}

@Composable
internal fun MobileNoticePreferences(
    state: MobileNotificationState, model: MobileNotificationViewModel, modifier: Modifier
) {
    CitizenPage(modifier) {
        Text("Estas preferencias se aplican a los avisos del dispositivo. El historial permanece disponible.")
        CitizenLoadFeedback(state.preferences, "preferencias de avisos") { model.loadPreferences() }
        if (state.changingPreference != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.preferenceError?.let { Text("No se pudo confirmar el cambio de preferencia.") }
        state.preferences.content?.let { values ->
            if (values.isEmpty()) CitizenEmpty("No hay preferencias configurables disponibles.")
            values.forEach { preference ->
                val label = when (preference.category.uppercase()) {
                    "RECICLAJE" -> "Reciclaje y EcoPuntos"
                    "CENTROS_MATERIALES" -> "Centros y materiales"
                    "BENEFICIOS_CANJES" -> "Beneficios y canjes"
                    "TALLERES_CAMPANAS" -> "Talleres y campañas"
                    "DONACIONES" -> "Donaciones"
                    "SEGURIDAD" -> "Seguridad"
                    "INFORMACION" -> "Información general"
                    else -> preference.category.replace('_', ' ')
                }
                CitizenCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(label)
                            if (preference.category.equals("SEGURIDAD", true)) Text("Avisos esenciales")
                        }
                        Switch(preference.enabled, { model.changePreference(preference.category, it) },
                            enabled = state.changingPreference == null && !preference.category.equals("SEGURIDAD", true))
                    }
                }
            }
        }
    }
}
