package com.ecosuma.models

import com.ecosuma.notifications.Solicitud007Invalida
import com.ecosuma.notifications.validar007
import java.math.BigDecimal
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal enum class UnidadDonacion { PIEZA, PAR, KG }

@Serializable
internal enum class EstadoDonacion { PENDIENTE, CONFIRMADA, RECHAZADA, CANCELADA }

private val cantidadMaximaDonacion = BigDecimal("99999999.99")

@Serializable
internal data class AltaDonacionRequest(
    val idTipoDonacion: Long,
    val idCentro: Long,
    val descripcion: String,
    val cantidad: JsonPrimitive,
    val claveIdempotencia: String,
    val idCampana: Long? = null
) {
    fun cantidadExacta(): BigDecimal {
        validar007(idTipoDonacion > 0 && idCentro > 0 && (idCampana == null || idCampana > 0) &&
            descripcion.isNotBlank() && !cantidad.isString)
        val valor = cantidad.content.toBigDecimalOrNull() ?: throw Solicitud007Invalida()
        validar007(valor.signum() > 0 && valor <= cantidadMaximaDonacion && valor.stripTrailingZeros().scale() <= 2)
        // SQL valida la escala original contra la unidad vigente o histórica.
        return valor
    }

}

@Serializable
internal data class AltaDonacionAcopioRequest(val idCiudadano: Long, val datos: AltaDonacionRequest)

@Serializable
internal data class TipoDonacionDto(
    val idTipoDonacion: Long,
    val codigo: String,
    val nombre: String,
    val unidadMedida: UnidadDonacion,
    val activo: Boolean,
    val revision: Long,
    val fechaCreacion: String,
    val fechaActualizacion: String,
    val fechaDesactivacion: String?
)

@Serializable
internal data class DonacionDto(
    val idDonacion: Long,
    val idCiudadano: Long,
    val idTipoDonacion: Long,
    val idCentro: Long,
    val idCampana: Long?,
    val descripcion: String,
    val cantidad: JsonPrimitive,
    val unidadMedida: UnidadDonacion,
    val estado: EstadoDonacion,
    val fechaRegistro: String,
    val fechaResolucion: String?,
    val motivoResolucion: String?,
    val idUsuarioRegistro: Long? = null,
    val idUsuarioResolucion: Long? = null
)

@Serializable
internal data class CambioDonacionDto(val donacion: DonacionDto, val aplicado: Boolean)

@Serializable
internal data class CambioTipoDonacionDto(val tipo: TipoDonacionDto, val aplicado: Boolean)

@Serializable
internal data class ConflictoDonacionDto(
    val success: Boolean,
    val message: String,
    val codigo: String,
    val estado: EstadoDonacion? = null,
    val motivo: String? = null
)
