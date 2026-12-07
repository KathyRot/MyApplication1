package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobileNotificationRepository
import com.ecosuma.app.mobile.data.MobileSessionManager

internal class MobileNotificationUseCase(
    private val repository: MobileNotificationRepository,
    private val session: MobileSessionManager.Credentials
) {
    fun current() = repository.current(session)
    suspend fun list(unreadOnly: Boolean, cursor: NoticeCursor? = null) = repository.list(session, unreadOnly, cursor)
    suspend fun unread() = repository.unread(session)
    suspend fun detail(id: String) = repository.detail(session, id)
    suspend fun markRead(id: String) = repository.markRead(session, id)
    suspend fun announcements(includeConfirmed: Boolean, cursor: AnnouncementCursor? = null) =
        repository.announcements(session, includeConfirmed, cursor)
    suspend fun confirm(id: Long, version: Long) = repository.confirm(session, id, version)
    suspend fun preferences() = repository.preferences(session)
    suspend fun updatePreference(preference: MobileNoticePreference, enabled: Boolean) =
        repository.updatePreference(session, preference.category, enabled, preference.revision)
}
