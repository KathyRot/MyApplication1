package com.ecosuma.app.mobile.ui

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult
import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult.Reason
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryOutcome
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryUseCase
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryValidation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private typealias Stage = MobilePasswordRecoveryStage
private typealias Operation = MobilePasswordRecoveryOperation

@MainThread
internal class MobilePasswordRecoveryViewModel(
    private val recovery: MobilePasswordRecoveryUseCase,
    private val timer: MobilePasswordRecoveryTimer,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(MobilePasswordRecoveryUiState())
    val state = mutableState.asStateFlow()

    private var resetToken: String? = null
    private var codeDeadline: Long? = null
    private var tokenDeadline: Long? = null
    private var sendingEmail: String? = null
    private var requestJob: Job? = null
    private var ticker: Job? = null
    private var generation = 0L

    fun onEmailChange(email: String) {
        val current = state.value
        if (current.stage != Stage.Email || current.isLoading) return
        mutableState.value = current.copy(
            email = email, emailError = null, errorMessage = null, infoMessage = null, unknownOutcome = null
        )
        refreshTimers()
    }

    fun onCodeChange(code: String) {
        val current = state.value
        if (current.stage != Stage.Code || current.isLoading ||
            current.unknownOutcome?.operation == Operation.VerifyCode
        ) return
        mutableState.value = current.copy(
            code = code.filter { it in '0'..'9' }.take(6),
            codeError = null,
            errorMessage = null
        )
    }

    fun onPasswordChange(password: String) {
        if (!canEditPassword()) return
        mutableState.value = state.value.copy(
            password = password, passwordError = null, confirmationError = null, errorMessage = null
        )
    }

    fun onConfirmationChange(confirmation: String) {
        if (!canEditPassword()) return
        mutableState.value = state.value.copy(
            confirmation = confirmation, confirmationError = null, errorMessage = null
        )
    }

    fun requestCode() = sendCode(Stage.Email, Operation.RequestCode)

    fun resendCode() = sendCode(Stage.Code, Operation.ResendCode)

    fun verifyCode() {
        val current = state.value
        if (current.stage != Stage.Code || current.isLoading ||
            current.unknownOutcome?.operation == Operation.VerifyCode
        ) return
        val email = current.email
        val code = current.code
        val checked = MobilePasswordRecoveryValidation.validateCode(code)
        if (!checked.isValid) {
            mutableState.value = current.copy(codeError = checked.error)
            return
        }
        mutableState.value = current.copy(code = "")
        launchOperation(Operation.VerifyCode) { recovery.verifyCode(email, code) }
    }

    fun resetPassword() {
        if (!canEditPassword()) return
        val token = resetToken ?: return
        val current = state.value
        val password = current.password
        val confirmation = current.confirmation
        val checked = MobilePasswordRecoveryValidation.validatePassword(password, confirmation)
        if (!checked.isValid) {
            mutableState.value = current.copy(
                passwordError = checked.passwordError, confirmationError = checked.confirmationError
            )
            return
        }
        mutableState.value = current.copy(password = "", confirmation = "")
        launchOperation(Operation.ResetPassword) { recovery.resetPassword(token, password, confirmation) }
    }

    fun restart() = clearFlow(state.value.email)

    fun abandon() = clearFlow()

    fun refreshTimers() {
        updateCountdowns()
        if (ticker?.isActive != true && hasCountdown()) {
            ticker = viewModelScope.launch {
                while (hasCountdown()) {
                    delay(250)
                    updateCountdowns()
                }
            }
        }
    }

    override fun onCleared() {
        abandon()
        super.onCleared()
    }

    private fun sendCode(stage: Stage, operation: Operation) {
        val current = state.value
        if (current.stage != stage || current.isLoading) return
        val email = MobilePasswordRecoveryValidation.validateEmail(current.email)
        if (!email.isValid) {
            mutableState.value = current.copy(emailError = email.error)
            return
        }
        if (!timer.tryStartSend(email.normalizedEmail)) {
            refreshTimers()
            return
        }
        sendingEmail = email.normalizedEmail
        mutableState.value = current.copy(email = email.normalizedEmail, code = "")
        launchOperation(operation) { recovery.requestCode(email.normalizedEmail) }
        refreshTimers()
    }

    private fun launchOperation(operation: Operation, call: suspend () -> MobilePasswordRecoveryOutcome) {
        val requestGeneration = ++generation
        mutableState.value = state.value.copy(
            activeOperation = operation,
            emailError = null,
            codeError = null,
            passwordError = null,
            confirmationError = null,
            infoMessage = null,
            errorMessage = null
        )
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val outcome = call()
                ensureActive()
                if (requestGeneration == generation) applyOutcome(operation, outcome)
            } catch (cancelled: CancellationException) {
                if (requestGeneration == generation) applyUncertainCancellation(operation)
                throw cancelled
            } catch (_: Exception) {
                if (requestGeneration == generation) applyUncertainCancellation(operation)
            } finally {
                if (requestGeneration == generation) requestJob = null
            }
        }
        requestJob = job
        if (!job.start() && requestGeneration == generation) applyUncertainCancellation(operation)
    }

    private fun applyOutcome(operation: Operation, outcome: MobilePasswordRecoveryOutcome) {
        // Expiration clears the token without changing which server response this operation receives.
        updateCountdowns()
        when (outcome) {
            is MobilePasswordRecoveryOutcome.ValidationFailure -> {
                finishSend(needsCooldown = false)
                mutableState.value = state.value.copy(
                    activeOperation = null,
                    emailError = outcome.emailError,
                    codeError = outcome.codeError,
                    passwordError = outcome.passwordError,
                    confirmationError = outcome.confirmationError
                )
            }
            is MobilePasswordRecoveryOutcome.RepositoryResult -> when (val result = outcome.result) {
                MobilePasswordRecoveryResult.CodeRequestAccepted -> {
                    finishSend(needsCooldown = true)
                    codeDeadline = timer.validityDeadline()
                    mutableState.value = MobilePasswordRecoveryUiState(
                        stage = Stage.Code,
                        email = state.value.email,
                        infoMessage = "Si el correo está asociado a una cuenta, la solicitud se procesará. Revisa tu bandeja de entrada y el correo no deseado."
                    )
                }
                is MobilePasswordRecoveryResult.CodeVerified -> {
                    codeDeadline = null
                    resetToken = result.resetToken
                    tokenDeadline = timer.validityDeadline()
                    mutableState.value = MobilePasswordRecoveryUiState(
                        stage = Stage.NewPassword, email = state.value.email, tokenSeconds = timer.secondsUntil(tokenDeadline)
                    )
                }
                MobilePasswordRecoveryResult.PasswordReset -> {
                    clearToken()
                    mutableState.value = MobilePasswordRecoveryUiState(stage = Stage.Complete)
                }
                is MobilePasswordRecoveryResult.Failure -> applyFailure(operation, result)
            }
        }
        refreshTimers()
    }

    private fun applyUncertainCancellation(operation: Operation) {
        applyFailure(operation, MobilePasswordRecoveryResult.Failure(Reason.ConnectionFailure, outcomeUnknown = true))
        refreshTimers()
    }

    private fun applyFailure(operation: Operation, failure: MobilePasswordRecoveryResult.Failure) {
        val current = state.value
        finishSend(needsCooldown = failure.outcomeUnknown || failure.reason == Reason.RateLimited)
        val uncertain = if (failure.outcomeUnknown) {
            MobilePasswordRecoveryUncertainty(operation, failure.reason)
        } else {
            current.unknownOutcome
        }
        val error = when {
            failure.outcomeUnknown -> when (operation) {
                Operation.RequestCode, Operation.ResendCode ->
                    "No pudimos confirmar la solicitud. Si recibes un código nuevo, puedes ingresarlo."
                Operation.VerifyCode ->
                    "No pudimos confirmar la verificación. Solicita un código nuevo."
                Operation.ResetPassword ->
                    "No pudimos confirmar el cambio. Prueba iniciar sesión con la nueva contraseña o reinicia la recuperación."
            }
            failure.reason == Reason.RateLimited -> "Demasiadas solicitudes. Espera antes de volver a intentarlo."
            failure.reason == Reason.ConnectionFailure -> "No se pudo conectar. Revisa tu conexión e inténtalo de nuevo."
            failure.reason == Reason.ServiceUnavailable -> "El servicio no está disponible en este momento."
            operation == Operation.VerifyCode -> "El código no pudo verificarse. Revisa el código o solicita uno nuevo."
            operation == Operation.ResetPassword -> "El servicio rechazó el cambio de contraseña."
            else -> "No se pudo solicitar el código. Inténtalo de nuevo."
        }
        val tokenRejected = failure.reason == Reason.InvalidData || failure.reason == Reason.Rejected
        if (operation == Operation.ResetPassword && (failure.outcomeUnknown || tokenRejected)) {
            clearToken()
        }
        val isUncertainSend = failure.outcomeUnknown &&
            (operation == Operation.RequestCode || operation == Operation.ResendCode)
        if (isUncertainSend) codeDeadline = null
        val expiredReset = operation == Operation.ResetPassword && resetToken == null && !failure.outcomeUnknown
        mutableState.value = current.copy(
            stage = if (isUncertainSend) Stage.Code else current.stage,
            activeOperation = null,
            unknownOutcome = uncertain,
            errorMessage = if (expiredReset) "$error Reinicia la recuperación para continuar." else error
        )
    }

    private fun canEditPassword(): Boolean {
        updateCountdowns()
        val current = state.value
        return current.stage == Stage.NewPassword && !current.isLoading && resetToken != null
    }

    private fun updateCountdowns() {
        val current = state.value
        val tokenSeconds = timer.secondsUntil(tokenDeadline)
        val expiredNow = tokenSeconds == 0
        if (expiredNow) clearToken()
        mutableState.value = current.copy(
            password = if (expiredNow) "" else current.password,
            confirmation = if (expiredNow) "" else current.confirmation,
            passwordError = if (expiredNow) null else current.passwordError,
            confirmationError = if (expiredNow) null else current.confirmationError,
            resendSeconds = timer.resendSeconds(current.email),
            codeSeconds = timer.secondsUntil(codeDeadline),
            tokenSeconds = if (current.stage == Stage.NewPassword) tokenSeconds ?: 0 else null,
            errorMessage = if (expiredNow && !current.isLoading) {
                "Venció el plazo para cambiar la contraseña. Reinicia la recuperación."
            } else current.errorMessage
        )
    }

    private fun hasCountdown(): Boolean {
        val current = state.value
        return current.resendSeconds > 0 || (current.codeSeconds ?: 0) > 0 || (current.tokenSeconds ?: 0) > 0
    }

    private fun finishSend(needsCooldown: Boolean) {
        sendingEmail?.let { timer.finishSend(it, needsCooldown) }
        sendingEmail = null
    }

    private fun clearToken() {
        resetToken = null
        tokenDeadline = null
    }

    private fun clearFlow(email: String = "") {
        generation++
        finishSend(needsCooldown = true)
        requestJob?.cancel()
        requestJob = null
        ticker?.cancel()
        ticker = null
        codeDeadline = null
        clearToken()
        mutableState.value = MobilePasswordRecoveryUiState(email = email)
        if (email.isNotEmpty()) refreshTimers()
    }
}
