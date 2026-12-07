package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileCollectionCenter
import com.ecosuma.app.mobile.domain.MobileGeoPoint
import com.ecosuma.app.mobile.domain.MobileMaterial
import java.math.BigDecimal
import kotlinx.serialization.Serializable

@Serializable
internal class MobileMaterialDto(
    val id: Long,
    val nombre: String,
    val categoria: String? = null,
    @Serializable(with = MobileDecimalSerializer::class) val puntosPorKg: BigDecimal? = null,
    val activo: Boolean = true
) {
    fun toDomainOrNull(): MobileMaterial? {
        val cleanName = nombre.trim()
        if (id <= 0 || cleanName.isEmpty()) return null
        if (puntosPorKg != null && puntosPorKg.signum() < 0) return null
        return MobileMaterial(
            id = id,
            name = cleanName,
            category = categoria?.trim()?.takeIf(String::isNotEmpty),
            pointsPerUnit = puntosPorKg,
            active = activo
        )
    }
}

@Serializable
internal class MobileCollectionCenterDto(
    val id: Long,
    val nombre: String,
    val direccion: String,
    val latitud: Double? = null,
    val longitud: Double? = null,
    val horario: String? = null,
    val telefono: String? = null,
    val activo: Boolean = true
) {
    fun toDomainOrNull(): MobileCollectionCenter? {
        val cleanName = nombre.trim()
        val cleanAddress = direccion.trim()
        if (id <= 0 || cleanName.isEmpty() || cleanAddress.isEmpty()) return null
        return MobileCollectionCenter(
            id = id,
            name = cleanName,
            address = cleanAddress,
            schedule = horario?.trim()?.takeIf(String::isNotEmpty),
            phone = telefono?.trim()?.takeIf(String::isNotEmpty),
            location = MobileGeoPoint.of(latitud, longitud),
            active = activo
        )
    }
}

@Serializable
internal class MobileNearbyCenterDto(
    val id: Long,
    val nombre: String,
    val direccion: String,
    val latitud: Double,
    val longitud: Double,
    val horario: String? = null,
    val telefono: String? = null,
    val distanciaKm: Double
) {
    fun toDomainOrNull(): MobileCollectionCenter? {
        val cleanName = nombre.trim()
        val cleanAddress = direccion.trim()
        val point = MobileGeoPoint.of(latitud, longitud) ?: return null
        if (id <= 0 || cleanName.isEmpty() || cleanAddress.isEmpty()) return null
        if (!distanciaKm.isFinite() || distanciaKm < 0.0) return null
        return MobileCollectionCenter(
            id = id,
            name = cleanName,
            address = cleanAddress,
            schedule = horario?.trim()?.takeIf(String::isNotEmpty),
            phone = telefono?.trim()?.takeIf(String::isNotEmpty),
            location = point,
            distanceKm = distanciaKm,
            active = true
        )
    }
}
