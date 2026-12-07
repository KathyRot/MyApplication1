package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.EcoPersonajeCatalog
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.ecosuma.app.mobile.domain.MobileUserProfile
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryValidation
import com.ecosuma.app.mobile.domain.validateProfileFields
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class MobileProfileRepository(
    private val api: MobileProfileApi,
    private val sessions: MobileSessionManager
) {
    fun isCurrent(session: MobileSessionManager.Credentials): Boolean =
        sessions.credentialsForRequest() === session

    suspend fun getProfile(session: MobileSessionManager.Credentials): MobileCitizenResult<MobileUserProfile> =
        request(session, api::getProfile) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == session.user.id }
        }

    suspend fun updateProfile(
        session: MobileSessionManager.Credentials,
        firstName: String,
        lastName: String,
        phone: String?,
        colonia: String?
    ): MobileCitizenResult<Unit> {
        val validation = validateProfileFields(firstName, lastName, phone.orEmpty(), colonia.orEmpty())
        if (validation != null) return MobileCitizenResult.Failure.Incompatible

        val dto = MobileUpdateProfileRequestDto(
            nombre = firstName.trim(),
            apellido = lastName.trim(),
            telefono = phone?.trim()?.takeIf(String::isNotEmpty),
            colonia = colonia?.trim()
        )
        return request(session, { api.updateProfile(it, dto) }) { response ->
            Unit.takeIf { response.success }
        }
    }

    suspend fun changePassword(
        session: MobileSessionManager.Credentials,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): MobileCitizenResult<Unit> {
        if (currentPassword.isBlank() || currentPassword == newPassword ||
            !MobilePasswordRecoveryValidation.validatePassword(newPassword, confirmPassword).isValid
        ) return MobileCitizenResult.Failure.Incompatible

        val dto = MobileChangePasswordRequestDto(currentPassword, newPassword, confirmPassword)
        return request(session, { api.changePassword(it, dto) }) { response ->
            Unit.takeIf { response.success }
        }
    }

    suspend fun getCustomization(session: MobileSessionManager.Credentials): MobileCitizenResult<MobileCustomization> =
        request(session, api::getCustomization) { dto ->
            dto.toDomainOrNull()
        }

    suspend fun updateCustomization(
        session: MobileSessionManager.Credentials,
        customization: MobileCustomization,
        expectedRevision: Long
    ): MobileCitizenResult<MobileCustomization> {
        val pid = customization.characterId
        val tone = customization.toneId
        val bg = customization.backgroundId
        val equipped = customization.equippedIds
        val name = customization.name?.trim()?.takeIf(String::isNotEmpty)
        val outfit = customization.outfitId

        if (expectedRevision < 0 ||
            !EcoPersonajeCatalog.isCharacterValid(pid) ||
            !EcoPersonajeCatalog.isToneValid(tone) ||
            !EcoPersonajeCatalog.isBackgroundValid(bg) ||
            !EcoPersonajeCatalog.isEquipmentValid(equipped) ||
            (outfit != null && !EcoPersonajeCatalog.isOutfitValid(outfit)) ||
            (name != null && name.codePointCount(0, name.length) > 28)
        ) return MobileCitizenResult.Failure.Incompatible

        val dto = MobileUpdateCustomizationRequestDto(pid, name, tone, bg, equipped, outfit, expectedRevision)
        return request(session, { api.updateCustomization(it, dto) }) { response ->
            response.toDomainOrNull()?.takeIf { it.revision > expectedRevision }
        }
    }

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
