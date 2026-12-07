package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.AnnouncementCursor
import com.ecosuma.app.mobile.domain.MobileOffsetTimestamp
import com.ecosuma.app.mobile.domain.NoticeCursor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class MobileNotificationRepository(
    private val api: MobileNotificationApi,
    private val sessions: MobileSessionManager
) {
    fun current(s: MobileSessionManager.Credentials) = sessions.credentialsForRequest() === s

    suspend fun list(s: MobileSessionManager.Credentials, unread: Boolean, cursor: NoticeCursor? = null) =
        request(s, { api.notices(s, unread, cursor) }) { rows -> rows.mapComplete(MobileNoticeDto::domain) }

    suspend fun unread(s: MobileSessionManager.Credentials) =
        request(s, { api.unread(s) }) { it.noLeidas.takeIf { count -> count >= 0 } }

    suspend fun detail(s: MobileSessionManager.Credentials, id: String): MobileCitizenResult<com.ecosuma.app.mobile.domain.MobileNotice> {
        val publicId = noticeUuid(id) ?: return MobileCitizenResult.Failure.InvalidRequest
        return request(s, { api.detail(s, publicId) }) { it.domain()?.takeIf { value -> value.publicId == publicId } }
    }

    suspend fun markRead(s: MobileSessionManager.Credentials, id: String): MobileCitizenResult<String> {
        val publicId = noticeUuid(id) ?: return MobileCitizenResult.Failure.InvalidRequest
        return request(s, { api.read(s, publicId) }) { it.fechaLectura.takeIf { date -> MobileOffsetTimestamp.parse(date) != null } }
    }

    suspend fun announcements(s: MobileSessionManager.Credentials, includeConfirmed: Boolean, cursor: AnnouncementCursor? = null) =
        request(s, { api.announcements(s, includeConfirmed, cursor) }) { rows ->
            rows.mapComplete(MobileHighlightedAnnouncementDto::domain)
        }

    suspend fun confirm(s: MobileSessionManager.Credentials, id: Long, version: Long): MobileCitizenResult<String> {
        if (id <= 0 || version <= 0) return MobileCitizenResult.Failure.InvalidRequest
        return request(s, { api.confirm(s, id, version) }) {
            it.fechaConfirmacion.takeIf { date -> MobileOffsetTimestamp.parse(date) != null }
        }
    }

    suspend fun preferences(s: MobileSessionManager.Credentials) =
        request(s, { api.preferences(s) }) { it.mapComplete(MobileNoticePreferenceDto::domain) }

    suspend fun updatePreference(s: MobileSessionManager.Credentials, category: String, enabled: Boolean, revision: Long):
        MobileCitizenResult<com.ecosuma.app.mobile.domain.MobileNoticePreference> {
        if (!CATEGORY.matches(category) || revision < 0) return MobileCitizenResult.Failure.InvalidRequest
        return request(s, { api.updatePreference(s, category, enabled, revision) }) { dto ->
            dto.domain()?.takeIf { it.category == category && it.revision >= revision }
        }
    }

    suspend fun register(s: MobileSessionManager.Credentials, request: MobileInstallationRequest) =
        request(s, { api.register(s, request) }, keepDeviceBinding = true) { it.takeIf(MobileDeviceBindingDto::valid) }

    suspend fun rotate(s: MobileSessionManager.Credentials, id: Long, request: MobileRotateDeviceRequest) =
        request(s, { api.rotate(s, id, request) }, keepDeviceBinding = true) {
            it.takeIf { result -> result.valid() && result.idDispositivo == id &&
                result.versionVinculacion >= request.versionVinculacion }
        }

    suspend fun unlink(s: MobileSessionManager.Credentials, id: Long, request: MobileUnlinkDeviceRequest) =
        api.unlink(s, id, request)

    private suspend fun <T, R : Any> request(
        s: MobileSessionManager.Credentials, call: suspend () -> MobileCitizenResult<T>,
        keepDeviceBinding: Boolean = false, convert: (T) -> R?
    ): MobileCitizenResult<R> {
        currentCoroutineContext().ensureActive()
        if (!current(s)) return MobileCitizenResult.Failure.SessionEnded
        val result = call()
        currentCoroutineContext().ensureActive()
        if (!current(s) && !(keepDeviceBinding && result is MobileCitizenResult.Success)) {
            return MobileCitizenResult.Failure.SessionEnded
        }
        return when (result) {
            is MobileCitizenResult.Success -> convert(result.value)?.let { MobileCitizenResult.Success(it) }
                ?: MobileCitizenResult.Failure.Incompatible
            MobileCitizenResult.Failure.Unauthorized -> {
                sessions.invalidateIfCurrent(s)
                MobileCitizenResult.Failure.SessionEnded
            }
            is MobileCitizenResult.Failure -> result
        }
    }

    private inline fun <T, R : Any> List<T>.mapComplete(convert: (T) -> R?): List<R>? =
        map { convert(it) ?: return null }

    companion object { private val CATEGORY = Regex("[A-Za-z0-9_]{1,80}") }
}
