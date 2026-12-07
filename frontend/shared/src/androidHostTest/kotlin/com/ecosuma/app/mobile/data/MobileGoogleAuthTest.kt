package com.ecosuma.app.mobile.data

import android.content.Context
import com.ecosuma.app.mobile.MobileAndroidServices
import com.ecosuma.app.mobile.MobileGoogleCredential
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileUser
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

internal const val NOTICE_DATE = "2026-12-07T10:00:00Z"
internal const val NOTICE_ID = "b84c41fd-6af0-4427-8291-12ab1e120001"

internal fun citizenForNotices(id: Long = 77) = MobileUser(id, "Persona de prueba", "test@example.invalid",
    "CIUDADANO", "Persona", "Prueba")

internal fun ecoTestJwt(id: Long = 77, role: String = "CIUDADANO"): String {
    val code = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
    val header = code.encode("""{"alg":"HS256"}""".encodeToByteArray())
    val payload = code.encode("""{"iss":"ecosuma-api","aud":["ecosuma-mobile"],"sub":"$id","role":"$role","client":"MOBILE","version_token":3,"exp":3600}""".encodeToByteArray())
    return "$header.$payload.${code.encode(ByteArray(32))}"
}

internal fun googleResponse(id: Long = 77, role: String = "CIUDADANO"): String = """
    {"success":true,"message":"Aceptado","token":"${ecoTestJwt(id, role)}","user":{
    "id":$id,"fullName":"Persona Prueba","email":"test@example.invalid","role":"$role","nombre":"Persona","apellido":"Prueba"}}
""".trimIndent()

internal class AndroidServicesDouble(
    var token: String? = null,
    override val googleAvailable: Boolean = true,
    override val messagingAvailable: Boolean = true
) : MobileAndroidServices {
    var cleared = 0
    override suspend fun authenticateGoogle(context: Context) = MobileGoogleCredential.Unavailable
    override suspend fun clearGoogle() { cleared++ }
    override suspend fun messagingToken() = token
}

class MobileGoogleAuthTest {
    @Test
    fun sendsOnlyFirebaseTokenAndMatchesKtorEndpointsAndStatus(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            val requests = mutableListOf<Triple<String, String?, String>>()
            var status = 200
            val api = MobileGoogleApi(MobileNoticeTransport({
                assertEquals(HttpMethod.Post, it.method)
                requests += Triple(it.url.build().toString().substringAfter("/api/"),
                    it.headers[HttpHeaders.Authorization], it.body as String)
                MobileNoticeTransport.Reply(status, googleResponse())
            }))
            val services = AndroidServicesDouble()
            val flow = MobileGoogleUseCase(services, api, sessions)
            val token = MobileGoogleCredential.FirebaseIdToken("firebase-credential-for-test")
            assertEquals(MobileGoogleOutcome.Done, flow.run(MobileGoogleOperation.Login) { token })
            assertEquals(ecoTestJwt(), sessions.credentialsForRequest()?.token)
            val loginData = Json.parseToJsonElement(requests[0].third).jsonObject
            assertEquals(setOf("idToken"), loginData.keys)
            assertEquals("firebase-credential-for-test", loginData.getValue("idToken").jsonPrimitive.content)
            assertEquals("auth/google/login", requests[0].first)

            sessions.signOut()
            status = 201
            assertEquals(MobileGoogleOutcome.Done, flow.run(MobileGoogleOperation.Register(" Nombre ", "Apellido")) { token })
            val registration = requests[1]
            assertEquals("auth/google/registro", registration.first)
            assertNull(registration.second)
            assertEquals(setOf("idToken", "nombre", "apellido"), Json.parseToJsonElement(registration.third).jsonObject.keys)

            status = 200
            val previous = assertNotNull(sessions.credentialsForRequest())
            assertEquals(MobileGoogleOutcome.Done, flow.run(MobileGoogleOperation.Link(previous, " actual ")) { token })
            assertEquals("auth/google/vincular", requests[2].first)
            assertEquals("Bearer ${previous.token}", requests[2].second)
            assertEquals(" actual ", Json.parseToJsonElement(requests[2].third).jsonObject.getValue("passwordActual").jsonPrimitive.content)
            assertTrue(previous !== sessions.credentialsForRequest())
        } finally { scope.cancel() }
    }

    @Test
    fun canceledProviderAndSupersededSessionNeverReachKtor(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            var calls = 0
            val api = MobileGoogleApi(MobileNoticeTransport({ calls++; MobileNoticeTransport.Reply(200, googleResponse()) }))
            val model = MobileGoogleUseCase(AndroidServicesDouble(), api, sessions)
            assertEquals(MobileGoogleOutcome.Canceled, model.run(MobileGoogleOperation.Login) { MobileGoogleCredential.Canceled })
            assertEquals(MobileGoogleOutcome.Canceled, model.run(MobileGoogleOperation.Login) {
                sessions.signOut()
                MobileGoogleCredential.FirebaseIdToken("firebase")
            })
            assertEquals(0, calls)
            assertNull(sessions.credentialsForRequest())
        } finally { scope.cancel() }
    }

    @Test
    fun supersededAttemptCannotExchangeItsLateFirebaseCredential(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var calls = 0
            val api = MobileGoogleApi(MobileNoticeTransport({
                calls++
                MobileNoticeTransport.Reply(200, googleResponse())
            }))
            val flow = MobileGoogleUseCase(AndroidServicesDouble(), api, sessions)
            val first = async {
                flow.run(MobileGoogleOperation.Login) {
                    started.complete(Unit)
                    release.await()
                    MobileGoogleCredential.FirebaseIdToken("late-firebase-credential")
                }
            }
            started.await()
            assertEquals(MobileGoogleOutcome.Done, flow.run(MobileGoogleOperation.Login) {
                MobileGoogleCredential.FirebaseIdToken("current-firebase-credential")
            })
            release.complete(Unit)
            assertEquals(MobileGoogleOutcome.Canceled, first.await())
            assertEquals(1, calls)
        } finally { scope.cancel() }
    }

    @Test
    fun rejectsWrongRolesAndLinkedIdentityAndKeepsOriginalSession(): Unit = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val sessions = MobileSessionManager(scope) { 100L }
            var result = MobileNoticeTransport.Reply(200, googleResponse(role = "ACOPIO"))
            val api = MobileGoogleApi(MobileNoticeTransport({ result }))
            val flow = MobileGoogleUseCase(AndroidServicesDouble(), api, sessions)
            val credential = MobileGoogleCredential.FirebaseIdToken("firebase")
            assertIs<MobileGoogleOutcome.Error>(flow.run(MobileGoogleOperation.Login) { credential })
            assertNull(sessions.credentialsForRequest())
            assertFalse(validGoogleExchange(ecoTestJwt(99), citizenForNotices()))
            result = MobileNoticeTransport.Reply(503)
            assertEquals(Failure.Server, assertIs<MobileGoogleOutcome.Error>(flow.run(MobileGoogleOperation.Login) { credential }).failure)

            sessions.startSession(MobileLoginResult.Success(citizenForNotices(), ecoTestJwt()))
            val previous = assertNotNull(sessions.credentialsForRequest())
            result = MobileNoticeTransport.Reply(200, googleResponse(88))
            assertIs<MobileGoogleOutcome.Error>(flow.run(MobileGoogleOperation.Link(previous, "contraseña de prueba")) { credential })
            assertTrue(previous === sessions.credentialsForRequest())
        } finally { scope.cancel() }
    }
}
