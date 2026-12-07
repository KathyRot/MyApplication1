package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobileCitizenResult
import com.ecosuma.app.mobile.data.MobileProfileRepository
import com.ecosuma.app.mobile.data.MobileSessionManager

internal class MobileProfileUseCase(
    private val repository: MobileProfileRepository,
    private val session: MobileSessionManager.Credentials
) {
    fun isSessionCurrent(): Boolean = repository.isCurrent(session)

    suspend fun getProfile(): MobileCitizenResult<MobileUserProfile> = repository.getProfile(session)

    suspend fun updateProfile(
        firstName: String,
        lastName: String,
        phone: String?,
        colonia: String?
    ): MobileCitizenResult<Unit> = repository.updateProfile(session, firstName, lastName, phone, colonia)

    suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): MobileCitizenResult<Unit> = repository.changePassword(session, currentPassword, newPassword, confirmPassword)

    suspend fun getCustomization(): MobileCitizenResult<MobileCustomization> = repository.getCustomization(session)

    suspend fun updateCustomization(
        customization: MobileCustomization,
        expectedRevision: Long
    ): MobileCitizenResult<MobileCustomization> = repository.updateCustomization(session, customization, expectedRevision)
}
