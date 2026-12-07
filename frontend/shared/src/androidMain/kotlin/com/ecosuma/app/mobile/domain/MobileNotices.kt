package com.ecosuma.app.mobile.domain

internal const val MOBILE_NOTICE_PAGE_SIZE = 20

internal data class MobileNotice(
    val id: Long,
    val publicId: String,
    val type: String,
    val title: String,
    val message: String,
    val module: String,
    val reference: Long?,
    val createdAt: String,
    val readAt: String?
) {
    val cursor get() = NoticeCursor(createdAt, id)
}

internal data class NoticeCursor(val date: String, val id: Long) {
    fun follows(previous: NoticeCursor): Boolean {
        val current = MobileOffsetTimestamp.parse(date) ?: return false
        val prior = MobileOffsetTimestamp.parse(previous.date) ?: return false
        return current < prior || (current == prior && id < previous.id)
    }
}

internal data class MobileHighlightedAnnouncement(
    val id: Long,
    val title: String,
    val message: String,
    val location: String?,
    val canceled: Boolean,
    val priority: Int,
    val startsAt: String,
    val endsAt: String?,
    val requiresConfirmation: Boolean,
    val confirmationVersion: Long,
    val confirmedAt: String?
) {
    val cursor get() = AnnouncementCursor(priority, startsAt, id)
}

internal data class AnnouncementCursor(val priority: Int, val startsAt: String, val id: Long) {
    fun follows(previous: AnnouncementCursor): Boolean {
        if (priority != previous.priority) return priority < previous.priority
        return NoticeCursor(startsAt, id).follows(NoticeCursor(previous.startsAt, previous.id))
    }
}

internal data class MobileNoticePreference(val category: String, val enabled: Boolean, val revision: Long)
