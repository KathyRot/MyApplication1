package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileBenefit
import com.ecosuma.app.mobile.domain.MobileCampaign
import com.ecosuma.app.mobile.domain.MobileCampaignCenter
import com.ecosuma.app.mobile.domain.MobileCampaignStatus
import com.ecosuma.app.mobile.domain.MobileDonation
import com.ecosuma.app.mobile.domain.MobileDonationStatus
import com.ecosuma.app.mobile.domain.MobileDonationType
import com.ecosuma.app.mobile.domain.MobileDonationUnit
import com.ecosuma.app.mobile.domain.MobileRedemption
import com.ecosuma.app.mobile.domain.MobileRedemptionStatus
import com.ecosuma.app.mobile.domain.MobileWorkshop
import com.ecosuma.app.mobile.domain.MobileWorkshopModality
import com.ecosuma.app.mobile.domain.MobileWorkshopStatus
import java.math.BigDecimal
import kotlinx.serialization.Serializable

@Serializable
internal class MobileBenefitDto(
    val id: Long,
    val nombre: String,
    val descripcion: String?,
    @Serializable(with = MobileDecimalSerializer::class) val puntosRequeridos: BigDecimal,
    val stock: Int,
    val disponible: Boolean,
    val fechaRegistro: String,
    val activo: Boolean
) {
    fun toDomainOrNull(): MobileBenefit? {
        if (id <= 0 || nombre.isBlank() || puntosRequeridos.signum() <= 0 || stock < 0 || fechaRegistro.isBlank()) return null
        return MobileBenefit(id, nombre, descripcion, puntosRequeridos, stock, disponible, fechaRegistro, activo)
    }
}

@Serializable
internal class MobileRedemptionDto(
    val id: Long,
    val beneficioId: Long,
    val beneficio: String,
    @Serializable(with = MobileDecimalSerializer::class) val puntosUtilizados: BigDecimal,
    val fechaCanje: String,
    val estado: String,
    val usuarioId: Long,
    val fechaVencimiento: String?,
    val fechaConfirmacion: String?,
    val fechaCancelacion: String?,
    val motivoCancelacion: String?,
    val origenCancelacion: String?
) {
    fun toDomainOrNull(): MobileRedemption? {
        val status = MobileRedemptionStatus.entries.firstOrNull { it.label == estado } ?: return null
        if (id <= 0 || beneficioId <= 0 || usuarioId <= 0 || beneficio.isBlank() ||
            fechaCanje.isBlank() || puntosUtilizados.signum() <= 0
        ) return null
        return MobileRedemption(id, beneficioId, beneficio, puntosUtilizados, fechaCanje, fechaVencimiento,
            status, motivoCancelacion, origenCancelacion, usuarioId, fechaConfirmacion, fechaCancelacion)
    }
}

@Serializable
internal class MobileCreateRedemptionRequestDto(val idBeneficio: Long, val claveIdempotencia: String)

@Serializable
internal class MobileCancelRedemptionRequestDto(val motivo: String)

@Serializable
internal class MobileWorkshopDto(
    val idTaller: Long,
    val titulo: String,
    val descripcion: String,
    val imagenUrl: String?,
    val modalidad: String?,
    val ubicacion: String?,
    val fechaInicio: String?,
    val fechaFin: String?,
    val capacidadInformativa: Int?,
    val urlInscripcion: String?,
    val vigencia: String?
) {
    fun toDomainOrNull(): MobileWorkshop? {
        val status = when (vigencia) {
            "PROXIMO" -> MobileWorkshopStatus.Upcoming
            "EN_CURSO" -> MobileWorkshopStatus.InProgress
            "FINALIZADO" -> MobileWorkshopStatus.Finished
            "CANCELADO" -> MobileWorkshopStatus.Canceled
            null -> null
            else -> return null
        }
        val modality = when (modalidad) {
            "PRESENCIAL" -> MobileWorkshopModality.InPerson
            "VIRTUAL" -> MobileWorkshopModality.Virtual
            null -> null
            else -> return null
        }
        if (idTaller <= 0 || titulo.isBlank() || descripcion.isBlank() ||
            (capacidadInformativa != null && capacidadInformativa <= 0)
        ) return null
        return MobileWorkshop(idTaller, titulo, descripcion, imagenUrl, modality, ubicacion, fechaInicio,
            fechaFin, capacidadInformativa, urlInscripcion, status)
    }
}

@Serializable
internal class MobileCampaignDto(
    val idCampana: Long,
    val titulo: String,
    val descripcion: String,
    val objetivoAmbiental: String,
    val imagenUrl: String?,
    val ubicacion: String?,
    val fechaInicio: String?,
    val fechaFin: String?,
    val admiteDonaciones: Boolean,
    val condicionesParticipacion: String?,
    val vigencia: String?
) {
    fun toDomainOrNull(): MobileCampaign? {
        val status = if (vigencia == null) null
            else MobileCampaignStatus.entries.firstOrNull { it.label == vigencia } ?: return null
        if (idCampana <= 0 || titulo.isBlank() || descripcion.isBlank() || objetivoAmbiental.isBlank()) return null
        return MobileCampaign(idCampana, titulo, descripcion, objetivoAmbiental, fechaInicio, fechaFin,
            condicionesParticipacion, admiteDonaciones, status, imagenUrl, ubicacion)
    }
}

@Serializable
internal class MobileCampaignCenterDto(
    val idCentro: Long,
    val nombre: String,
    val participacionActiva: Boolean,
    val centroActivo: Boolean
) {
    fun toDomainOrNull(): MobileCampaignCenter? =
        if (idCentro <= 0 || nombre.isBlank()) null
        else MobileCampaignCenter(idCentro, nombre, participacionActiva, centroActivo)
}

@Serializable
internal class MobileDonationEligibilityDto(val elegible: Boolean, val motivo: String?)

@Serializable
internal class MobileDonationTypeDto(
    val idTipoDonacion: Long,
    val codigo: String,
    val nombre: String,
    val unidadMedida: String,
    val activo: Boolean,
    val revision: Long,
    val fechaCreacion: String,
    val fechaActualizacion: String,
    val fechaDesactivacion: String?
) {
    fun toDomainOrNull(): MobileDonationType? {
        val unit = MobileDonationUnit.entries.firstOrNull { it.label == unidadMedida } ?: return null
        if (idTipoDonacion <= 0 || nombre.isBlank()) return null
        return MobileDonationType(idTipoDonacion, nombre, unit, activo)
    }
}

@Serializable
internal class MobileDonationDto(
    val idDonacion: Long,
    val idCiudadano: Long,
    val idTipoDonacion: Long,
    val idCentro: Long,
    val idCampana: Long?,
    val descripcion: String,
    @Serializable(with = MobileDecimalSerializer::class) val cantidad: BigDecimal,
    val unidadMedida: String,
    val estado: String,
    val fechaRegistro: String,
    val fechaResolucion: String?,
    val motivoResolucion: String?,
    val idUsuarioRegistro: Long? = null,
    val idUsuarioResolucion: Long? = null
) {
    fun toDomainOrNull(applied: Boolean? = null): MobileDonation? {
        val unit = MobileDonationUnit.entries.firstOrNull { it.label == unidadMedida } ?: return null
        val status = MobileDonationStatus.entries.firstOrNull { it.label == estado } ?: return null
        if (minOf(idDonacion, idCiudadano, idTipoDonacion, idCentro) <= 0 ||
            (idCampana != null && idCampana <= 0) || descripcion.isBlank() ||
            cantidad.signum() <= 0 || fechaRegistro.isBlank()
        ) return null
        return MobileDonation(idDonacion, idCiudadano, idTipoDonacion, unit, idCentro, idCampana,
            descripcion, cantidad, fechaRegistro, status, motivoResolucion, applied, fechaResolucion)
    }
}

@Serializable
internal class MobileDonationChangeDto(val donacion: MobileDonationDto, val aplicado: Boolean)

@Serializable
internal data class MobileCreateDonationRequestDto(
    val idTipoDonacion: Long,
    val idCentro: Long,
    val idCampana: Long? = null,
    val descripcion: String,
    @Serializable(with = MobileDecimalSerializer::class) val cantidad: BigDecimal,
    val claveIdempotencia: String
)

@Serializable
internal class MobileCancelDonationRequestDto(val motivo: String? = null)
