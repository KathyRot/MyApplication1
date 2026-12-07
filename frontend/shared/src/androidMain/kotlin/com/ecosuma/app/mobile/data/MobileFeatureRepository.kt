package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileBenefit
import com.ecosuma.app.mobile.domain.MobileCampaign
import com.ecosuma.app.mobile.domain.MobileCampaignCenter
import com.ecosuma.app.mobile.domain.MobileDonationStatus
import com.ecosuma.app.mobile.domain.MobileRedemptionStatus
import com.ecosuma.app.mobile.domain.MobileDonation
import com.ecosuma.app.mobile.domain.MobileDonationType
import com.ecosuma.app.mobile.domain.MobileRedemption
import com.ecosuma.app.mobile.domain.MobileWorkshop
import java.math.BigDecimal
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class MobileFeatureRepository(
    private val api: MobileFeatureApi,
    private val sessions: MobileSessionManager
) {
    fun isCurrent(session: MobileSessionManager.Credentials): Boolean =
        sessions.credentialsForRequest() === session

    suspend fun benefits(session: MobileSessionManager.Credentials): MobileCitizenResult<List<MobileBenefit>> =
        request(session, api::benefits) { it.convertAll(MobileBenefitDto::toDomainOrNull)?.filter(MobileBenefit::active) }

    suspend fun benefit(session: MobileSessionManager.Credentials, id: Long): MobileCitizenResult<MobileBenefit> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return request(session, { api.benefit(it, id) }) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == id }
        }
    }

    suspend fun createRedemption(
        session: MobileSessionManager.Credentials,
        benefitId: Long,
        idempotencyKey: String
    ): MobileCitizenResult<MobileRedemption> {
        if (benefitId <= 0 || !MobilePendingOperations.isUuid(idempotencyKey)) return MobileCitizenResult.Failure.InvalidRequest
        val dto = MobileCreateRedemptionRequestDto(benefitId, idempotencyKey)
        return request(session, { api.createRedemption(it, dto) }) { response ->
            response.toDomainOrNull()?.takeIf { it.citizenId == session.user.id && it.benefitId == benefitId }
        }
    }

    suspend fun redemptionsHistory(session: MobileSessionManager.Credentials): MobileCitizenResult<List<MobileRedemption>> =
        request(session, api::redemptionsHistory) { entries ->
            entries.convertAll { it.toDomainOrNull()?.takeIf { item -> item.citizenId == session.user.id } }
                ?.distinctBy(MobileRedemption::id)
        }

    suspend fun redemption(session: MobileSessionManager.Credentials, id: Long): MobileCitizenResult<MobileRedemption> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return request(session, { api.redemption(it, id) }) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == id && it.citizenId == session.user.id }
        }
    }

    suspend fun cancelRedemption(
        session: MobileSessionManager.Credentials,
        id: Long,
        reason: String
    ): MobileCitizenResult<MobileRedemption> {
        if (id <= 0 || reason.isBlank()) return MobileCitizenResult.Failure.InvalidRequest
        return request(session, { api.cancelRedemption(it, id, reason.trim()) }) { dto ->
            dto.toDomainOrNull()?.takeIf {
                it.id == id && it.citizenId == session.user.id && it.status == MobileRedemptionStatus.Canceled
            }
        }
    }

    suspend fun workshops(
        session: MobileSessionManager.Credentials,
        despuesDeInicio: String? = null,
        despuesDeId: Long? = null
    ): MobileCitizenResult<List<MobileWorkshop>> =
        request(session, { api.workshops(it, despuesDeInicio, despuesDeId) }) { entries ->
            entries.convertAll(MobileWorkshopDto::toDomainOrNull)
        }

    suspend fun workshop(session: MobileSessionManager.Credentials, id: Long): MobileCitizenResult<MobileWorkshop> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return request(session, { api.workshop(it, id) }) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == id }
        }
    }

    suspend fun campaigns(
        session: MobileSessionManager.Credentials,
        despuesDeInicio: String? = null,
        despuesDeId: Long? = null
    ): MobileCitizenResult<List<MobileCampaign>> =
        request(session, { api.campaigns(it, despuesDeInicio, despuesDeId) }) { entries ->
            entries.convertAll(MobileCampaignDto::toDomainOrNull)
        }

    suspend fun campaign(session: MobileSessionManager.Credentials, id: Long): MobileCitizenResult<MobileCampaign> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return request(session, { api.campaign(it, id) }) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == id }
        }
    }

    suspend fun campaignCenters(
        session: MobileSessionManager.Credentials, id: Long
    ): MobileCitizenResult<List<MobileCampaignCenter>> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return request(session, { api.campaignCenters(it, id) }) {
            it.convertAll(MobileCampaignCenterDto::toDomainOrNull)?.distinctBy(MobileCampaignCenter::id)
        }
    }

    suspend fun campaignDonationEligibility(
        session: MobileSessionManager.Credentials, campaign: Long, center: Long
    ): MobileCitizenResult<Boolean> =
        request(session, { api.campaignDonationEligibility(it, campaign, center) }) { it.elegible }

    suspend fun donations(session: MobileSessionManager.Credentials): MobileCitizenResult<List<MobileDonation>> =
        request(session, api::donations) { entries ->
            entries.convertAll { it.toDomainOrNull()?.takeIf { item -> item.citizenId == session.user.id } }
                ?.distinctBy(MobileDonation::id)
        }

    suspend fun donation(session: MobileSessionManager.Credentials, id: Long): MobileCitizenResult<MobileDonation> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return request(session, { api.donation(it, id) }) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == id && it.citizenId == session.user.id }
        }
    }

    suspend fun donationTypes(session: MobileSessionManager.Credentials): MobileCitizenResult<List<MobileDonationType>> =
        request(session, api::donationTypes) { entries ->
            entries.convertAll(MobileDonationTypeDto::toDomainOrNull)?.filter(MobileDonationType::active)
                ?.distinctBy(MobileDonationType::id)
        }

    suspend fun createDonation(
        session: MobileSessionManager.Credentials,
        typeId: Long,
        centerId: Long,
        campaignId: Long?,
        description: String?,
        quantity: BigDecimal,
        idempotencyKey: String
    ): MobileCitizenResult<MobileDonation> {
        if (typeId <= 0 || centerId <= 0 || (campaignId != null && campaignId <= 0) ||
            description.isNullOrBlank() || quantity.signum() <= 0 || quantity > BigDecimal("99999999.99") ||
            quantity.stripTrailingZeros().scale() > 2 || !MobilePendingOperations.isUuid(idempotencyKey)
        ) return MobileCitizenResult.Failure.InvalidRequest
        val dto = MobileCreateDonationRequestDto(typeId, centerId, campaignId, description, quantity, idempotencyKey)
        return request(session, { api.createDonation(it, dto) }) { response ->
            response.donacion.toDomainOrNull(response.aplicado)?.takeIf {
                it.citizenId == session.user.id && it.donationTypeId == typeId && it.centerId == centerId &&
                    it.campaignId == campaignId && it.quantity.compareTo(quantity) == 0
            }
        }
    }

    suspend fun cancelDonation(
        session: MobileSessionManager.Credentials,
        id: Long,
        reason: String?
    ): MobileCitizenResult<MobileDonation> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return request(session, { api.cancelDonation(it, id, reason) }) { response ->
            response.donacion.toDomainOrNull(response.aplicado)?.takeIf {
                it.id == id && it.citizenId == session.user.id && it.status == MobileDonationStatus.Canceled
            }
        }
    }

    private inline fun <T, R : Any> List<T>.convertAll(convert: (T) -> R?): List<R>? =
        map { convert(it) ?: return null }

    private suspend fun <T, R : Any> request(
        session: MobileSessionManager.Credentials,
        read: suspend (MobileSessionManager.Credentials) -> MobileCitizenResult<T>,
        convert: (T) -> R?
    ): MobileCitizenResult<R> {
        currentCoroutineContext().ensureActive()
        if (!isCurrent(session)) return MobileCitizenResult.Failure.SessionEnded
        val result = read(session)
        currentCoroutineContext().ensureActive()
        if (!isCurrent(session)) return MobileCitizenResult.Failure.SessionEnded
        return when (result) {
            is MobileCitizenResult.Success -> convert(result.value)?.let { MobileCitizenResult.Success(it) }
                ?: MobileCitizenResult.Failure.Incompatible
            MobileCitizenResult.Failure.Unauthorized -> {
                sessions.invalidateIfCurrent(session)
                MobileCitizenResult.Failure.SessionEnded
            }
            is MobileCitizenResult.Failure -> result
        }
    }
}
