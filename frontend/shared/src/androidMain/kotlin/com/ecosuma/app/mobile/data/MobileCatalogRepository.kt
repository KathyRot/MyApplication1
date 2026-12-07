package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileCollectionCenter
import com.ecosuma.app.mobile.domain.MobileGeoPoint
import com.ecosuma.app.mobile.domain.MobileMaterial
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class MobileCatalogRepository(
    private val api: MobileCatalogApi,
    private val sessions: MobileSessionManager
) {
    fun isCurrent(session: MobileSessionManager.Credentials): Boolean =
        sessions.credentialsForRequest() === session

    suspend fun materials(session: MobileSessionManager.Credentials): MobileCitizenResult<List<MobileMaterial>> =
        request(session, api::materials) { entries ->
            val domain = entries.mapNotNull(MobileMaterialDto::toDomainOrNull)
            if (domain.size != entries.size || domain.distinctBy { it.id }.size != domain.size) {
                null
            } else {
                domain.filter { it.active }
            }
        }

    suspend fun material(session: MobileSessionManager.Credentials, id: Long): MobileCitizenResult<MobileMaterial> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return when (val result = request(session, { api.material(it, id) }) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == id }
        }) {
            is MobileCitizenResult.Success -> if (result.value.active) result else MobileCitizenResult.Failure.NotFound
            is MobileCitizenResult.Failure -> result
        }
    }

    suspend fun centers(session: MobileSessionManager.Credentials): MobileCitizenResult<List<MobileCollectionCenter>> =
        request(session, api::centers) { entries ->
            val domain = entries.mapNotNull(MobileCollectionCenterDto::toDomainOrNull)
            if (domain.size != entries.size || domain.distinctBy { it.id }.size != domain.size) {
                null
            } else {
                domain.filter { it.active }
            }
        }

    suspend fun center(session: MobileSessionManager.Credentials, id: Long): MobileCitizenResult<MobileCollectionCenter> {
        if (id <= 0) return MobileCitizenResult.Failure.NotFound
        return when (val result = request(session, { api.center(it, id) }) { dto ->
            dto.toDomainOrNull()?.takeIf { it.id == id }
        }) {
            is MobileCitizenResult.Success -> if (result.value.active) result else MobileCitizenResult.Failure.NotFound
            is MobileCitizenResult.Failure -> result
        }
    }

    suspend fun nearbyCenters(
        session: MobileSessionManager.Credentials,
        location: MobileGeoPoint
    ): MobileCitizenResult<List<MobileCollectionCenter>> =
        request(session, { api.nearbyCenters(it, location) }) { entries ->
            val domain = entries.mapNotNull(MobileNearbyCenterDto::toDomainOrNull)
            if (domain.size != entries.size || domain.distinctBy { it.id }.size != domain.size) {
                null
            } else {
                domain.sortedBy { it.distanceKm ?: Double.MAX_VALUE }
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
