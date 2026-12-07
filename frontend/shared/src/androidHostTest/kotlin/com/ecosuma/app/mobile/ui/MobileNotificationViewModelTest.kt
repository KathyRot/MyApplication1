package com.ecosuma.app.mobile.ui

import com.ecosuma.app.mobile.data.MobileLoginResult
import com.ecosuma.app.mobile.data.MobileNoticeTransport
import com.ecosuma.app.mobile.data.MobileNotificationApi
import com.ecosuma.app.mobile.data.MobileNotificationRepository
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.NOTICE_DATE
import com.ecosuma.app.mobile.data.NOTICE_ID
import com.ecosuma.app.mobile.data.announcementBody
import com.ecosuma.app.mobile.data.citizenForNotices
import com.ecosuma.app.mobile.data.ecoTestJwt
import com.ecosuma.app.mobile.data.noticeBody
import com.ecosuma.app.mobile.domain.MobileNotificationUseCase
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobileNotificationViewModelTest {
    @Test
    fun deduplicatesPagesAndUpdatesReadTimeAndAuthoritativeCount(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            val session = assertNotNull(sessions.credentialsForRequest())
            var writes = 0
            var unread = 124
            val batched = (1L..20L).reversed().map { idx ->
                noticeBody(idx, "b84c41fd-6af0-4427-8291-${idx.toString().padStart(12, '0')}")
            }
            val api = MobileNotificationApi(MobileNoticeTransport({
                val path = it.url.build().toString().substringBefore('?')
                MobileNoticeTransport.Reply(200, when {
                    path.endsWith("no-leidas") -> """{"noLeidas":$unread}"""
                    path.endsWith("leida") -> {
                        writes++
                        unread = 73
                        """{"fechaLectura":"$NOTICE_DATE"}"""
                    }
                    path.endsWith(NOTICE_ID) -> noticeBody()
                    it.url.parameters["antesDeId"] != null -> "[${batched.last()},${noticeBody()}]"
                    else -> batched.joinToString(",", "[", "]")
                })
            }))
            val model = MobileNotificationViewModel(MobileNotificationUseCase(MobileNotificationRepository(api, sessions), session),
                sessions, session, scope)
            model.loadNotices()
            model.loadNotices(append = true)
            assertEquals(21, model.state.value.notices.content?.size)
            assertNull(model.state.value.noticeCursor)
            model.loadDetail(NOTICE_ID)
            model.markRead(NOTICE_ID)
            model.markRead(NOTICE_ID)
            assertEquals(1, writes)
            assertEquals(73L, model.state.value.unread)
            assertEquals(NOTICE_DATE, model.state.value.details[NOTICE_ID]?.content?.readAt)
            sessions.signOut()
            assertNull(model.state.value.unread)
            assertNull(model.state.value.notices.content)
            assertTrue(model.state.value.details.isEmpty())
        } finally { scope.cancel() }
    }

    @Test
    fun confirmationConflictReloadsLaterPageAndRequiresAnotherExplicitAction(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            val session = assertNotNull(sessions.credentialsForRequest())
            var version = 2L
            val submitted = mutableListOf<String>()
            val firstPage = (9..28).reversed().joinToString(",", "[", "]") { id ->
                announcementBody().replace("\"idAnuncio\":8", "\"idAnuncio\":$id")
            }
            val api = MobileNotificationApi(MobileNoticeTransport({
                if (it.method == HttpMethod.Put) {
                    submitted += Json.parseToJsonElement(it.body as String).jsonObject.getValue("versionConfirmacion").jsonPrimitive.content
                    if (version == 2L) {
                        version = 3L
                        MobileNoticeTransport.Reply(409)
                    } else MobileNoticeTransport.Reply(200, """{"fechaConfirmacion":"$NOTICE_DATE"}""")
                } else {
                    val cursor = it.url.parameters["antesDeId"]
                    MobileNoticeTransport.Reply(200, if (cursor == null) firstPage else {
                        assertEquals("9", cursor)
                        assertEquals("5", it.url.parameters["antesDePrioridad"])
                        assertEquals(NOTICE_DATE, it.url.parameters["antesDeInicio"])
                        "[${announcementBody(version)}]"
                    })
                }
            }))
            val model = MobileNotificationViewModel(MobileNotificationUseCase(MobileNotificationRepository(api, sessions), session),
                sessions, session, scope)
            model.loadAnnouncements()
            model.loadAnnouncements(append = true)
            assertEquals(2L, model.state.value.announcements.content?.single { it.id == 8L }?.confirmationVersion)
            model.confirm(8, 2)
            assertEquals(listOf("2"), submitted)
            assertEquals(3L, model.state.value.announcements.content?.single { it.id == 8L }?.confirmationVersion)
            model.confirm(8, 2)
            assertEquals(listOf("2"), submitted)
            model.confirm(8, 3)
            assertEquals(listOf("2", "3"), submitted)
            assertEquals(NOTICE_DATE, model.state.value.announcements.content?.single { it.id == 8L }?.confirmedAt)
        } finally { scope.cancel() }
    }
}
