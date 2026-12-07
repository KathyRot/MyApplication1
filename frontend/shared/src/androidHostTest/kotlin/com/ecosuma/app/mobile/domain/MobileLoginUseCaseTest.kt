package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobileAuthApiResult
import com.ecosuma.app.mobile.data.MobileAuthRepository
import com.ecosuma.app.mobile.data.MobileLoginRequestDto
import com.ecosuma.app.mobile.data.MobileLoginResponseDto
import com.ecosuma.app.mobile.data.MobileLoginResult
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.MobileSessionState
import com.ecosuma.app.mobile.data.MobileUserDto
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class MobileLoginUseCaseTest {
    @Test
    fun rejectsInvalidInputWithoutRequest() = runBlocking {
        val login = useCase(manager()) { error("Unexpected request") }
        for (email in listOf("", "  ", "invalid", "user@", "user..name@example.invalid")) {
            assertEquals(failure(MobileLoginResult.Failure.InvalidInput), login(email, "x"))
        }
        assertEquals(failure(MobileLoginResult.Failure.InvalidInput), login(email, ""))
    }

    @Test
    fun trimsEmailAndPreservesOriginalPassword() = runBlocking {
        for (password in listOf(" x ", "  ", "x")) {
            val login = useCase(manager()) { request ->
                assertEquals(email, request.email)
                assertEquals(password, request.password)
                http(401)
            }
            assertEquals(failure(MobileLoginResult.Failure.InvalidCredentials), login(" \t$email\n ", password))
        }
    }

    @Test
    fun opensCitizenSession() = runBlocking {
        val session = manager()
        try {
            val login = useCase(session) { success() }
            assertEquals(MobileLoginOutcome.Authenticated, login(email, "x"))
            assertEquals(42L, (session.state.value as MobileSessionState.Authenticated).user.id)
        } finally {
            session.signOut()
        }
    }

    @Test
    fun preservesRepositoryFailures() = runBlocking {
        val session = manager()
        val failures = mapOf(
            http(401) to MobileLoginResult.Failure.InvalidCredentials,
            MobileAuthApiResult.ConnectionFailure to MobileLoginResult.Failure.ConnectionFailure,
            success(role = "ADMINISTRADOR") to MobileLoginResult.Failure.RoleNotAllowed,
            success(role = "ACOPIO") to MobileLoginResult.Failure.RoleNotAllowed
        )
        for ((response, reason) in failures) {
            assertEquals(failure(reason), useCase(session) { response }(email, "x"))
        }
        assertNull(session.credentialsForRequest())
    }

    @Test
    fun rejectsInvalidAndExpiredJwt() = runBlocking {
        val session = manager()
        for (token in listOf("invalid", jwt(1000))) {
            val login = useCase(session) { success(token = token) }
            assertEquals(failure(MobileLoginResult.Failure.LoginRejected), login(email, "x"))
        }
        assertNull(session.credentialsForRequest())
    }

    @Test
    fun propagatesCancellation() = runBlocking {
        val session = manager()
        val cancellation = CancellationException("test cancellation")
        val login = useCase(session) { throw cancellation }
        assertSame(cancellation, assertFailsWith<CancellationException> { login(email, "x") })
        assertNull(session.credentialsForRequest())
    }

    @Test
    fun cancelledRequestCannotOpenSessionEvenIfTransportReturnsSuccess() = runBlocking {
        val session = manager()
        val waiting = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val login = useCase(session) {
            withContext(NonCancellable) {
                waiting.complete(Unit)
                release.await()
            }
            success()
        }
        val pending = async { login(email, "x") }
        waiting.await()
        pending.cancel()
        release.complete(Unit)
        assertFailsWith<CancellationException> { pending.await() }
        assertNull(session.credentialsForRequest())
    }

    @Test
    fun lateSuccessCannotReplaceNewerSessionAcrossUseCaseInstances() = runBlocking {
        val session = manager()
        val waiting = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val older = useCase(session) {
            waiting.complete(Unit)
            release.await()
            success(id = 41L)
        }
        val newer = useCase(session) { success() }
        val pending = async { older(email, "x") }
        waiting.await()
        try {
            assertEquals(MobileLoginOutcome.Authenticated, newer(email, "x"))
            release.complete(Unit)
            assertEquals(MobileLoginOutcome.Superseded, pending.await())
            assertEquals(42L, (session.state.value as MobileSessionState.Authenticated).user.id)
        } finally {
            release.complete(Unit)
            session.signOut()
        }
    }

    @Test
    fun signOutDiscardsAnInFlightLogin() = runBlocking {
        val session = manager()
        val waiting = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val login = useCase(session) {
            waiting.complete(Unit)
            release.await()
            success()
        }
        val pending = async { login(email, "x") }
        waiting.await()
        session.signOut()
        release.complete(Unit)
        assertEquals(MobileLoginOutcome.Superseded, pending.await())
        assertNull(session.credentialsForRequest())
    }

    private fun CoroutineScope.manager() = MobileSessionManager(this) { 1_000_000L }

    private fun useCase(
        session: MobileSessionManager,
        request: suspend (MobileLoginRequestDto) -> MobileAuthApiResult
    ) = MobileLoginUseCase(MobileAuthRepository(request), session)

    private fun http(status: Int) = MobileAuthApiResult.Http(status, MobileAuthApiResult.Body.Empty)

    private fun success(
        id: Long = 42L,
        role: String = "CIUDADANO",
        token: String = jwt(4600)
    ) = MobileAuthApiResult.Http(
        200,
        MobileAuthApiResult.Body.Decoded(
            MobileLoginResponseDto(true, "Test", token, MobileUserDto(id, "Test User", email, role, "Test", "User"))
        )
    )

    private fun jwt(expiration: Int): String {
        val claims = """{"exp":$expiration}""".encodeToByteArray()
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(claims)
        return "header.$payload.signature"
    }

    private fun failure(reason: MobileLoginResult.Failure) = MobileLoginOutcome.Failure(reason)

    private val email = "Test+tag@example.invalid"
}
