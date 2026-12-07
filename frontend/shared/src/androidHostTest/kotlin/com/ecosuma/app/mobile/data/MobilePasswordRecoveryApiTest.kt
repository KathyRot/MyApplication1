package com.ecosuma.app.mobile.data

import com.ecosuma.app.BASE_URL
import io.ktor.client.plugins.expectSuccess
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

class MobilePasswordRecoveryApiTest {
    @Test
    fun sendsThreeJsonPostsWithoutAuthenticationOrCookies() = runBlocking {
        val payloads = linkedMapOf(
            "/api/auth/forgot-password" to mapOf("email" to JsonPrimitive(email)),
            "/api/auth/verify-code" to mapOf("email" to JsonPrimitive(email), "codigo" to JsonPrimitive("012345")),
            "/api/auth/reset-password" to mapOf(
                "resetToken" to JsonPrimitive(token),
                "nuevaPassword" to JsonPrimitive(" Áb7🌿 "),
                "confirmarPassword" to JsonPrimitive(" Áb7🌿 ")
            )
        )
        val paths = mutableListOf<String>()
        val api = MobilePasswordRecoveryApi(send = { request ->
            val url = request.url.build().toString()
            val path = url.removePrefix(BASE_URL)
            assertEquals("$BASE_URL$path", url)
            assertEquals(HttpMethod.Post, request.method)
            assertEquals(ContentType.Application.Json.toString(), request.headers[HttpHeaders.ContentType])
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[HttpHeaders.Cookie])
            assertFalse(request.expectSuccess)
            assertEquals(JsonObject(payloads.getValue(path)), Json.parseToJsonElement(assertIs<String>(request.body)))
            paths += path
            MobilePasswordRecoveryApi.HttpResponse(
                200, """{"success":true,"message":"test","resetToken":"$token"}"""
            )
        })

        api.requestCode(MobileForgotPasswordRequest(email))
        api.verifyCode(MobileVerifyCodeRequest(email, "012345"))
        api.resetPassword(MobileResetPasswordRequest(token, " Áb7🌿 ", " Áb7🌿 "))
        assertEquals(payloads.keys.toList(), paths)
    }

    @Test
    fun retainsStatusWithMalformedOrMissingBodies() = runBlocking {
        for ((status, body) in listOf(200 to "{", 200 to null, 200 to """{"success":true}""", 503 to "<html>")) {
            val api = MobilePasswordRecoveryApi(send = { MobilePasswordRecoveryApi.HttpResponse(status, body) })
            val result = assertIs<MobileRecoveryApiResult.Http<*>>(
                api.requestCode(MobileForgotPasswordRequest(email))
            )
            assertEquals(status, result.status)
            assertNull(result.body)
        }
    }

    @Test
    fun classifiesTransportFailuresAndSendsOnlyOnce() = runBlocking {
        val failures = listOf(
            UnknownHostException() to MobileRecoveryApiResult.ConnectionFailure,
            IOException() to MobileRecoveryApiResult.ConnectionInterrupted,
            SocketTimeoutException() to MobileRecoveryApiResult.Timeout
        )
        for ((exception, expected) in failures) {
            var attempts = 0
            val api = MobilePasswordRecoveryApi(send = { attempts++
                throw exception })
            assertEquals<MobileRecoveryApiResult<*>>(expected, api.verifyCode(MobileVerifyCodeRequest(email, "012345")))
            assertEquals(1, attempts)
        }
    }

    @Test
    fun propagatesCancellationWithoutRetry() = runBlocking {
        val cancellation = CancellationException("test")
        var attempts = 0
        val api = MobilePasswordRecoveryApi(send = { attempts++
            throw cancellation })
        assertSame(cancellation, assertFailsWith<CancellationException> {
            api.resetPassword(MobileResetPasswordRequest(token, "x", "x"))
        })
        assertEquals(1, attempts)
    }

    @Test
    fun closesOwnedTransport() {
        var closed = false
        val api = MobilePasswordRecoveryApi(
            send = { error("Unexpected request") },
            closeTransport = { closed = true }
        )
        api.close()
        assertEquals(true, closed)
    }

    private val email = "test@example.invalid"
    private val token = "A".repeat(43)
}
