package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileUser
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

internal sealed interface MobileSessionState {
    data object SignedOut : MobileSessionState
    data class Authenticated(val user: MobileUser) : MobileSessionState
}

internal class MobileSessionManager(
    private val sessionScope: CoroutineScope,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis
) {
    // Each protected request retains the snapshot used to authorize it.
    class Credentials internal constructor(
        val token: String,
        internal val expiresAtMillis: Long,
        val user: MobileUser,
        val deviceBinding: MobileDeviceBindingDto? = null,
        val deviceToken: String? = null
    )

    private val payloadEncoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val lock = Any()
    private val mutableState = MutableStateFlow<MobileSessionState>(MobileSessionState.SignedOut)
    val state: StateFlow<MobileSessionState> = mutableState.asStateFlow()

    private val mutableCredentials = MutableStateFlow<Credentials?>(null)
    internal val activeCredentials = mutableCredentials.asStateFlow()
    private var expirationJob: Job? = null
    private var pendingLogin: LoginAttempt? = null

    class LoginAttempt internal constructor()

    enum class LoginCompletion { FINISHED, INVALID_SESSION, SUPERSEDED }

    fun beginLoginAttempt(): LoginAttempt = synchronized(lock) {
        LoginAttempt().also { pendingLogin = it }
    }

    suspend fun completeLoginAttempt(
        attempt: LoginAttempt,
        login: MobileLoginResult.Success?
    ): LoginCompletion {
        val context = currentCoroutineContext()
        return synchronized(lock) {
            context.ensureActive()
            if (pendingLogin !== attempt) return@synchronized LoginCompletion.SUPERSEDED
            pendingLogin = null
            if (login == null || startSession(login)) LoginCompletion.FINISHED
            else LoginCompletion.INVALID_SESSION
        }
    }

    fun isPendingLogin(attempt: LoginAttempt) = synchronized(lock) { pendingLogin === attempt }

    fun abandonLoginAttempt(attempt: LoginAttempt) {
        synchronized(lock) { if (pendingLogin === attempt) pendingLogin = null }
    }

    fun replaceIfCurrent(session: Credentials, login: MobileLoginResult.Success): Boolean = synchronized(lock) {
        credentialsForRequest() === session && session.user.id == login.user.id && startSession(login)
    }

    fun startSession(login: MobileLoginResult.Success): Boolean {
        if (!login.user.isCiudadano || login.token.isBlank()) return false
        val expiresAtMillis = readExpirationMillis(login.token) ?: return false
        return synchronized(lock) {
            if (expiresAtMillis <= currentTimeMillis()) return@synchronized false

            pendingLogin = null
            expirationJob?.cancel()
            val session = Credentials(login.token, expiresAtMillis, login.user, login.deviceBinding, login.deviceToken)
            mutableCredentials.value = session
            val job = sessionScope.launch(start = CoroutineStart.LAZY) { expireWhenDue(session) }
            expirationJob = job
            mutableState.value = MobileSessionState.Authenticated(login.user)
            job.start()
            true
        }
    }

    fun signOut() {
        synchronized(lock) {
            pendingLogin = null
            clearSession()
        }
    }

    fun credentialsForRequest(): Credentials? = synchronized(lock) {
        val session = mutableCredentials.value ?: return@synchronized null
        if (session.expiresAtMillis <= currentTimeMillis()) {
            clearSession()
            return@synchronized null
        }
        session
    }

    fun isUnexpired(session: Credentials) = session.expiresAtMillis > currentTimeMillis()

    fun invalidateIfCurrent(requestCredentials: Credentials) {
        synchronized(lock) {
            if (mutableCredentials.value === requestCredentials) clearSession()
        }
    }

    private suspend fun expireWhenDue(session: Credentials) {
        while (true) {
            val remainingMillis = synchronized(lock) {
                if (mutableCredentials.value !== session) return
                val remaining = session.expiresAtMillis - currentTimeMillis()
                if (remaining <= 0) {
                    clearSession()
                    return
                }
                remaining
            }
            delay(remainingMillis)
        }
    }

    // Called with lock held.
    private fun clearSession() {
        expirationJob?.cancel()
        expirationJob = null
        mutableCredentials.value = null
        mutableState.value = MobileSessionState.SignedOut
    }

    /**
     * Reads the backend's JWT expiration for local session scheduling.
     * The backend issues 60-minute tokens and verifies their authenticity.
     */
    private fun readExpirationMillis(token: String): Long? {
        val parts = token.split('.', limit = 4)
        if (parts.size != 3 || parts.any { it.isEmpty() }) return null

        val expirationSeconds = try {
            val payload = payloadEncoding.decode(parts[1]).decodeToString()
            val claims = Json.parseToJsonElement(payload) as? JsonObject ?: return null
            val expiration = claims["exp"] as? JsonPrimitive ?: return null
            if (expiration.isString) return null
            expiration.longOrNull ?: return null
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (expirationSeconds <= 0 || expirationSeconds > Long.MAX_VALUE / 1_000) return null
        return expirationSeconds * 1_000
    }
}
