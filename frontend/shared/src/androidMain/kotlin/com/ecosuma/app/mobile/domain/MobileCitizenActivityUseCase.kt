package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobileCitizenRepository
import com.ecosuma.app.mobile.data.MobileSessionManager

internal class MobileCitizenActivityUseCase(
    private val repository: MobileCitizenRepository,
    private val session: MobileSessionManager.Credentials
) {
    fun isSessionCurrent() = repository.isCurrent(session)

    suspend fun dashboard() = repository.dashboard(session)
    suspend fun history() = repository.history(session)
    suspend fun points() = repository.points(session)
    suspend fun delivery(entry: MobileDelivery) = repository.delivery(session, entry.id)
}
