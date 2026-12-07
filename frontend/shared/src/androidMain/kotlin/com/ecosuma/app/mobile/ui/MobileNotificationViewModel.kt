package com.ecosuma.app.mobile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobileCitizenResult
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.domain.AnnouncementCursor
import com.ecosuma.app.mobile.domain.MOBILE_NOTICE_PAGE_SIZE
import com.ecosuma.app.mobile.domain.MobileHighlightedAnnouncement
import com.ecosuma.app.mobile.domain.MobileNotice
import com.ecosuma.app.mobile.domain.MobileNoticePreference
import com.ecosuma.app.mobile.domain.MobileNotificationUseCase
import com.ecosuma.app.mobile.domain.NoticeCursor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class MobileNotificationState(
    val notices: MobileCitizenLoad<List<MobileNotice>> = MobileCitizenLoad(),
    val unreadOnly: Boolean = false,
    val noticeCursor: NoticeCursor? = null,
    val unread: Long? = null,
    val details: Map<String, MobileCitizenLoad<MobileNotice>> = emptyMap(),
    val marking: Set<String> = emptySet(),
    val readError: Failure? = null,
    val announcements: MobileCitizenLoad<List<MobileHighlightedAnnouncement>> = MobileCitizenLoad(),
    val includeConfirmed: Boolean = false,
    val announcementCursor: AnnouncementCursor? = null,
    val confirming: Long? = null,
    val confirmationError: Failure? = null,
    val blockedConfirmation: Long? = null,
    val preferences: MobileCitizenLoad<List<MobileNoticePreference>> = MobileCitizenLoad(),
    val changingPreference: String? = null,
    val preferenceError: Failure? = null
)

internal class MobileNotificationViewModel(
    private val useCase: MobileNotificationUseCase,
    sessions: MobileSessionManager,
    session: MobileSessionManager.Credentials,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val requests = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private val mutable = MutableStateFlow(MobileNotificationState())
    val state = mutable.asStateFlow()
    private var listJob: Job? = null
    private var announcementJob: Job? = null
    private var countJob: Job? = null

    init {
        viewModelScope.launch {
            sessions.activeCredentials.collect {
                if (it !== session) {
                    requests.cancel()
                    mutable.value = MobileNotificationState()
                }
            }
        }
    }

    fun loadHome() {
        if (state.value.unread == null) refreshUnread()
        if (state.value.announcements.content == null && !state.value.announcements.loading) loadAnnouncements()
    }

    fun refreshInbox() {
        refreshUnread()
        val notices = state.value.notices
        if (notices.content != null || notices.loading) loadNotices()
    }

    fun refreshUnread() {
        if (!useCase.current()) return
        countJob?.cancel()
        countJob = requests.launch {
            val result = useCase.unread()
            if (useCase.current() && result is MobileCitizenResult.Success) mutable.update { it.copy(unread = result.value) }
        }
    }

    fun showUnreadOnly(enabled: Boolean) {
        if (state.value.unreadOnly == enabled) return
        mutable.update { it.copy(unreadOnly = enabled, noticeCursor = null, notices = MobileCitizenLoad()) }
        loadNotices()
    }

    fun loadNotices(append: Boolean = false) {
        val initial = state.value
        if (!useCase.current() || (append && (initial.noticeCursor == null || initial.notices.loading))) return
        listJob?.cancel()
        val cursor = initial.noticeCursor.takeIf { append }
        mutable.update { it.copy(notices = it.notices.copy(loading = true, failure = null)) }
        listJob = requests.launch {
            val result = useCase.list(initial.unreadOnly, cursor)
            if (!useCase.current() || state.value.unreadOnly != initial.unreadOnly) return@launch
            mutable.update { s ->
                when (result) {
                    is MobileCitizenResult.Success -> {
                        val page = result.value
                        val next = page.lastOrNull()?.cursor?.takeIf {
                            page.size == MOBILE_NOTICE_PAGE_SIZE && (cursor == null || it.follows(cursor))
                        }
                        val old = if (append) s.notices.content.orEmpty() else emptyList()
                        s.copy(notices = MobileCitizenLoad((old + page).associateBy(MobileNotice::publicId).values.toList()),
                            noticeCursor = next)
                    }
                    is Failure -> s.copy(notices = s.notices.copy(loading = false, failure = result))
                }
            }
        }
    }

    fun loadDetail(id: String) {
        if (!useCase.current() || state.value.details[id]?.loading == true || id in state.value.marking) return
        mutable.update { it.copy(details = it.details + (id to MobileCitizenLoad(loading = true)), readError = null) }
        requests.launch {
            val result = useCase.detail(id)
            if (useCase.current()) mutable.update { s -> s.copy(details = s.details + (id to result.asLoad())) }
        }
    }

    fun markRead(id: String) {
        val s = state.value
        if (!useCase.current() || id in s.marking || s.details[id]?.content?.let { it.readAt == null } != true) return
        mutable.update { it.copy(marking = it.marking + id, readError = null) }
        requests.launch {
            val result = useCase.markRead(id)
            if (!useCase.current()) return@launch
            mutable.update { current ->
                val detail = current.details[id]?.content
                when (result) {
                    is MobileCitizenResult.Success -> {
                        val retained = current.notices.content?.mapNotNull {
                            when {
                                it.publicId != id -> it
                                current.unreadOnly -> null
                                else -> it.copy(readAt = result.value)
                            }
                        }
                        current.copy(marking = current.marking - id, notices = current.notices.copy(content = retained),
                            details = if (detail == null) current.details
                            else current.details + (id to MobileCitizenLoad(detail.copy(readAt = result.value))))
                    }
                    is Failure -> current.copy(marking = current.marking - id, readError = result)
                }
            }
            if (result is MobileCitizenResult.Success) refreshInbox()
        }
    }

    fun showConfirmed(enabled: Boolean) {
        if (state.value.includeConfirmed == enabled) return
        mutable.update { it.copy(includeConfirmed = enabled, announcementCursor = null, announcements = MobileCitizenLoad()) }
        loadAnnouncements()
    }

    fun loadAnnouncements(append: Boolean = false, reveal: Long? = null) {
        val initial = state.value
        if (!useCase.current() || (append && (initial.announcementCursor == null || initial.announcements.loading))) return
        announcementJob?.cancel()
        val cursor = initial.announcementCursor.takeIf { append }
        mutable.update { it.copy(announcements = it.announcements.copy(loading = true, failure = null)) }
        announcementJob = requests.launch {
            val loaded = linkedMapOf<Long, MobileHighlightedAnnouncement>()
            if (append) initial.announcements.content.orEmpty().associateByTo(loaded, MobileHighlightedAnnouncement::id)
            var next = cursor
            do {
                val previous = next
                val result = useCase.announcements(initial.includeConfirmed, previous)
                if (!useCase.current() || state.value.includeConfirmed != initial.includeConfirmed) return@launch
                when (result) {
                    is MobileCitizenResult.Success -> {
                        val page = result.value
                        page.associateByTo(loaded, MobileHighlightedAnnouncement::id)
                        next = page.lastOrNull()?.cursor?.takeIf {
                            page.size == MOBILE_NOTICE_PAGE_SIZE && (previous == null || it.follows(previous))
                        }
                    }
                    is Failure -> {
                        mutable.update { it.copy(announcements = it.announcements.copy(loading = false, failure = result)) }
                        return@launch
                    }
                }
            } while (reveal != null && reveal !in loaded && next != null)
            mutable.update { it.copy(announcements = MobileCitizenLoad(loaded.values.toList()),
                announcementCursor = next,
                blockedConfirmation = it.blockedConfirmation?.takeUnless { id -> id in loaded }) }
        }
    }

    fun confirm(id: Long, reviewedVersion: Long) {
        val initial = state.value
        val item = initial.announcements.content?.firstOrNull { it.id == id }
        if (!useCase.current() || initial.confirming != null || initial.blockedConfirmation == id ||
            initial.announcements.loading || item == null || !item.requiresConfirmation || item.confirmedAt != null ||
            item.confirmationVersion != reviewedVersion
        ) return
        mutable.update { it.copy(confirming = id, confirmationError = null) }
        requests.launch {
            val result = useCase.confirm(id, reviewedVersion)
            if (!useCase.current()) return@launch
            mutable.update { s ->
                when (result) {
                    is MobileCitizenResult.Success -> s.copy(confirming = null,
                        announcements = s.announcements.copy(content = s.announcements.content?.map {
                            if (it.id == id && it.confirmationVersion == reviewedVersion) it.copy(confirmedAt = result.value) else it
                        }))
                    is Failure -> s.copy(confirming = null, confirmationError = result,
                        blockedConfirmation = id.takeIf { result == Failure.Conflict })
                }
            }
            if (result == Failure.Conflict) loadAnnouncements(reveal = id)
        }
    }

    fun loadPreferences() {
        if (!useCase.current() || state.value.preferences.loading) return
        mutable.update { it.copy(preferences = it.preferences.copy(loading = true, failure = null)) }
        requests.launch {
            val result = useCase.preferences()
            if (useCase.current()) mutable.update { it.copy(preferences = result.asLoad()) }
        }
    }

    fun changePreference(category: String, enabled: Boolean) {
        val current = state.value
        val value = current.preferences.content?.firstOrNull { it.category == category } ?: return
        if (!useCase.current() || current.preferences.loading || current.changingPreference != null ||
            category.equals("SEGURIDAD", true) || value.enabled == enabled
        ) return
        mutable.update { it.copy(changingPreference = category, preferenceError = null) }
        requests.launch {
            val result = useCase.updatePreference(value, enabled)
            if (!useCase.current()) return@launch
            mutable.update { s ->
                when (result) {
                    is MobileCitizenResult.Success -> s.copy(changingPreference = null,
                        preferences = s.preferences.copy(content = s.preferences.content?.map {
                            if (it.category == category) result.value else it
                        }))
                    is Failure -> s.copy(changingPreference = null, preferenceError = result)
                }
            }
            if (result == Failure.Conflict) loadPreferences()
        }
    }

    private fun <T> MobileCitizenResult<T>.asLoad(): MobileCitizenLoad<T> = when (this) {
        is MobileCitizenResult.Success -> MobileCitizenLoad(content = value)
        is Failure -> MobileCitizenLoad(failure = this)
    }
}
