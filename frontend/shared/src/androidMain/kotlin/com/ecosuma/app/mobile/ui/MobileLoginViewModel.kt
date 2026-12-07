package com.ecosuma.app.mobile.ui

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.MobileSessionState
import com.ecosuma.app.mobile.domain.MobileLoginOutcome
import com.ecosuma.app.mobile.domain.MobileLoginUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class MobileLoginUiState(
    val email: String = "",
    val password: String = "",
    val isPasswordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val emailError: String? = null,
    val passwordError: String? = null,
    val errorMessage: String? = null,
    val isAuthenticated: Boolean = false
) {
    override fun toString(): String =
        "MobileLoginUiState(isLoading=$isLoading, isAuthenticated=$isAuthenticated)"
}

internal class MobileLoginViewModel(
    private val loginUseCase: MobileLoginUseCase,
    private val sessionManager: MobileSessionManager,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(
        MobileLoginUiState(isAuthenticated = sessionManager.state.value is MobileSessionState.Authenticated)
    )
    val state: StateFlow<MobileLoginUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            sessionManager.state.collect { reflectSession() }
        }
    }

    @MainThread
    fun onEmailChange(email: String) {
        mutableState.update { it.copy(email = email, emailError = null, errorMessage = null) }
    }

    @MainThread
    fun onPasswordChange(password: String) {
        mutableState.update { it.copy(password = password, passwordError = null, errorMessage = null) }
    }

    @MainThread
    fun togglePasswordVisibility() {
        mutableState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    @MainThread
    fun login(attachDevice: Boolean = false, transfer: Boolean = false) {
        val submitted = state.value
        if (submitted.isLoading || sessionManager.state.value is MobileSessionState.Authenticated) return

        val validation = loginUseCase.validate(submitted.email, submitted.password)
        val emailError = when (validation.emailError) {
            MobileLoginUseCase.EmailError.REQUIRED -> "Ingresa tu correo electrónico."
            MobileLoginUseCase.EmailError.INVALID -> "Ingresa un correo electrónico válido."
            null -> null
        }
        val passwordError = if (validation.passwordMissing) "Ingresa tu contraseña." else null

        mutableState.update {
            it.copy(
                isLoading = validation.isValid,
                emailError = emailError,
                passwordError = passwordError,
                errorMessage = null
            )
        }
        if (!validation.isValid) return

        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val outcome = loginUseCase(submitted.email, submitted.password, attachDevice, transfer)
                ensureActive()
                when (outcome) {
                    MobileLoginOutcome.Authenticated -> reflectSession()
                    MobileLoginOutcome.Superseded -> Unit
                    is MobileLoginOutcome.Failure -> mutableState.update { latest ->
                        if (latest.email == submitted.email && latest.password == submitted.password &&
                            sessionManager.state.value == MobileSessionState.SignedOut
                        ) {
                            latest.copy(errorMessage = outcome.reason.userMessage())
                        } else {
                            latest
                        }
                    }
                }
            } finally {
                mutableState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun reflectSession() {
        mutableState.update {
            when (sessionManager.state.value) {
                is MobileSessionState.Authenticated -> it.copy(
                    isAuthenticated = true,
                    password = "",
                    isPasswordVisible = false,
                    emailError = null,
                    passwordError = null,
                    errorMessage = null
                )
                MobileSessionState.SignedOut -> it.copy(isAuthenticated = false)
            }
        }
    }
}
