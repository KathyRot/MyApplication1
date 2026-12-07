package com.ecosuma.app.mobile.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

class MobileAuthRepositoryTest {
    @Test
    fun acceptsCitizenAndPreservesLongId() {
        val repository = MobileAuthRepository { request ->
            assertEquals("test@example.invalid", request.email)
            assertEquals("test-password", request.password)
            successfulResponse()
        }
        val result = assertIs<MobileLoginResult.Success>(runBlocking {
            repository.login("test@example.invalid", "test-password")
        })
        assertEquals(3_000_000_000L, result.user.id)
        assertEquals("test-token", result.token)
    }

    @Test
    fun mapsHttpErrorsEvenWithoutAValidBody() {
        val cases = mapOf(
            201 to MobileLoginResult.Failure.UnexpectedHttpStatus(201),
            400 to MobileLoginResult.Failure.InvalidInput,
            401 to MobileLoginResult.Failure.InvalidCredentials,
            403 to MobileLoginResult.Failure.AccessDenied,
            429 to MobileLoginResult.Failure.TooManyRequests,
            500 to MobileLoginResult.Failure.ServerError,
            599 to MobileLoginResult.Failure.ServerError
        )
        for ((status, expected) in cases) {
            assertEquals(expected, login(MobileAuthApiResult.Http(status, MobileAuthApiResult.Body.Empty)))
        }
    }

    @Test
    fun rejectsNonCitizenRolesWithTheRequiredMessage() {
        for (role in listOf("ADMINISTRADOR", "ACOPIO")) {
            val result = assertIs<MobileLoginResult.Failure.RoleNotAllowed>(
                login(successfulResponse(user = citizen.copy(role = role)))
            )
            assertEquals(
                "Esta aplicación está destinada exclusivamente a ciudadanos. " +
                    "Por favor, accede mediante la aplicación web.",
                result.userMessage()
            )
        }
    }

    @Test
    fun distinguishesInvalidSuccessfulResponses() {
        assertEquals(MobileLoginResult.Failure.MissingSessionData, login(successfulResponse(user = null)))
        for (token in listOf(null, "", " ")) {
            assertEquals(MobileLoginResult.Failure.MissingSessionData, login(successfulResponse(token = token)))
        }
        assertEquals(MobileLoginResult.Failure.LoginRejected, login(successfulResponse(success = false)))
        assertEquals(
            MobileLoginResult.Failure.EmptyResponse,
            login(MobileAuthApiResult.Http(200, MobileAuthApiResult.Body.Empty))
        )
        assertEquals(
            MobileLoginResult.Failure.IncompatibleResponse,
            login(MobileAuthApiResult.Http(200, MobileAuthApiResult.Body.Incompatible))
        )
    }

    @Test
    fun distinguishesConnectionFailureAndTimeout() {
        assertEquals(MobileLoginResult.Failure.ConnectionFailure, login(MobileAuthApiResult.ConnectionFailure))
        assertEquals(MobileLoginResult.Failure.Timeout, login(MobileAuthApiResult.Timeout))
    }

    @Test
    fun propagatesCancellation() {
        val cancellation = CancellationException("test cancellation")
        val repository = MobileAuthRepository { throw cancellation }
        val thrown = runBlocking {
            assertFailsWith<CancellationException> {
                repository.login("test@example.invalid", "test-password")
            }
        }
        assertSame(cancellation, thrown)
    }

    private fun login(result: MobileAuthApiResult): MobileLoginResult = runBlocking {
        MobileAuthRepository { result }.login("test@example.invalid", "test-password")
    }

    private fun successfulResponse(
        success: Boolean = true,
        token: String? = "test-token",
        user: MobileUserDto? = citizen
    ) = MobileAuthApiResult.Http(
        statusCode = 200,
        body = MobileAuthApiResult.Body.Decoded(MobileLoginResponseDto(success, "test", token, user))
    )

    private val citizen = MobileUserDto(
        id = 3_000_000_000L,
        fullName = "Test User",
        email = "test@example.invalid",
        role = "CIUDADANO",
        nombre = "Test",
        apellido = "User"
    )
}
