package com.ecosuma.app.mobile.domain

import com.ecosuma.app.mobile.data.MobilePasswordRecoveryRepository
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal sealed interface MobilePasswordRecoveryOutcome {
    data class ValidationFailure(
        val emailError: String? = null,
        val codeError: String? = null,
        val passwordError: String? = null,
        val confirmationError: String? = null
    ) : MobilePasswordRecoveryOutcome

    class RepositoryResult(val result: MobilePasswordRecoveryResult) : MobilePasswordRecoveryOutcome
}

internal class MobilePasswordRecoveryUseCase(private val repository: MobilePasswordRecoveryRepository) {
    private val validation = MobilePasswordRecoveryValidation

    suspend fun requestCode(email: String): MobilePasswordRecoveryOutcome {
        currentCoroutineContext().ensureActive()
        val validatedEmail = validation.validateEmail(email)
        if (!validatedEmail.isValid) {
            return MobilePasswordRecoveryOutcome.ValidationFailure(emailError = validatedEmail.error)
        }
        return callRepository { repository.requestCode(validatedEmail.normalizedEmail) }
    }

    suspend fun verifyCode(email: String, codigo: String): MobilePasswordRecoveryOutcome {
        currentCoroutineContext().ensureActive()
        val validatedEmail = validation.validateEmail(email)
        val validatedCode = validation.validateCode(codigo)
        if (!validatedEmail.isValid || !validatedCode.isValid) {
            return MobilePasswordRecoveryOutcome.ValidationFailure(
                emailError = validatedEmail.error,
                codeError = validatedCode.error
            )
        }
        return callRepository { repository.verifyCode(validatedEmail.normalizedEmail, codigo) }
    }

    suspend fun resetPassword(
        resetToken: String,
        nuevaPassword: String,
        confirmarPassword: String
    ): MobilePasswordRecoveryOutcome {
        currentCoroutineContext().ensureActive()
        val validated = validation.validatePassword(nuevaPassword, confirmarPassword)
        if (!validated.isValid) {
            return MobilePasswordRecoveryOutcome.ValidationFailure(
                passwordError = validated.passwordError,
                confirmationError = validated.confirmationError
            )
        }
        return callRepository { repository.resetPassword(resetToken, nuevaPassword, confirmarPassword) }
    }

    private suspend fun callRepository(
        operation: suspend () -> MobilePasswordRecoveryResult
    ): MobilePasswordRecoveryOutcome.RepositoryResult {
        val result = operation()
        currentCoroutineContext().ensureActive()
        return MobilePasswordRecoveryOutcome.RepositoryResult(result)
    }
}
