package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobileCitizenResult
import com.ecosuma.app.mobile.data.MobileFeatureRepository
import com.ecosuma.app.mobile.data.MobileSessionManager
import java.math.BigDecimal

internal class MobileFeatureUseCase(
    private val repository: MobileFeatureRepository,
    private val session: MobileSessionManager.Credentials
) {
    fun isSessionCurrent(): Boolean = repository.isCurrent(session)

    // Beneficios
    suspend fun benefits(): MobileCitizenResult<List<MobileBenefit>> = repository.benefits(session)

    suspend fun benefit(id: Long): MobileCitizenResult<MobileBenefit> = repository.benefit(session, id)

    suspend fun createRedemption(benefitId: Long, idempotencyKey: String): MobileCitizenResult<MobileRedemption> =
        repository.createRedemption(session, benefitId, idempotencyKey)

    suspend fun redemptionsHistory(): MobileCitizenResult<List<MobileRedemption>> = repository.redemptionsHistory(session)

    suspend fun redemption(id: Long): MobileCitizenResult<MobileRedemption> = repository.redemption(session, id)

    suspend fun cancelRedemption(id: Long, reason: String): MobileCitizenResult<MobileRedemption> =
        repository.cancelRedemption(session, id, reason)

    // Talleres
    suspend fun workshops(despuesDeInicio: String? = null, despuesDeId: Long? = null): MobileCitizenResult<List<MobileWorkshop>> =
        repository.workshops(session, despuesDeInicio, despuesDeId)

    suspend fun workshop(id: Long): MobileCitizenResult<MobileWorkshop> = repository.workshop(session, id)

    // Campañas
    suspend fun campaigns(despuesDeInicio: String? = null, despuesDeId: Long? = null): MobileCitizenResult<List<MobileCampaign>> =
        repository.campaigns(session, despuesDeInicio, despuesDeId)

    suspend fun campaign(id: Long): MobileCitizenResult<MobileCampaign> = repository.campaign(session, id)

    suspend fun campaignCenters(id: Long): MobileCitizenResult<List<MobileCampaignCenter>> =
        repository.campaignCenters(session, id)

    suspend fun campaignDonationEligibility(campaign: Long, center: Long): MobileCitizenResult<Boolean> =
        repository.campaignDonationEligibility(session, campaign, center)

    // Donaciones
    suspend fun donations(): MobileCitizenResult<List<MobileDonation>> = repository.donations(session)

    suspend fun donation(id: Long): MobileCitizenResult<MobileDonation> = repository.donation(session, id)

    suspend fun donationTypes(): MobileCitizenResult<List<MobileDonationType>> = repository.donationTypes(session)

    suspend fun createDonation(
        typeId: Long,
        centerId: Long,
        campaignId: Long?,
        description: String?,
        quantity: BigDecimal,
        idempotencyKey: String
    ): MobileCitizenResult<MobileDonation> = repository.createDonation(
        session = session,
        typeId = typeId,
        centerId = centerId,
        campaignId = campaignId,
        description = description,
        quantity = quantity,
        idempotencyKey = idempotencyKey
    )

    suspend fun cancelDonation(id: Long, reason: String?): MobileCitizenResult<MobileDonation> =
        repository.cancelDonation(session, id, reason)
}
