package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobileAuthRepository
import com.ecosuma.app.mobile.data.MobileInstallationRequest
import com.ecosuma.app.mobile.data.MobileLoginResult
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.MobileSessionManager.LoginCompletion
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal sealed interface MobileLoginOutcome {
    data object Authenticated : MobileLoginOutcome
    data object Superseded : MobileLoginOutcome
    data class Failure(val reason: MobileLoginResult.Failure) : MobileLoginOutcome
}

internal class MobileLoginUseCase(
    private val repository: MobileAuthRepository,
    private val sessionManager: MobileSessionManager,
    private val prepareInstallation: suspend (Boolean) -> MobileInstallationRequest? = { null }
) {
    suspend operator fun invoke(email: String, password: String, attachDevice: Boolean = false, transfer: Boolean = false): MobileLoginOutcome {
        currentCoroutineContext().ensureActive()
        val normalizedEmail = email.trim()
        if (!validateNormalized(normalizedEmail, password).isValid) {
            return MobileLoginOutcome.Failure(MobileLoginResult.Failure.InvalidInput)
        }

        val attempt = sessionManager.beginLoginAttempt()
        val installation = if (attachDevice) prepareInstallation(transfer) else null
        if (!sessionManager.isPendingLogin(attempt)) return MobileLoginOutcome.Superseded
        val response = repository.login(normalizedEmail, password, installation)
        return when (sessionManager.completeLoginAttempt(attempt, response as? MobileLoginResult.Success)) {
            LoginCompletion.FINISHED -> when (response) {
                is MobileLoginResult.Success -> MobileLoginOutcome.Authenticated
                is MobileLoginResult.Failure -> MobileLoginOutcome.Failure(response)
            }
            LoginCompletion.INVALID_SESSION ->
                MobileLoginOutcome.Failure(MobileLoginResult.Failure.LoginRejected)
            LoginCompletion.SUPERSEDED -> MobileLoginOutcome.Superseded
        }
    }

    enum class EmailError { REQUIRED, INVALID }

    data class FieldValidation(val emailError: EmailError?, val passwordMissing: Boolean) {
        val isValid: Boolean get() = emailError == null && !passwordMissing
    }

    fun validate(email: String, password: String): FieldValidation =
        validateNormalized(email.trim(), password)

    private fun validateNormalized(email: String, password: String): FieldValidation {
        val emailError = when {
            email.isEmpty() -> EmailError.REQUIRED
            !isValidEmail(email) -> EmailError.INVALID
            else -> null
        }
        return FieldValidation(emailError, password.isEmpty())
    }

    private fun isValidEmail(email: String): Boolean =
        email.length <= 254 && email.substringBefore('@').length <= 64 && emailPattern.matches(email)

    private companion object {
        val emailPattern = Regex(
            """[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*""" +
                """@(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)+[A-Za-z]{2,63}"""
        )
    }
}
