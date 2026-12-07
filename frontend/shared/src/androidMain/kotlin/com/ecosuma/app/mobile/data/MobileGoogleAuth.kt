package com.ecosuma.app.mobile.data

import android.content.Context
import com.ecosuma.app.mobile.MobileAndroidServices
import com.ecosuma.app.mobile.MobileGoogleCredential
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.domain.MobileUser
import io.ktor.http.HttpMethod
import kotlin.io.encoding.Base64
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

internal sealed interface MobileGoogleOperation {
    data object Login : MobileGoogleOperation
    class Register(val first: String, val last: String) : MobileGoogleOperation
    class Link(val session: MobileSessionManager.Credentials, val password: String) : MobileGoogleOperation
}

@Serializable private class GoogleLoginRequest(val idToken: String)
@Serializable private class GoogleRegisterRequest(val idToken: String, val nombre: String, val apellido: String)
@Serializable private class GoogleLinkRequest(val idToken: String, val passwordActual: String)

internal class MobileGoogleApi(private val transport: MobileNoticeTransport) {
    suspend fun exchange(credential: MobileGoogleCredential.FirebaseIdToken, operation: MobileGoogleOperation):
        MobileCitizenResult<MobileLoginResponseDto> {
        val token = credential.value
        if (token.isBlank() || token.length > 16_384) return Failure.InvalidRequest
        val json = MobileNoticeTransport.json
        val (path, request) = when (operation) {
            MobileGoogleOperation.Login -> "login" to json.encodeToString(GoogleLoginRequest(token))
            is MobileGoogleOperation.Register -> "registro" to
                json.encodeToString(GoogleRegisterRequest(token, operation.first.trim(), operation.last.trim()))
            is MobileGoogleOperation.Link -> "vincular" to json.encodeToString(GoogleLinkRequest(token, operation.password))
        }
        return transport.request("/api/auth/google/$path", HttpMethod.Post,
            (operation as? MobileGoogleOperation.Link)?.session?.token, request)
            .decodeNotice(if (operation is MobileGoogleOperation.Register) 201 else 200)
    }
}

internal sealed interface MobileGoogleOutcome {
    data object Done : MobileGoogleOutcome
    data object Canceled : MobileGoogleOutcome
    data object Unavailable : MobileGoogleOutcome
    data class Error(val failure: Failure) : MobileGoogleOutcome
}

internal class MobileGoogleUseCase(
    private val services: MobileAndroidServices,
    private val api: MobileGoogleApi,
    private val sessions: MobileSessionManager
) {
    val available get() = services.googleAvailable

    suspend fun run(context: Context, operation: MobileGoogleOperation): MobileGoogleOutcome =
        run(operation) { services.authenticateGoogle(context) }

    internal suspend fun run(
        operation: MobileGoogleOperation,
        authenticate: suspend () -> MobileGoogleCredential
    ): MobileGoogleOutcome {
        val link = operation as? MobileGoogleOperation.Link
        if (link != null && (link.password.isBlank() || sessions.credentialsForRequest() !== link.session)) {
            return MobileGoogleOutcome.Error(Failure.InvalidRequest)
        }
        if (operation is MobileGoogleOperation.Register &&
            (!validGoogleName(operation.first) || !validGoogleName(operation.last))
        ) return MobileGoogleOutcome.Error(Failure.InvalidRequest)
        if (!available) return MobileGoogleOutcome.Unavailable
        if (link == null && sessions.credentialsForRequest() != null) return MobileGoogleOutcome.Canceled

        val attempt = if (link == null) sessions.beginLoginAttempt() else null
        try {
            val credential = authenticate()
            currentCoroutineContext().ensureActive()
            if (link != null && sessions.credentialsForRequest() !== link.session) return MobileGoogleOutcome.Canceled
            if (attempt != null && !sessions.isPendingLogin(attempt)) return MobileGoogleOutcome.Canceled
            when (credential) {
                MobileGoogleCredential.Canceled -> return MobileGoogleOutcome.Canceled
                MobileGoogleCredential.Unavailable -> return MobileGoogleOutcome.Unavailable
                MobileGoogleCredential.Connection -> return MobileGoogleOutcome.Error(Failure.Connection)
                MobileGoogleCredential.Rejected -> return MobileGoogleOutcome.Error(Failure.Unauthorized)
                is MobileGoogleCredential.FirebaseIdToken -> Unit
            }
            val result = api.exchange(credential, operation)
            currentCoroutineContext().ensureActive()
            if (result is Failure) return MobileGoogleOutcome.Error(result)
            val response = (result as MobileCitizenResult.Success).value
            val user = response.user?.toDomain()?.takeIf { it.id > 0 && it.isCiudadano }
            val jwt = response.token
            if (!response.success || jwt == null || user == null || !validGoogleExchange(jwt, user) ||
                (link != null && link.session.user.id != user.id)
            ) return MobileGoogleOutcome.Error(Failure.Incompatible)

            val login = MobileLoginResult.Success(user, jwt)
            val completion = if (link != null) sessions.replaceIfCurrent(link.session, login)
            else sessions.completeLoginAttempt(requireNotNull(attempt), login) == MobileSessionManager.LoginCompletion.FINISHED
            return if (completion) MobileGoogleOutcome.Done else MobileGoogleOutcome.Canceled
        } finally {
            if (attempt != null) sessions.abandonLoginAttempt(attempt)
        }
    }
}

internal fun validGoogleName(input: String): Boolean {
    val value = input.trim()
    return value.codePointCount(0, value.length) in 1..100 && value.none(Char::isISOControl)
}

internal fun validGoogleExchange(token: String, user: MobileUser): Boolean {
    val parts = token.split('.')
    if (parts.size != 3 || parts.any(String::isEmpty)) return false
    val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    fun decode(part: String) = Json.parseToJsonElement(base64.decode(part).decodeToString()) as? JsonObject
    return runCatching {
        val header = decode(parts[0]) ?: return false
        val payload = decode(parts[1]) ?: return false
        val aud = payload["aud"]
        val audience = JsonPrimitive("ecosuma-mobile")
        header["alg"] == JsonPrimitive("HS256") &&
            payload["iss"] == JsonPrimitive("ecosuma-api") &&
            (aud == audience || aud is JsonArray && audience in aud) &&
            payload["sub"] == JsonPrimitive(user.id.toString()) &&
            payload["role"] == JsonPrimitive("CIUDADANO") &&
            payload["client"] == JsonPrimitive("MOBILE") &&
            (payload["version_token"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.let { it >= 0 } == true &&
            base64.decode(parts[2]).size == 32
    }.getOrDefault(false)
}
