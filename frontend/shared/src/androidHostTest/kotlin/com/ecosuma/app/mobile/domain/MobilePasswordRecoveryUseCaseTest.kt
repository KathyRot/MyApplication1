package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobilePasswordRecoveryApi
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryApi.HttpResponse
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryRepository
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult.Failure
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult.Reason
import io.ktor.client.request.HttpRequestBuilder
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

class MobilePasswordRecoveryUseCaseTest {
    private val email = "Citizen@Example.invalid"
    private val code = "012345"
    private val token = "A".repeat(43)
    private val password = " Éxito7🌿 "
    private val ok = HttpResponse(200, """{"success":true,"message":"test"}""")
    private val verified = HttpResponse(200, """{"success":true,"message":"test","resetToken":"$token"}""")

    @Test
    fun requestsCodeWithNormalizedCasePreservingEmail() = runBlocking {
        val transport = Transport { ok }
        val result = transport.useCase.requestCode(" \t$email\n ")
        assertEquals(MobilePasswordRecoveryResult.CodeRequestAccepted, fromRepository(result))
        val request = transport.calls.single()
        assertEquals("/api/auth/forgot-password", request.path)
        assertEquals(json("email" to email), request.body)
    }

    @Test
    fun rejectsInvalidEmailAndReportsBothVerificationErrorsBeforeTransport() = runBlocking {
        val transport = Transport { error("Unexpected request") }
        val requestError = assertIs<MobilePasswordRecoveryOutcome.ValidationFailure>(
            transport.useCase.requestCode("invalid")
        )
        assertEquals("Ingresa un correo electrónico válido.", requestError.emailError)
        assertNull(requestError.codeError)
        val both = assertIs<MobilePasswordRecoveryOutcome.ValidationFailure>(
            transport.useCase.verifyCode(" ", "０１２３４５")
        )
        assertEquals("Ingresa tu correo electrónico.", both.emailError)
        assertEquals("Ingresa el código de seis dígitos.", both.codeError)
        val onlyCode = assertIs<MobilePasswordRecoveryOutcome.ValidationFailure>(
            transport.useCase.verifyCode(email, "01234")
        )
        assertNull(onlyCode.emailError)
        assertEquals("Ingresa el código de seis dígitos.", onlyCode.codeError)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun verifiesLeadingZeroCodeAndReturnsTheVerifiedToken() = runBlocking {
        val transport = Transport { verified }
        val outcome = transport.useCase.verifyCode(" $email ", code)
        val result = assertIs<MobilePasswordRecoveryResult.CodeVerified>(fromRepository(outcome))
        assertEquals(token, result.resetToken)
        val request = transport.calls.single()
        assertEquals("/api/auth/verify-code", request.path)
        assertEquals(json("email" to email, "codigo" to "012345"), request.body)
    }

    @Test
    fun resetsWithExactIdenticalPasswordsIncludingUnicodeAndWhitespace() = runBlocking {
        val transport = Transport { ok }
        val outcome = transport.useCase.resetPassword(token, password, password)
        assertEquals(MobilePasswordRecoveryResult.PasswordReset, fromRepository(outcome))
        val request = transport.calls.single()
        assertEquals("/api/auth/reset-password", request.path)
        assertEquals(
            json("resetToken" to token, "nuevaPassword" to password, "confirmarPassword" to password),
            request.body
        )
    }

    @Test
    fun rejectsInvalidPasswordAndMismatchedConfirmationBeforeTransport() = runBlocking {
        val transport = Transport { error("Unexpected request") }
        val invalid = assertIs<MobilePasswordRecoveryOutcome.ValidationFailure>(
            transport.useCase.resetPassword(token, "short", "short")
        )
        assertEquals("Usa al menos ocho caracteres, una mayúscula, una minúscula y un número.", invalid.passwordError)
        assertNull(invalid.confirmationError)
        val mismatch = assertIs<MobilePasswordRecoveryOutcome.ValidationFailure>(
            transport.useCase.resetPassword(token, password, password.trimEnd())
        )
        assertNull(mismatch.passwordError)
        assertEquals("Las contraseñas no coinciden.", mismatch.confirmationError)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun delegatesInvalidTokenRejectionToTheRepositoryWithoutSendingARequest() = runBlocking {
        val transport = Transport { error("Unexpected request") }
        val outcome = transport.useCase.resetPassword("invalid-token", password, password)
        assertEquals(Failure(Reason.InvalidData, outcomeUnknown = false), fromRepository(outcome))
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun preservesConfirmedAndUncertainHttpFailuresWithoutRetry() = runBlocking {
        val cases = listOf(
            HttpResponse(400) to Failure(Reason.InvalidData, outcomeUnknown = false),
            HttpResponse(429) to Failure(Reason.RateLimited, outcomeUnknown = false),
            HttpResponse(503) to Failure(Reason.ServiceUnavailable, outcomeUnknown = false),
            HttpResponse(500) to Failure(Reason.ServerError, outcomeUnknown = true),
            HttpResponse(302) to Failure(Reason.UnexpectedHttpStatus, outcomeUnknown = true),
            HttpResponse(200, """{"success":false,"message":"looks successful"}""") to
                Failure(Reason.Rejected, outcomeUnknown = false)
        )
        for ((response, expected) in cases) {
            val transport = Transport { response }
            assertEquals(expected, fromRepository(transport.useCase.requestCode(email)))
            assertEquals(1, transport.calls.size)
        }
    }

    @Test
    fun incompatibleVerificationResponsesDoNotProduceSuccess() = runBlocking {
        for (body in listOf(
            "{",
            """{"success":true,"message":"test"}""",
            """{"success":true,"message":"test","resetToken":null}""",
            """{"success":true,"message":"test","resetToken":"invalid"}"""
        )) {
            val transport = Transport { HttpResponse(200, body) }
            assertEquals(
                Failure(Reason.IncompatibleResponse, outcomeUnknown = true),
                fromRepository(transport.useCase.verifyCode(email, code))
            )
            assertEquals(1, transport.calls.size)
        }
    }

    @Test
    fun preservesConnectionInterruptionAndTimeoutWithoutRetryingAnyOperation() = runBlocking {
        val cases = listOf(
            UnknownHostException() to Failure(Reason.ConnectionFailure, outcomeUnknown = false),
            IOException() to Failure(Reason.ConnectionFailure, outcomeUnknown = true),
            SocketTimeoutException() to Failure(Reason.Timeout, outcomeUnknown = true)
        )
        for ((exception, expected) in cases) {
            for (operation in operations()) {
                val transport = Transport { throw exception }
                assertEquals(expected, fromRepository(operation(transport.useCase)))
                assertEquals(1, transport.calls.size)
            }
        }
    }

    @Test
    fun propagatesTheSameCancellationFromEachOperationWithoutRetry() = runBlocking {
        for (operation in operations()) {
            val cancelled = CancellationException("test cancellation")
            val transport = Transport { throw cancelled }
            assertSame(cancelled, assertFailsWith<CancellationException> { operation(transport.useCase) })
            assertEquals(1, transport.calls.size)
        }
    }

    @Test
    fun cancelledContextNeverInvokesTransport() = runBlocking {
        for (operation in operations()) {
            val transport = Transport { ok }
            var sawCancellation = false
            launch(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                assertFailsWith<CancellationException> { operation(transport.useCase) }
                sawCancellation = true
            }.join()
            assertEquals(true, sawCancellation)
            assertEquals(0, transport.calls.size)
        }
    }

    @Test
    fun aLateSuccessfulTransportResponseDoesNotEscapeCancellation() = runBlocking {
        for (operation in operations()) {
            val started = CompletableDeferred<Unit>()
            val response = CompletableDeferred<HttpResponse>()
            val transport = Transport {
                withContext(NonCancellable) {
                    started.complete(Unit)
                    response.await()
                }
            }
            var returned: MobilePasswordRecoveryOutcome? = null
            var sawCancellation = false
            val pending = launch(start = CoroutineStart.UNDISPATCHED) {
                assertFailsWith<CancellationException> { returned = operation(transport.useCase) }
                sawCancellation = true
            }
            started.await()
            pending.cancel()
            response.complete(verified)
            pending.join()
            assertEquals(true, sawCancellation)
            assertNull(returned)
            assertEquals(1, transport.calls.size)
        }
    }

    @Test
    fun resultRepresentationsDoNotExposeInputsOrVerifiedToken() = runBlocking {
        val transport = Transport { verified }
        val verifiedOutcome = transport.useCase.verifyCode(email, code)
        val verifiedResult = assertIs<MobilePasswordRecoveryResult.CodeVerified>(fromRepository(verifiedOutcome))
        assertEquals(token, verifiedResult.resetToken)
        val resetOutcome = transport.useCase.resetPassword(token, password, password)
        val localError = transport.useCase.resetPassword(token, password, "$password ")
        for (result in listOf(verifiedOutcome, verifiedResult, resetOutcome, localError)) {
            for (secret in listOf(token, code, email, password, password.trim())) {
                assertFalse(result.toString().contains(secret))
            }
        }
        assertEquals(2, transport.calls.size)
    }

    private fun operations(): List<suspend (MobilePasswordRecoveryUseCase) -> MobilePasswordRecoveryOutcome> =
        listOf({ it.requestCode(email) }, { it.verifyCode(email, code) }, { it.resetPassword(token, password, password) })

    private fun fromRepository(outcome: MobilePasswordRecoveryOutcome): MobilePasswordRecoveryResult =
        assertIs<MobilePasswordRecoveryOutcome.RepositoryResult>(outcome).result

    private fun json(vararg fields: Pair<String, String>): JsonObject =
        JsonObject(fields.associate { (key, value) -> key to JsonPrimitive(value) })

    private class Transport(respond: suspend () -> HttpResponse) {
        class Request(val path: String, val body: JsonObject)

        val calls = mutableListOf<Request>()
        private val api = MobilePasswordRecoveryApi(send = { request: HttpRequestBuilder ->
            calls += Request(
                request.url.build().encodedPath,
                assertIs<JsonObject>(Json.parseToJsonElement(assertIs<String>(request.body)))
            )
            respond()
        })
        val useCase = MobilePasswordRecoveryUseCase(MobilePasswordRecoveryRepository(api))
    }
}
