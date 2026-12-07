package com.ecosuma.app.mobile.domain

import java.math.BigDecimal

internal data class MobileGeoPoint(
    val latitude: Double,
    val longitude: Double
) {
    companion object {
        fun of(latitude: Double?, longitude: Double?): MobileGeoPoint? {
            if (latitude == null || longitude == null) return null
            if (!latitude.isFinite() || !longitude.isFinite()) return null
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
            return MobileGeoPoint(latitude, longitude)
        }
    }
}

internal data class MobileMaterial(
    val id: Long,
    val name: String,
    val category: String?,
    val pointsPerUnit: BigDecimal?,
    val unit: String? = null,
    val description: String? = null,
    val imageUrl: String? = null,
    val active: Boolean = true,
    val acceptedCenters: List<MobileCollectionCenter> = emptyList()
)

internal data class MobileCollectionCenter(
    val id: Long,
    val name: String,
    val address: String,
    val schedule: String?,
    val phone: String?,
    val location: MobileGeoPoint?,
    val distanceKm: Double? = null,
    val active: Boolean = true,
    val acceptedMaterials: List<MobileMaterial> = emptyList()
)
