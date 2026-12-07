package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.MobilePushEvents
import com.ecosuma.app.mobile.domain.MobileNotice
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Collections
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MobileDeviceCoordinatorTest {
    @Test
    fun unlinksTheBindingReturnedByAnInFlightRegistrationOnSignOut(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val dir = createTempDirectory("ecosuma-devices-logout").toFile()
        try {
            val storage = hostInstallationStore(dir.resolve("installation")) { SecretKeySpec(ByteArray(32), "AES") }
            val sessions = MobileSessionManager(scope) { 100L }
            val registering = CompletableDeferred<Unit>()
            val registered = CompletableDeferred<MobileNoticeTransport.Reply>()
            val unlinkedVersion = CompletableDeferred<String>()
            val repo = MobileNotificationRepository(MobileNotificationApi(MobileNoticeTransport({ request ->
                val path = request.url.build().toString().substringBefore('?')
                if (path.endsWith("/api/dispositivos")) {
                    registering.complete(Unit)
                    registered.await()
                } else {
                    assertTrue(path.endsWith("/api/dispositivos/8/desvincular"))
                    assertEquals("Bearer ${ecoTestJwt()}", request.headers[HttpHeaders.Authorization])
                    val body = Json.parseToJsonElement(request.body as String).jsonObject
                    unlinkedVersion.complete(body.getValue("versionVinculacion").jsonPrimitive.content)
                    MobileNoticeTransport.Reply(204)
                }
            })), sessions)
            val devices = MobileDeviceCoordinator(
                AndroidServicesDouble(token = "fcm-test"), storage, repo, sessions, scope, { true },
                object : MobilePushPublisher {
                    override fun post(notice: MobileNotice) = false
                    override fun clear() = Unit
                }
            )
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            withTimeout(5_000) { registering.await() }
            devices.signOut(assertNotNull(sessions.credentialsForRequest()))
            assertNull(sessions.credentialsForRequest())
            registered.complete(MobileNoticeTransport.Reply(200, """{"idDispositivo":8,"versionVinculacion":4}"""))
            assertEquals("4", withTimeout(5_000) { unlinkedVersion.await() })
            withTimeout(5_000) { while (storage.load().binding != null) delay(10) }
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test
    fun deduplicatesAuthorizedPushAndSignsOutEvenWhenUnlinkIsOffline(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val dir = createTempDirectory("ecosuma-devices").toFile()
        try {
            val storage = hostInstallationStore(dir.resolve("installation")) { SecretKeySpec(ByteArray(32), "AES") }
            val sessions = MobileSessionManager(scope) { 100L }
            val apiCalls = Collections.synchronizedList(mutableListOf<String>())
            val published = Collections.synchronizedList(mutableListOf<String>())
            val services = AndroidServicesDouble(token = "fcm-test")
            val repo = MobileNotificationRepository(MobileNotificationApi(MobileNoticeTransport({
                val path = it.url.build().toString().substringBefore('?')
                apiCalls.add(path)
                when {
                    path.endsWith("/api/dispositivos") ->
                        MobileNoticeTransport.Reply(200, """{"idDispositivo":8,"versionVinculacion":3}""")
                    path.endsWith("/desvincular") -> {
                        assertEquals("Bearer ${ecoTestJwt()}", it.headers[HttpHeaders.Authorization])
                        throw IOException("offline")
                    }
                    path.endsWith(NOTICE_ID) -> if (it.headers[HttpHeaders.Authorization] == "Bearer ${ecoTestJwt()}") {
                        MobileNoticeTransport.Reply(200, noticeBody())
                    } else MobileNoticeTransport.Reply(404)
                    else -> MobileNoticeTransport.Reply(404)
                }
            })), sessions)
            val devices = MobileDeviceCoordinator(services, storage, repo, sessions, scope, { true }, object : MobilePushPublisher {
                override fun post(notice: MobileNotice): Boolean = published.add(notice.publicId)
                override fun clear() { published.clear() }
            })
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            val session = assertNotNull(sessions.credentialsForRequest())
            withTimeout(5_000) { while (storage.load().binding == null) delay(10) }
            MobilePushEvents.onDelivery(NOTICE_ID)
            withTimeout(5_000) { while (published.isEmpty()) delay(10) }
            MobilePushEvents.onDelivery(NOTICE_ID)
            assertEquals(listOf(NOTICE_ID), published.toList())
            devices.signOut(session)
            assertNull(sessions.credentialsForRequest())
            withTimeout(5_000) { while (apiCalls.none { it.endsWith("/desvincular") }) delay(10) }
            assertEquals(3L, storage.load().binding?.version)
            assertEquals(emptyList(), published.toList())
            MobilePushEvents.onDelivery(NOTICE_ID)
            assertEquals(1, apiCalls.count { it.endsWith(NOTICE_ID) })
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(88), ecoTestJwt(88)))
            withTimeout(5_000) { while (devices.status.value == null) delay(10) }
            assertEquals(1, apiCalls.count { it.endsWith("/api/dispositivos") })
            MobilePushEvents.onOpen(NOTICE_ID)
            withTimeout(5_000) { while (apiCalls.count { it.endsWith(NOTICE_ID) } < 2) delay(10) }
            assertNull(devices.open.value)
            assertFalse(services.cleared == 0)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }
}
