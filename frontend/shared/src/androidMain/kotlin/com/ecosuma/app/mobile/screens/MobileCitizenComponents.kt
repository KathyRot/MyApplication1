package com.ecosuma.app.mobile.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.ui.MobileCitizenLoad
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

internal const val CITIZEN_UNAVAILABLE = "No disponible"

@Composable
internal fun CitizenPage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            content = content
        )
    }
}

@Composable
internal fun CitizenCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = MobileComponentShapes.card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun CitizenHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
internal fun CitizenBadge(icon: MobileCitizenIcon) {
    Box(
        Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        CitizenIcon(icon, Modifier.size(19.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
internal fun CitizenLink(title: String, icon: MobileCitizenIcon, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MobileComponentShapes.card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CitizenBadge(icon)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            CitizenIcon(MobileCitizenIcon.Chevron, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun CitizenEmpty(message: String, icon: MobileCitizenIcon = MobileCitizenIcon.History) {
    CitizenCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CitizenBadge(icon)
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun CitizenLoadFeedback(
    state: MobileCitizenLoad<*>,
    subject: String,
    onRetry: () -> Unit
) {
    if (state.loading) {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if (state.content == null) "Cargando $subject…" else "Actualizando $subject…", style = MaterialTheme.typography.bodyMedium)
        }
    }
    val failure = state.failure ?: return
    val message = when (failure) {
        Failure.Conflict -> "La informacion ha cambiado. Actualiza los datos e intenta nuevamente."
        Failure.Connection -> "No se pudo conectar. Revisa tu conexión."
        Failure.NotFound -> "No se encontró información de $subject."
        Failure.Forbidden -> "La sesión no tiene permiso para consultar $subject."
        Failure.InvalidRequest -> "El servidor rechazó la solicitud de $subject."
        Failure.Incompatible -> "Se recibió una respuesta incompatible al consultar $subject."
        Failure.Server -> "El servicio de $subject no está disponible en este momento."
        Failure.SessionEnded, Failure.Unauthorized -> "La sesión terminó. Inicia sesión nuevamente."
    }
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MobileComponentShapes.card,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 4.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            if (state.content != null) {
                Text("Se muestra la última consulta.", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onRetry) { Text("Reintentar", color = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
}

private val mexicoSpanish = Locale.forLanguageTag("es-MX")

internal fun BigDecimal.citizenNumber(): String {
    val value = stripTrailingZeros()
    return NumberFormat.getNumberInstance(mexicoSpanish).apply {
        maximumFractionDigits = value.scale().coerceAtLeast(0)
    }.format(value)
}

internal fun Double.citizenNumber(): String = if (isFinite()) BigDecimal.valueOf(this).citizenNumber() else CITIZEN_UNAVAILABLE

internal fun Long.citizenNumber(): String = NumberFormat.getIntegerInstance(mexicoSpanish).format(this)

internal fun String.citizenDate(): String {
    if (Build.VERSION.SDK_INT < 26) return this
    return try {
        OffsetDateTime.parse(this).format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm XXX", mexicoSpanish))
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(this).format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", mexicoSpanish))
        } catch (_: DateTimeParseException) {
            try {
                LocalDate.parse(this).format(DateTimeFormatter.ofPattern("d MMM yyyy", mexicoSpanish))
            } catch (_: DateTimeParseException) {
                this
            }
        }
    }
}
