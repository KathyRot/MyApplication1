package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure

import com.ecosuma.app.mobile.domain.AnnouncementCursor
import com.ecosuma.app.mobile.domain.MobileNotice
import com.ecosuma.app.mobile.domain.NoticeCursor
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.destination
import io.ktor.http.HttpMethod
import java.io.IOException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun noticeBody(id: Long = 6, publicId: String = NOTICE_ID, type: String = "CANJE_REALIZADO") = """
    {"idNotificacion":$id,"idPublico":"$publicId","tipo":"$type","titulo":"Aviso de prueba","mensaje":"Detalle",
    "moduloDestino":"beneficios","idReferencia":8,"fechaCreacion":"$NOTICE_DATE","fechaLectura":null}
""".trimIndent()

internal fun announcementBody(version: Long = 2) = """
    {"idAnuncio":8,"titulo":"Aviso de prueba","mensaje":"Detalle","ubicacion":null,"cancelado":false,
    "prioridad":5,"fechaInicio":"$NOTICE_DATE","fechaFin":null,"requiereConfirmacion":true,
    "versionConfirmacion":$version,"fechaConfirmacion":null}
""".trimIndent()

internal fun hostInstallationStore(file: File, key: () -> SecretKey) =
    MobileInstallationStore(file, key) { temporary, destination ->
        Files.move(temporary.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

class MobileNoticeContractTest {
    @Test
    fun usesFullCursorsServerCountAndEmptyReadRequest(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            val session = assertNotNull(sessions.credentialsForRequest())
            val calls = mutableListOf<io.ktor.client.request.HttpRequestBuilder>()
            val api = MobileNotificationApi(MobileNoticeTransport({
                calls += it
                val path = it.url.build().toString().substringBefore('?')
                MobileNoticeTransport.Reply(200, when {
                    path.endsWith("/no-leidas") -> """{"noLeidas":51}"""
                    path.endsWith("/leida") -> """{"fechaLectura":"$NOTICE_DATE"}"""
                    path.endsWith("/confirmacion") -> """{"fechaConfirmacion":"$NOTICE_DATE"}"""
                    path.endsWith("anuncios-destacados") -> "[${announcementBody()}]"
                    else -> "[${noticeBody()}]"
                })
            }))
            val repo = MobileNotificationRepository(api, sessions)
            assertIs<MobileCitizenResult.Success<*>>(repo.list(session, true, NoticeCursor(NOTICE_DATE, 9)))
            assertEquals("20", calls[0].url.parameters["limite"])
            assertEquals("true", calls[0].url.parameters["soloNoLeidas"])
            assertEquals(NOTICE_DATE, calls[0].url.parameters["antesDeFecha"])
            assertEquals("9", calls[0].url.parameters["antesDeId"])
            assertEquals(51L, assertIs<MobileCitizenResult.Success<Long>>(repo.unread(session)).value)
            assertEquals(NOTICE_DATE, assertIs<MobileCitizenResult.Success<String>>(repo.markRead(session, NOTICE_ID)).value)
            assertEquals(HttpMethod.Put, calls[2].method)
            assertNull(calls[2].body as? String)

            repo.announcements(session, true, AnnouncementCursor(5, NOTICE_DATE, 9))
            assertEquals("5", calls[3].url.parameters["antesDePrioridad"])
            assertEquals(NOTICE_DATE, calls[3].url.parameters["antesDeInicio"])
            assertEquals("9", calls[3].url.parameters["antesDeId"])
            assertEquals("true", calls[3].url.parameters["incluirConfirmados"])
            assertEquals(NOTICE_DATE, assertIs<MobileCitizenResult.Success<String>>(repo.confirm(session, 8, 2)).value)
            assertEquals("2", Json.parseToJsonElement(calls[4].body as String).jsonObject.getValue("versionConfirmacion").jsonPrimitive.content)
        } finally { scope.cancel() }
    }

    @Test
    fun dropsLateResponsesAndRejectsArbitraryOrMismatchedNavigation(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            val first = assertNotNull(sessions.credentialsForRequest())
            val called = CompletableDeferred<Unit>()
            val response = CompletableDeferred<MobileNoticeTransport.Reply>()
            val repo = MobileNotificationRepository(MobileNotificationApi(MobileNoticeTransport({
                called.complete(Unit)
                response.await()
            })), sessions)
            assertEquals(Failure.InvalidRequest, repo.detail(first, "../perfil"))
            val late = async { repo.detail(first, NOTICE_ID) }
            called.await()
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(88), ecoTestJwt(88)))
            response.complete(MobileNoticeTransport.Reply(200, noticeBody()))
            assertEquals(Failure.SessionEnded, late.await())

            val notice = MobileNotice(6, NOTICE_ID, "CANJE_REALIZADO", "Aviso", "Detalle", "beneficios", 8, NOTICE_DATE, null)
            assertEquals(MobileCitizenRoute.Redemption(8), notice.destination())
            assertNull(notice.copy(module = "https://example.invalid").destination())
            assertNull(notice.copy(type = "INVENTADO").destination())
            assertEquals(MobileCitizenRoute.Page.Redemptions, notice.copy(reference = -1).destination())
        } finally { scope.cancel() }
    }

    @Test
    fun persistsSecureInstallationAndOnlyTransfersWithExactExpectedBinding() {
        val dir = createTempDirectory("ecosuma-installation").toFile()
        try {
            val file = dir.resolve("installation")
            fun store() = hostInstallationStore(file) { SecretKeySpec(ByteArray(32) { 3 }, "AES") }
            val first = store().load()
            assertNotNull(noticeUuid(first.id))
            assertEquals(32, Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).decode(first.credential).size)
            assertEquals(first.id, store().load().id)
            assertEquals(first.credential, store().load().credential)
            assertFalse(file.readBytes().decodeToString().contains(first.credential))
            val unboundTransfer = first.request("valid-token", true)
            assertTrue(unboundTransfer.reasignar)
            assertNull(unboundTransfer.idDispositivoEsperado)
            assertNull(unboundTransfer.versionVinculacionEsperada)
            store().save(first.withBinding(MobileStoredBinding(77, 88, 4, "valid-token")))
            val current = store().load()
            assertTrue(current.request("next-token", true).reasignar)
            assertEquals(88L, current.request("next-token", true).idDispositivoEsperado)
            assertEquals(4L, current.request("next-token", true).versionVinculacionEsperada)
            assertFalse(current.request("next-token", false).reasignar)
            assertNull(current.request("next-token", false).idDispositivoEsperado)
            assertTrue(validFcmToken("a".repeat(1024)))
            for (invalid in listOf("", "a b", "a\tb", "é".repeat(513))) assertFalse(validFcmToken(invalid))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun deviceRegistrationRotationAndOfflineUnlinkRetainGeneration(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            val session = assertNotNull(sessions.credentialsForRequest())
            val calls = mutableListOf<io.ktor.client.request.HttpRequestBuilder>()
            var response = MobileNoticeTransport.Reply(200, """{"idDispositivo":4,"versionVinculacion":2}""")
            var offline = false
            val api = MobileNotificationApi(MobileNoticeTransport({
                calls += it
                if (offline) throw IOException("offline")
                response
            }))
            val repo = MobileNotificationRepository(api, sessions)
            val installation = MobileInstallation("18092312-b4af-469e-8014-7e40b8903ef2", "credential")
            assertIs<MobileCitizenResult.Success<*>>(repo.register(session, installation.request("token", false)))
            response = MobileNoticeTransport.Reply(200, """{"idDispositivo":4,"versionVinculacion":3}""")
            assertIs<MobileCitizenResult.Success<*>>(repo.rotate(session, 4, MobileRotateDeviceRequest("credential", 2, "new")))
            assertEquals("2", Json.parseToJsonElement(calls.last().body as String).jsonObject.getValue("versionVinculacion").jsonPrimitive.content)
            offline = true
            assertEquals(Failure.Connection, repo.unlink(session, 4, MobileUnlinkDeviceRequest("credential", 3)))
            assertEquals(3, calls.size)
            assertEquals("3", Json.parseToJsonElement(calls.last().body as String).jsonObject.getValue("versionVinculacion").jsonPrimitive.content)
        } finally { scope.cancel() }
    }
}
