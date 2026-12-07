package com.ecosuma.app.mobile.ui

import com.ecosuma.app.mobile.data.MobilePasswordRecoveryResult
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryValidation

internal enum class MobilePasswordRecoveryStage { Email, Code, NewPassword, Complete }

internal enum class MobilePasswordRecoveryOperation { RequestCode, ResendCode, VerifyCode, ResetPassword }

internal data class MobilePasswordRecoveryUncertainty(
    val operation: MobilePasswordRecoveryOperation,
    val reason: MobilePasswordRecoveryResult.Reason
)

internal data class MobilePasswordRecoveryUiState(
    val stage: MobilePasswordRecoveryStage = MobilePasswordRecoveryStage.Email,
    val email: String = "",
    val code: String = "",
    val password: String = "",
    val confirmation: String = "",
    val emailError: String? = null,
    val codeError: String? = null,
    val passwordError: String? = null,
    val confirmationError: String? = null,
    val activeOperation: MobilePasswordRecoveryOperation? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
    val resendSeconds: Int = 0,
    val codeSeconds: Int? = null,
    val tokenSeconds: Int? = null,
    val unknownOutcome: MobilePasswordRecoveryUncertainty? = null
) {
    val isLoading: Boolean get() = activeOperation != null

    val passwordRequirements: MobilePasswordRecoveryValidation.PasswordRequirements
        get() = MobilePasswordRecoveryValidation.passwordRequirements(password)

    val canRequestCode: Boolean
        get() = stage == MobilePasswordRecoveryStage.Email && canSendCode

    val canResendCode: Boolean
        get() = stage == MobilePasswordRecoveryStage.Code && canSendCode

    // The code countdown is advisory. The server decides whether a code is valid.
    val canVerifyCode: Boolean
        get() = stage == MobilePasswordRecoveryStage.Code && !isLoading &&
            unknownOutcome?.operation != MobilePasswordRecoveryOperation.VerifyCode &&
            MobilePasswordRecoveryValidation.validateEmail(email).isValid &&
            MobilePasswordRecoveryValidation.validateCode(code).isValid

    val canResetPassword: Boolean
        get() = stage == MobilePasswordRecoveryStage.NewPassword && !isLoading &&
            unknownOutcome == null && (tokenSeconds ?: 0) > 0 &&
            MobilePasswordRecoveryValidation.validatePassword(password, confirmation).isValid

    val canFinish: Boolean
        get() = stage == MobilePasswordRecoveryStage.Complete && !isLoading

    private val canSendCode: Boolean
        get() = !isLoading && resendSeconds == 0 &&
            MobilePasswordRecoveryValidation.validateEmail(email).isValid

    override fun toString(): String =
        "MobilePasswordRecoveryUiState(stage=$stage, isLoading=$isLoading, unknownOutcome=$unknownOutcome)"
}
