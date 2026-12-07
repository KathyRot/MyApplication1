package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult.Failure
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult.Reason
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

class MobilePasswordRecoveryRepositoryTest {
    @Test
    fun mapsSuccessfulOperationsWithoutUsingServerMessages() = runBlocking {
        val repository = repository(200, successBody)
        assertEquals(MobilePasswordRecoveryResult.CodeRequestAccepted, repository.requestCode(email))
        val verified = assertIs<MobilePasswordRecoveryResult.CodeVerified>(repository.verifyCode(email, "012345"))
        assertEquals(token, verified.resetToken)
        assertEquals(MobilePasswordRecoveryResult.PasswordReset, repository.resetPassword(token, "x", "x"))
    }

    @Test
    fun rejectsSuccessFalseForEveryOperation() = runBlocking {
        val repository = repository(200, """{"success":false,"message":"ok"}""")
        val expected = Failure(Reason.Rejected)
        assertEquals(expected, repository.requestCode(email))
        assertEquals(expected, repository.verifyCode(email, "012345"))
        assertEquals(expected, repository.resetPassword(token, "x", "x"))
    }

    @Test
    fun rejectsAbsentNullOrIncompatibleTokensInSuccessfulVerification() = runBlocking {
        for (field in listOf(
            "",
            ""","resetToken":null""",
            ""","resetToken":123""",
            ""","resetToken":"short"""",
            ""","resetToken":"${"A".repeat(42)}+"""",
            ""","resetToken":"${"A".repeat(42)}B"""",
            ""","resetToken":"$token=""""
        )) {
            val repository = repository(200, """{"success":true,"message":"ok"$field}""")
            assertEquals(
                Failure(Reason.IncompatibleResponse, outcomeUnknown = true),
                repository.verifyCode(email, "012345")
            )
        }
    }

    @Test
    fun mapsHttpStatusesEvenIfErrorBodiesAreIncompatible() = runBlocking {
        val expected = mapOf(
            400 to Failure(Reason.InvalidData),
            429 to Failure(Reason.RateLimited),
            503 to Failure(Reason.ServiceUnavailable),
            500 to Failure(Reason.ServerError, outcomeUnknown = true),
            302 to Failure(Reason.UnexpectedHttpStatus, outcomeUnknown = true),
            204 to Failure(Reason.UnexpectedHttpStatus, outcomeUnknown = true)
        )
        for ((status, failure) in expected) {
            assertEquals(failure, repository(status, "invalid JSON").resetPassword(token, "x", "x"))
        }
        assertEquals(
            Failure(Reason.IncompatibleResponse, outcomeUnknown = true),
            repository(200, "<html>").requestCode(email)
        )
    }

    @Test
    fun distinguishesConnectionFailureFromAnUnknownOutcomeWithoutRetrying() = runBlocking {
        val failures = listOf(
            UnknownHostException() to Failure(Reason.ConnectionFailure),
            IOException() to Failure(Reason.ConnectionFailure, outcomeUnknown = true),
            SocketTimeoutException() to Failure(Reason.Timeout, outcomeUnknown = true)
        )
        for ((exception, expected) in failures) {
            var attempts = 0
            val repository = MobilePasswordRecoveryRepository(MobilePasswordRecoveryApi(send = {
                attempts++
                throw exception
            }))
            assertEquals(expected, repository.verifyCode(email, "012345"))
            assertEquals(expected, repository.resetPassword(token, "x", "x"))
            assertEquals(2, attempts)
        }
    }

    @Test
    fun propagatesCancellation() = runBlocking {
        val cancelled = CancellationException("test")
        val repository = MobilePasswordRecoveryRepository(MobilePasswordRecoveryApi(send = { throw cancelled }))
        assertSame(cancelled, assertFailsWith<CancellationException> {
            repository.verifyCode(email, "012345")
        })
    }

    @Test
    fun rejectsInvalidEmailCodeAndOutgoingTokenBeforeTransport() = runBlocking {
        val repository = MobilePasswordRecoveryRepository(MobilePasswordRecoveryApi(send = {
            error("Unexpected request")
        }))
        val invalid = Failure(Reason.InvalidData)
        assertEquals(invalid, repository.requestCode("not an email"))
        assertEquals(invalid, repository.requestCode("${"x".repeat(151)}@$email"))
        assertEquals(invalid, repository.verifyCode(email, "12345"))
        assertEquals(invalid, repository.verifyCode(email, "０１２３４５"))
        assertEquals(invalid, repository.resetPassword("invalid", "x", "x"))
    }

    private fun repository(status: Int, body: String?) =
        MobilePasswordRecoveryRepository(MobilePasswordRecoveryApi(send = {
            MobilePasswordRecoveryApi.HttpResponse(status, body)
        }))

    private val email = "test@example.invalid"
    private val token = "A".repeat(43)
    private val successBody = """{"success":true,"message":"test","resetToken":"$token"}"""
}
