package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileHighlightedAnnouncement
import com.ecosuma.app.mobile.domain.MobileNotice
import com.ecosuma.app.mobile.domain.MobileNoticePreference
import com.ecosuma.app.mobile.domain.MobileOffsetTimestamp
import java.util.UUID
import kotlinx.serialization.Serializable

internal fun noticeUuid(value: String?): String? {
    if (value == null || value.length != 36) return null
    return runCatching { UUID.fromString(value).toString() }.getOrNull()
        ?.takeIf { it.equals(value, ignoreCase = true) }
}

internal fun validFcmToken(token: String) =
    token.length in 1..1024 && token.encodeToByteArray().size <= 1024 &&
        token.none { it.isWhitespace() || it.isISOControl() }

@Serializable
internal class MobileNoticeDto(
    val idNotificacion: Long,
    val idPublico: String,
    val tipo: String,
    val titulo: String,
    val mensaje: String,
    val moduloDestino: String,
    val idReferencia: Long?,
    val fechaCreacion: String,
    val fechaLectura: String?
) {
    fun domain(): MobileNotice? {
        val publicId = noticeUuid(idPublico) ?: return null
        if (idNotificacion <= 0 || tipo.isBlank() || titulo.isBlank() || mensaje.isBlank() ||
            moduloDestino.isBlank() || MobileOffsetTimestamp.parse(fechaCreacion) == null ||
            (fechaLectura != null && MobileOffsetTimestamp.parse(fechaLectura) == null)
        ) return null
        return MobileNotice(idNotificacion, publicId, tipo, titulo, mensaje, moduloDestino,
            idReferencia, fechaCreacion, fechaLectura)
    }
}

@Serializable internal class MobileUnreadDto(val noLeidas: Long)
@Serializable internal class MobileNoticeReadDto(val fechaLectura: String)

@Serializable
internal class MobileHighlightedAnnouncementDto(
    val idAnuncio: Long,
    val titulo: String,
    val mensaje: String,
    val ubicacion: String?,
    val cancelado: Boolean,
    val prioridad: Int,
    val fechaInicio: String,
    val fechaFin: String?,
    val requiereConfirmacion: Boolean,
    val versionConfirmacion: Long,
    val fechaConfirmacion: String?
) {
    fun domain(): MobileHighlightedAnnouncement? {
        if (idAnuncio <= 0 || titulo.isBlank() || mensaje.isBlank() || prioridad < 0 ||
            (requiereConfirmacion && versionConfirmacion <= 0) ||
            MobileOffsetTimestamp.parse(fechaInicio) == null ||
            (fechaFin != null && MobileOffsetTimestamp.parse(fechaFin) == null) ||
            (fechaConfirmacion != null && MobileOffsetTimestamp.parse(fechaConfirmacion) == null)
        ) return null
        return MobileHighlightedAnnouncement(idAnuncio, titulo, mensaje, ubicacion, cancelado, prioridad,
            fechaInicio, fechaFin, requiereConfirmacion, versionConfirmacion, fechaConfirmacion)
    }
}

@Serializable internal class MobileConfirmAnnouncementRequest(val versionConfirmacion: Long)
@Serializable internal class MobileAnnouncementConfirmedDto(val fechaConfirmacion: String)

@Serializable
internal class MobileNoticePreferenceDto(val categoria: String, val habilitada: Boolean, val revision: Long) {
    fun domain() = MobileNoticePreference(categoria, habilitada, revision)
        .takeIf { categoria.isNotBlank() && revision >= 0 }
}

@Serializable internal class MobileNoticePreferenceRequest(val habilitada: Boolean, val revisionEsperada: Long)

@Serializable
class MobileInstallationRequest internal constructor(
    val idInstalacion: String,
    val credencial: String,
    val tokenFcm: String,
    val idDispositivoEsperado: Long? = null,
    val versionVinculacionEsperada: Long? = null,
    val reasignar: Boolean = false
)

@Serializable
class MobileDeviceBindingDto(
    val idDispositivo: Long,
    val versionVinculacion: Long,
    val primerInicio: Boolean = false
) {
    internal fun valid() = idDispositivo > 0 && versionVinculacion > 0
}

@Serializable
internal class MobileRotateDeviceRequest(val credencial: String, val versionVinculacion: Long, val tokenFcm: String)

@Serializable
internal class MobileUnlinkDeviceRequest(val credencial: String, val versionVinculacion: Long)
