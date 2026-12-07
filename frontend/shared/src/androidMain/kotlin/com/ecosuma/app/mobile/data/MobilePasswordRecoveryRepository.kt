package com.ecosuma.app.mobile.data

import kotlin.io.encoding.Base64

internal sealed interface MobilePasswordRecoveryResult {
    data object CodeRequestAccepted : MobilePasswordRecoveryResult
    class CodeVerified(internal val resetToken: String) : MobilePasswordRecoveryResult
    data object PasswordReset : MobilePasswordRecoveryResult

    data class Failure(
        val reason: Reason,
        val outcomeUnknown: Boolean = false
    ) : MobilePasswordRecoveryResult

    enum class Reason {
        InvalidData, RateLimited, ServiceUnavailable, ServerError, ConnectionFailure,
        Timeout, IncompatibleResponse, UnexpectedHttpStatus, Rejected
    }
}

internal class MobilePasswordRecoveryRepository(private val api: MobilePasswordRecoveryApi) {
    suspend fun requestCode(email: String): MobilePasswordRecoveryResult {
        if (!isValidEmail(email)) return failure(Reason.InvalidData)
        return resolve(api.requestCode(MobileForgotPasswordRequest(email)), MobilePasswordRecoveryResponse::success) {
            MobilePasswordRecoveryResult.CodeRequestAccepted
        }
    }

    suspend fun verifyCode(email: String, codigo: String): MobilePasswordRecoveryResult {
        if (!isValidEmail(email) || !codePattern.matches(codigo)) return failure(Reason.InvalidData)
        return resolve(api.verifyCode(MobileVerifyCodeRequest(email, codigo)), MobileVerifyCodeResponse::success) {
            val token = it.resetToken
            if (token != null && isValidToken(token)) MobilePasswordRecoveryResult.CodeVerified(token)
            else failure(Reason.IncompatibleResponse, unknown = true)
        }
    }

    suspend fun resetPassword(
        resetToken: String,
        nuevaPassword: String,
        confirmarPassword: String
    ): MobilePasswordRecoveryResult {
        if (!isValidToken(resetToken)) return failure(Reason.InvalidData)
        return resolve(
            api.resetPassword(MobileResetPasswordRequest(resetToken, nuevaPassword, confirmarPassword)),
            MobilePasswordRecoveryResponse::success
        ) { MobilePasswordRecoveryResult.PasswordReset }
    }

    private fun <T> resolve(
        result: MobileRecoveryApiResult<T>,
        isSuccess: (T) -> Boolean,
        onSuccess: (T) -> MobilePasswordRecoveryResult
    ): MobilePasswordRecoveryResult = when (result) {
        MobileRecoveryApiResult.ConnectionFailure -> failure(Reason.ConnectionFailure)
        MobileRecoveryApiResult.ConnectionInterrupted -> failure(Reason.ConnectionFailure, unknown = true)
        MobileRecoveryApiResult.Timeout -> failure(Reason.Timeout, unknown = true)
        is MobileRecoveryApiResult.Http -> when (result.status) {
            200 -> {
                val body = result.body
                when {
                    body == null -> failure(Reason.IncompatibleResponse, unknown = true)
                    !isSuccess(body) -> failure(Reason.Rejected)
                    else -> onSuccess(body)
                }
            }
            400 -> failure(Reason.InvalidData)
            429 -> failure(Reason.RateLimited)
            503 -> failure(Reason.ServiceUnavailable)
            500 -> failure(Reason.ServerError, unknown = true)
            else -> failure(Reason.UnexpectedHttpStatus, unknown = true)
        }
    }

    private fun failure(reason: Reason, unknown: Boolean = false) =
        MobilePasswordRecoveryResult.Failure(reason, outcomeUnknown = unknown)

    private fun isValidEmail(email: String): Boolean =
        email.length <= 150 && emailPattern.matches(email)

    private fun isValidToken(token: String): Boolean {
        if (!tokenPattern.matches(token)) return false
        return try {
            val decoded = tokenEncoding.decode(token)
            decoded.size == 32 && tokenEncoding.encode(decoded) == token
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private companion object {
        val emailPattern = Regex("""[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+""")
        val codePattern = Regex("[0-9]{6}")
        val tokenPattern = Regex("[A-Za-z0-9_-]{43}")
        val tokenEncoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
    }
}

private typealias Reason = MobilePasswordRecoveryResult.Reason
