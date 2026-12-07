package com.ecosuma.app.mobile.domain

import java.math.BigDecimal

internal data class MobileEcoPoints(
    val available: BigDecimal,
    val accumulated: BigDecimal,
    val redeemed: BigDecimal,
    val returned: BigDecimal
) {
    val hasMovements: Boolean
        get() = listOf(available, accumulated, redeemed, returned).any { it.signum() != 0 }
}

internal data class MobileDashboard(
    val points: MobileEcoPoints,
    val kilograms: Double,
    val deliveries: Long,
    val redeemedBenefits: Long,
    val months: List<MobileRecyclingMonth>,
    val materials: List<MobileRecycledMaterial>
)

internal data class MobileRecyclingMonth(
    val period: String,
    val kilograms: Double,
    val deliveries: Long,
    val points: BigDecimal
)

internal data class MobileRecycledMaterial(
    val id: Long,
    val name: String,
    val quantity: Double,
    val unit: String,
    val deliveries: Long
)

internal fun List<MobileRecycledMaterial>.groupByReportedUnit(): Map<String, List<MobileRecycledMaterial>> =
    groupBy { it.unit.trim() }

internal enum class MobileDeliveryStatus(val label: String) {
    Pending("Pendiente"),
    Validated("Validada"),
    Rejected("Rechazada"),
    Unknown("Estado no disponible")
}

internal data class MobileDelivery(
    val id: Long,
    val materialId: Long,
    val centerId: Long,
    val material: String?,
    val center: String?,
    val quantity: BigDecimal?,
    val unit: String?,
    val points: BigDecimal?,
    val date: String?,
    val status: MobileDeliveryStatus
)
