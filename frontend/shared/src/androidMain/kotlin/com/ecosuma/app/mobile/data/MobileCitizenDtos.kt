package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileDashboard
import com.ecosuma.app.mobile.domain.MobileDelivery
import com.ecosuma.app.mobile.domain.MobileDeliveryStatus
import com.ecosuma.app.mobile.domain.MobileEcoPoints
import com.ecosuma.app.mobile.domain.MobileRecycledMaterial
import com.ecosuma.app.mobile.domain.MobileRecyclingMonth
import java.math.BigDecimal
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral

@Serializable
internal class MobileDashboardDto(
    val usuarioId: Long,
    val indicadores: MobileDashboardIndicatorsDto,
    val actividadMensual: List<MobileRecyclingMonthDto>,
    val materialesReciclados: List<MobileRecycledMaterialDto>
) {
    fun toDomain(): MobileDashboard = MobileDashboard(
        points = indicadores.points(),
        kilograms = indicadores.kgReciclados,
        deliveries = indicadores.entregasRealizadas,
        redeemedBenefits = indicadores.beneficiosCanjeados,
        months = actividadMensual.map { MobileRecyclingMonth(it.periodo, it.kgReciclados, it.entregas, it.puntos) },
        materials = materialesReciclados.map {
            MobileRecycledMaterial(it.materialId, it.material, it.cantidad, it.unidadMedida, it.entregas)
        }
    )
}

@Serializable
internal class MobileDashboardIndicatorsDto(
    @Serializable(with = MobileDecimalSerializer::class) val puntosDisponibles: BigDecimal,
    @Serializable(with = MobileDecimalSerializer::class) val puntosAcumulados: BigDecimal,
    @Serializable(with = MobileDecimalSerializer::class) val puntosCanjeados: BigDecimal,
    @Serializable(with = MobileDecimalSerializer::class) val puntosDevueltos: BigDecimal,
    val kgReciclados: Double,
    val entregasRealizadas: Long,
    val beneficiosCanjeados: Long
) {
    fun points() = MobileEcoPoints(puntosDisponibles, puntosAcumulados, puntosCanjeados, puntosDevueltos)
}

@Serializable
internal class MobileRecyclingMonthDto(
    val periodo: String,
    val kgReciclados: Double,
    val entregas: Long,
    @Serializable(with = MobileDecimalSerializer::class) val puntos: BigDecimal
)

@Serializable
internal class MobileRecycledMaterialDto(
    val materialId: Long,
    val material: String,
    val cantidad: Double,
    val unidadMedida: String,
    val entregas: Long
)

@Serializable
internal class MobileEcoPointsDto(
    val usuarioId: Long,
    @Serializable(with = MobileDecimalSerializer::class) val puntosDisponibles: BigDecimal,
    @Serializable(with = MobileDecimalSerializer::class) val puntosAcumulados: BigDecimal,
    @Serializable(with = MobileDecimalSerializer::class) val puntosCanjeados: BigDecimal,
    @Serializable(with = MobileDecimalSerializer::class) val puntosDevueltos: BigDecimal
) {
    fun toDomain() = MobileEcoPoints(puntosDisponibles, puntosAcumulados, puntosCanjeados, puntosDevueltos)
}

@Serializable
internal class MobileDeliveryDto(
    val id: Long,
    val usuarioId: Long,
    val materialId: Long,
    val centroAcopioId: Long,
    val material: String? = null,
    val centroAcopio: String? = null,
    @Serializable(with = MobileDecimalSerializer::class) val cantidad: BigDecimal? = null,
    val unidadMedida: String? = null,
    @Serializable(with = MobileDecimalSerializer::class) val puntosObtenidos: BigDecimal? = null,
    val fecha: String? = null,
    val estado: String? = null
) {
    fun toDomain() = MobileDelivery(
        id = id,
        materialId = materialId,
        centerId = centroAcopioId,
        material = material?.takeIf(String::isNotBlank),
        center = centroAcopio?.takeIf(String::isNotBlank),
        quantity = cantidad,
        unit = unidadMedida?.takeIf(String::isNotBlank),
        points = puntosObtenidos,
        date = fecha?.takeIf(String::isNotBlank),
        status = when (estado) {
            "PENDIENTE" -> MobileDeliveryStatus.Pending
            "VALIDADO" -> MobileDeliveryStatus.Validated
            "RECHAZADO" -> MobileDeliveryStatus.Rejected
            else -> MobileDeliveryStatus.Unknown
        }
    )
}

internal object MobileDecimalSerializer : KSerializer<BigDecimal> {
    override val descriptor = PrimitiveSerialDescriptor("EcoSumaDecimal", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): BigDecimal {
        val value = (decoder as JsonDecoder).decodeJsonElement() as? JsonPrimitive
        return value?.takeUnless { it.isString }?.content?.toBigDecimalOrNull()
            ?: throw SerializationException("Se esperaba un número decimal")
    }

    @OptIn(ExperimentalSerializationApi::class)
    override fun serialize(encoder: Encoder, value: BigDecimal) {
        // The donation API validates the original scale and expects a JSON number.
        (encoder as JsonEncoder).encodeJsonElement(JsonUnquotedLiteral(value.toString()))
    }
}
