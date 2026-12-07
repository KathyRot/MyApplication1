package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileUser
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MobileSessionManagerTest {
    @Test
    fun startsAndClearsACitizenSession() = runBlocking {
        val manager = manager()
        val token = jwt("""{"exp":4600}""")
        assertEquals(MobileSessionState.SignedOut, manager.state.value)
        assertTrue(manager.startSession(login(token)))
        assertEquals(MobileSessionState.Authenticated(citizen), manager.state.value)
        assertEquals(token, manager.credentialsForRequest()?.token)

        manager.signOut()
        assertEquals(MobileSessionState.SignedOut, manager.state.value)
        assertNull(manager.credentialsForRequest())
    }

    @Test
    fun rejectsOtherRolesAndBlankTokens() = runBlocking {
        val manager = manager()
        val token = jwt("""{"exp":4600}""")
        for (role in listOf("ADMINISTRADOR", "ACOPIO")) {
            assertFalse(manager.startSession(login(token, citizen.copy(role = role))))
        }
        for (blank in listOf("", "  ")) {
            assertFalse(manager.startSession(login(blank)))
        }
        assertNull(manager.credentialsForRequest())
        assertEquals(MobileSessionState.SignedOut, manager.state.value)
    }

    @Test
    fun rejectsExpiredOrUnreadableExpiration() = runBlocking {
        val manager = manager()
        for (claims in listOf(
            """{"exp":1000}""", "{}", """{"exp":null}""", """{"exp":"4600"}""",
            """{"exp":9223372036854775807}""", "invalid json"
        )) {
            assertFalse(manager.startSession(login(jwt(claims))))
        }
        assertFalse(manager.startSession(login("invalid-token")))
        assertNull(manager.credentialsForRequest())
    }

    @Test
    fun clearsAnExpiredTokenBeforeAProtectedRequest() = runBlocking {
        var clock = 1_000_000L
        val manager = MobileSessionManager(this) { clock }
        assertTrue(manager.startSession(login(jwt("""{"exp":4600}"""))))
        clock = 4_600_000L
        assertNull(manager.credentialsForRequest())
        assertEquals(MobileSessionState.SignedOut, manager.state.value)
    }

    @Test
    fun publishesExpirationWithoutAProtectedRequest() = runBlocking {
        val startedAt = System.nanoTime()
        val manager = MobileSessionManager(this) {
            1_000_900L + (System.nanoTime() - startedAt) / 1_000_000
        }
        assertTrue(manager.startSession(login(jwt("""{"exp":1002}"""))))
        val expiration = async {
            manager.state.first { it == MobileSessionState.SignedOut }
        }
        assertEquals(MobileSessionState.SignedOut, withTimeout(5_000) { expiration.await() })
        assertNull(manager.credentialsForRequest())
    }

    @Test
    fun ignoresTheUnauthorizedResponseFromAPreviousSession() = runBlocking {
        val manager = manager()
        val token = jwt("""{"exp":4600}""")
        assertTrue(manager.startSession(login(token)))
        val previousRequest = requireNotNull(manager.credentialsForRequest())

        assertTrue(manager.startSession(login(token)))
        val currentRequest = requireNotNull(manager.credentialsForRequest())
        assertNotSame(previousRequest, currentRequest)
        manager.invalidateIfCurrent(previousRequest)
        assertSame(currentRequest, manager.credentialsForRequest())

        manager.invalidateIfCurrent(currentRequest)
        assertEquals(MobileSessionState.SignedOut, manager.state.value)
        assertNull(manager.credentialsForRequest())
    }

    private fun CoroutineScope.manager() = MobileSessionManager(this) { 1_000_000L }

    private fun login(token: String, user: MobileUser = citizen) =
        MobileLoginResult.Success(user, token)

    private fun jwt(claims: String): String {
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray())
        return "header.$payload.signature"
    }

    private val citizen = MobileUser(
        id = 1L,
        fullName = "Test User",
        email = "test@example.invalid",
        role = "CIUDADANO",
        nombre = "Test",
        apellido = "User"
    )
}
