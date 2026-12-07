package com.ecosuma.app.mobile.navigation

import com.ecosuma.app.mobile.data.MobileAuthApiResult
import com.ecosuma.app.mobile.data.MobileAuthRepository
import com.ecosuma.app.mobile.data.MobileLoginResponseDto
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.MobileSessionState
import com.ecosuma.app.mobile.data.MobileUserDto
import com.ecosuma.app.mobile.data.toDomain
import com.ecosuma.app.mobile.domain.MobileLoginOutcome
import com.ecosuma.app.mobile.domain.MobileLoginUseCase
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class MobileNavigationTest {
    @Test
    fun newSessionHasNoProtectedDestination() = runBlocking {
        val session = MobileSessionManager(this) { 1_000_000L }

        assertEquals(MobileSessionState.SignedOut, session.state.value)
        assertNull(session.state.value.citizenOrNull())
    }

    @Test
    fun successfulCitizenLoginSelectsHomeAndSignOutReturnsToLogin() = runBlocking {
        val session = MobileSessionManager(this) { 1_000_000L }
        val login = MobileLoginUseCase(MobileAuthRepository { response(citizen) }, session)

        try {
            assertEquals(MobileLoginOutcome.Authenticated, login(citizen.email, "test"))
            assertEquals(citizen.toDomain(), session.state.value.citizenOrNull())
        } finally {
            session.signOut()
        }
        assertNull(session.state.value.citizenOrNull())
        assertNull(session.credentialsForRequest())
    }

    @Test
    fun rejectsNonCitizenRolesAtLoginAndNavigation() = runBlocking {
        val session = MobileSessionManager(this) { 1_000_000L }
        for (role in listOf("ADMINISTRADOR", "ACOPIO", "DESCONOCIDO")) {
            val user = citizen.copy(role = role)
            val login = MobileLoginUseCase(MobileAuthRepository { response(user) }, session)

            assertIs<MobileLoginOutcome.Failure>(login(user.email, "test"))
            assertNull(session.state.value.citizenOrNull())
            assertNull(MobileSessionState.Authenticated(user.toDomain()).citizenOrNull())
        }
    }

    @Test
    fun expirationRecheckReturnsToLoginBeforeTimerRuns() = runBlocking {
        var now = 1_000_000L
        val session = MobileSessionManager(this) { now }
        val login = MobileLoginUseCase(MobileAuthRepository { response(citizen) }, session)

        try {
            assertEquals(MobileLoginOutcome.Authenticated, login(citizen.email, "test"))
            assertEquals(citizen.toDomain(), session.state.value.citizenOrNull())

            now = 4_600_000L
            // Same check that runs when the Activity resumes.
            assertNull(session.credentialsForRequest())
            assertEquals(MobileSessionState.SignedOut, session.state.value)
            assertNull(session.state.value.citizenOrNull())
        } finally {
            session.signOut()
        }
    }

    @Test
    fun signOutPreventsALateResponseFromSelectingHome() = runBlocking {
        val session = MobileSessionManager(this) { 1_000_000L }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val login = MobileLoginUseCase(
            MobileAuthRepository {
                started.complete(Unit)
                release.await()
                response(citizen)
            },
            session
        )
        val pending = async { login(citizen.email, "test") }
        started.await()
        session.signOut()
        release.complete(Unit)

        assertEquals(MobileLoginOutcome.Superseded, pending.await())
        assertNull(session.state.value.citizenOrNull())
    }

    private fun response(user: MobileUserDto): MobileAuthApiResult {
        val claims = """{"exp":4600}""".encodeToByteArray()
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(claims)
        return MobileAuthApiResult.Http(
            200,
            MobileAuthApiResult.Body.Decoded(
                MobileLoginResponseDto(true, "Test", "header.$payload.signature", user)
            )
        )
    }

    private val citizen = MobileUserDto(
        id = 1L,
        fullName = "Test User",
        email = "test@example.invalid",
        role = "CIUDADANO",
        nombre = "Test",
        apellido = "User"
    )
}
