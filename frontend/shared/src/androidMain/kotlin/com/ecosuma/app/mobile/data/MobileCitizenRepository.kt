package com.ecosuma.app.mobile.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class MobileCitizenRepository(
    private val api: MobileCitizenApi,
    private val sessions: MobileSessionManager
) {
    fun isCurrent(session: MobileSessionManager.Credentials): Boolean =
        sessions.credentialsForRequest() === session

    suspend fun dashboard(session: MobileSessionManager.Credentials) = request(session, api::dashboard) { dto ->
        dto.takeIf { it.usuarioId == session.user.id }?.toDomain()
    }

    suspend fun history(session: MobileSessionManager.Credentials) = request(session, api::history) { entries ->
        entries.takeIf { deliveries ->
            deliveries.all { it.usuarioId == session.user.id && it.id > 0 } &&
                deliveries.distinctBy { it.id }.size == deliveries.size
        }?.map(MobileDeliveryDto::toDomain)
    }

    suspend fun delivery(session: MobileSessionManager.Credentials, id: Long) =
        request(session, { api.delivery(it, id) }) { dto ->
            dto.takeIf { it.usuarioId == session.user.id && it.id == id }?.toDomain()
        }

    suspend fun points(session: MobileSessionManager.Credentials) = request(session, api::points) { dto ->
        dto.takeIf { it.usuarioId == session.user.id }?.toDomain()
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
