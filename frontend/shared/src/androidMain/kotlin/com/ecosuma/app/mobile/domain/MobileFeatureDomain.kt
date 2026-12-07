package com.ecosuma.app.mobile.domain

import java.math.BigDecimal
import java.net.URI

internal data class MobileBenefit(
    val id: Long,
    val name: String,
    val description: String?,
    val pointsRequired: BigDecimal,
    val stock: Int,
    val available: Boolean,
    val registrationDate: String,
    val active: Boolean
)

internal enum class MobileRedemptionStatus(val label: String) {
    Pending("PENDIENTE"),
    Confirmed("CONFIRMADO"),
    Canceled("CANCELADO")
}

internal data class MobileRedemption(
    val id: Long,
    val benefitId: Long,
    val benefitName: String,
    val pointsUsed: BigDecimal,
    val date: String,
    val expirationDate: String?,
    val status: MobileRedemptionStatus,
    val cancelReason: String?,
    val cancelSource: String?,
    val citizenId: Long,
    val confirmationDate: String?,
    val cancellationDate: String?
)

internal enum class MobileWorkshopModality(val label: String) {
    InPerson("PRESENCIAL"), Virtual("VIRTUAL")
}

internal enum class MobileWorkshopStatus(val label: String) {
    Upcoming("PRÓXIMO"), InProgress("EN CURSO"), Finished("FINALIZADO"), Canceled("CANCELADO")
}

internal data class MobileWorkshop(
    val id: Long,
    val title: String,
    val description: String,
    val imageUrl: String?,
    val modality: MobileWorkshopModality?,
    val location: String?,
    val startDate: String?,
    val endDate: String?,
    val capacity: Int?,
    val registrationUrl: String?,
    val status: MobileWorkshopStatus?
) {
    fun registrationLink(nowMillis: Long): String? {
        if (status != MobileWorkshopStatus.Upcoming) return null
        val start = MobileOffsetTimestamp.parse(startDate) ?: return null
        if (!start.isAfterMillis(nowMillis)) return null
        val original = registrationUrl ?: return null
        val uri = runCatching { URI(original).parseServerAuthority() }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || !uri.isAbsolute ||
            uri.host.isNullOrBlank() || uri.rawUserInfo != null ||
            (uri.port != -1 && uri.port !in 1..65535)
        ) return null
        return uri.toASCIIString()
    }
}

internal enum class MobileCampaignStatus(val label: String) {
    Upcoming("PRÓXIMA"), Active("VIGENTE"), Finished("FINALIZADA"), Canceled("CANCELADA")
}

internal data class MobileCampaign(
    val id: Long,
    val title: String,
    val description: String,
    val environmentalGoal: String,
    val startDate: String?,
    val endDate: String?,
    val conditions: String?,
    val allowsDonations: Boolean,
    val status: MobileCampaignStatus?,
    val imageUrl: String?,
    val location: String?
)

internal data class MobileCampaignCenter(
    val id: Long,
    val name: String,
    val participationActive: Boolean,
    val centerActive: Boolean
) {
    val canReceiveDonation: Boolean get() = participationActive && centerActive
}

internal enum class MobileDonationUnit(val label: String) {
    Piece("PIEZA"), Pair("PAR"), Kg("KG")
}

internal data class MobileDonationType(
    val id: Long,
    val name: String,
    val unit: MobileDonationUnit,
    val active: Boolean
)

internal enum class MobileDonationStatus(val label: String) {
    Pending("PENDIENTE"), Confirmed("CONFIRMADA"), Rejected("RECHAZADA"), Canceled("CANCELADA")
}

internal data class MobileDonation(
    val id: Long,
    val citizenId: Long,
    val donationTypeId: Long,
    val unit: MobileDonationUnit,
    val centerId: Long,
    val campaignId: Long?,
    val description: String,
    val quantity: BigDecimal,
    val date: String,
    val status: MobileDonationStatus,
    val cancelReason: String?,
    val applied: Boolean?,
    val resolutionDate: String?
)
