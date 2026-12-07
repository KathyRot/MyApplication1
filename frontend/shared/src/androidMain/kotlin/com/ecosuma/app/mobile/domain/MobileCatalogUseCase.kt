package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobileCatalogRepository
import com.ecosuma.app.mobile.data.MobileSessionManager

internal class MobileCatalogUseCase(
    private val repository: MobileCatalogRepository,
    private val session: MobileSessionManager.Credentials
) {
    fun isSessionCurrent() = repository.isCurrent(session)

    suspend fun materials() = repository.materials(session)
    suspend fun material(id: Long) = repository.material(session, id)
    suspend fun centers() = repository.centers(session)
    suspend fun center(id: Long) = repository.center(session, id)
    suspend fun nearbyCenters(location: MobileGeoPoint) = repository.nearbyCenters(session, location)
}
