package com.ecosuma.app.mobile.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.ui.MobilePasswordRecoveryOperation
import com.ecosuma.app.mobile.ui.MobilePasswordRecoveryStage
import com.ecosuma.app.mobile.ui.MobilePasswordRecoveryUiState
import com.ecosuma.app.mobile.ui.MobilePasswordRecoveryViewModel

@Composable
internal fun MobilePasswordRecoveryScreen(
    viewModel: MobilePasswordRecoveryViewModel,
    onReturnToLogin: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val returnToLogin = {
        focusManager.clearFocus()
        onReturnToLogin()
    }
    BackHandler(onBack = returnToLogin)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshTimers() }

    key(state.stage) {
        RecoveryLayout {
            when (state.stage) {
                MobilePasswordRecoveryStage.Email -> RecoveryEmail(
                    state, viewModel::onEmailChange, viewModel::requestCode
                )
                MobilePasswordRecoveryStage.Code -> RecoveryCode(
                    state, viewModel::onCodeChange, viewModel::verifyCode, viewModel::resendCode, viewModel::restart
                )
                MobilePasswordRecoveryStage.NewPassword -> RecoveryNewPassword(
                    state, viewModel::onPasswordChange, viewModel::onConfirmationChange,
                    viewModel::resetPassword, viewModel::restart
                )
                MobilePasswordRecoveryStage.Complete -> RecoveryComplete(state.canFinish, returnToLogin)
            }
            if (state.stage != MobilePasswordRecoveryStage.Complete) {
                RecoveryLink("Volver al inicio de sesión", returnToLogin)
            }
        }
    }
}

@Composable
private fun RecoveryEmail(
    state: MobilePasswordRecoveryUiState,
    onEmailChange: (String) -> Unit,
    onRequest: () -> Unit
) {
    RecoveryHeading("Recuperar contraseña", "Ingresa el correo electrónico de tu cuenta para solicitar un código.")
    val enabled = !state.isLoading && state.resendSeconds == 0
    val submit = recoverySubmit(enabled, onRequest)
    RecoveryField(
        label = "Correo electrónico",
        value = state.email,
        onChange = onEmailChange,
        enabled = !state.isLoading,
        error = state.emailError,
        keyboardType = KeyboardType.Email,
        onDone = submit
    )
    RecoveryMessages(state)
    MobileAuthPrimaryButton(
        text = if (state.resendSeconds > 0) "Solicitar código en ${state.resendSeconds} s" else "Solicitar código",
        onClick = submit,
        enabled = enabled,
        loadingText = "Solicitando código…".takeIf { state.isLoading }
    )
}

@Composable
private fun RecoveryCode(
    state: MobilePasswordRecoveryUiState,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onRestart: () -> Unit
) {
    RecoveryHeading("Verificar código", "Ingresa el código de seis dígitos para ${state.email}.")
    val enabled = !state.isLoading && state.unknownOutcome?.operation != MobilePasswordRecoveryOperation.VerifyCode
    val submit = recoverySubmit(enabled, onVerify)
    val resend = recoverySubmit(state.canResendCode, onResend)
    RecoveryField(
        label = "Código de seis dígitos",
        value = state.code,
        onChange = onCodeChange,
        enabled = enabled,
        error = state.codeError,
        keyboardType = KeyboardType.Number,
        onDone = submit
    )
    state.codeSeconds?.let { RecoveryValidity(it, "Vigencia estimada del código", "Terminó la vigencia estimada del código.") }
    RecoveryMessages(state)
    MobileAuthPrimaryButton(
        text = "Verificar código",
        onClick = submit,
        enabled = enabled,
        loadingText = "Verificando código…".takeIf { state.activeOperation == MobilePasswordRecoveryOperation.VerifyCode }
    )
    val resendLabel = when {
        state.activeOperation == MobilePasswordRecoveryOperation.ResendCode -> "Solicitando otro código…"
        state.resendSeconds > 0 -> "Reenviar código en ${state.resendSeconds} s"
        else -> "Reenviar código"
    }
    RecoveryLink(resendLabel, resend, enabled = state.canResendCode)
    RecoveryLink("Cambiar correo", onRestart, enabled = !state.isLoading)
}

@Composable
private fun RecoveryNewPassword(
    state: MobilePasswordRecoveryUiState,
    onPasswordChange: (String) -> Unit,
    onConfirmationChange: (String) -> Unit,
    onReset: () -> Unit,
    onRestart: () -> Unit
) {
    RecoveryHeading("Nueva contraseña", "Elige una contraseña nueva y escríbela de nuevo para confirmarla.")
    val enabled = !state.isLoading && state.unknownOutcome == null && (state.tokenSeconds ?: 0) > 0
    val submit = recoverySubmit(enabled, onReset)
    RecoveryField(
        label = "Nueva contraseña",
        value = state.password,
        onChange = onPasswordChange,
        enabled = enabled,
        error = state.passwordError,
        keyboardType = KeyboardType.Password,
        imeAction = ImeAction.Next
    )
    val requirements = state.passwordRequirements
    Text(
        text = if (requirements.isMet) {
            "La contraseña cumple los requisitos."
        } else {
            "Usa al menos ocho caracteres, una mayúscula, una minúscula y un número. Máximo de 72 bytes UTF-8."
        },
        style = MaterialTheme.typography.bodyMedium
    )
    RecoveryField(
        label = "Confirmar contraseña",
        value = state.confirmation,
        onChange = onConfirmationChange,
        enabled = enabled,
        error = state.confirmationError,
        keyboardType = KeyboardType.Password,
        onDone = submit
    )
    state.tokenSeconds?.takeIf { it > 0 }?.let { RecoveryValidity(it, "Tiempo estimado para cambiar la contraseña") }
    RecoveryMessages(state)
    MobileAuthPrimaryButton(
        text = "Restablecer contraseña",
        onClick = submit,
        enabled = enabled,
        loadingText = "Restableciendo contraseña…".takeIf { state.isLoading }
    )
    RecoveryLink("Reiniciar recuperación", onRestart, enabled = !state.isLoading)
}

@Composable
private fun RecoveryComplete(canFinish: Boolean, onFinish: () -> Unit) {
    RecoveryHeading("Contraseña restablecida", "Ya puedes iniciar sesión con tu nueva contraseña.")
    MobileAuthPrimaryButton("Ir al inicio de sesión", onFinish, enabled = canFinish)
}

@Composable
private fun RecoveryLayout(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Box(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.widthIn(max = 488.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                MobileAuthLogo()
                content()
            }
        }
    }
}

@Composable
private fun RecoveryHeading(title: String, description: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Text(
        description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun RecoveryField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    error: String?,
    keyboardType: KeyboardType,
    imeAction: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        shape = MobileComponentShapes.textField,
        colors = MobileAuthFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = onDone?.let { submit -> { submit() } }),
        visualTransformation = if (keyboardType == KeyboardType.Password) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        isError = error != null,
        supportingText = error?.let { message ->
            { Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
    )
}

@Composable
private fun RecoveryMessages(state: MobilePasswordRecoveryUiState) {
    state.infoMessage?.let { MobileAuthMessage(it, isError = false) }
    state.errorMessage?.let { MobileAuthMessage(it, isError = true) }
}

@Composable
private fun RecoveryValidity(seconds: Int, label: String, expired: String = "") {
    val minutes = seconds / 60
    val remainder = (seconds % 60).toString().padStart(2, '0')
    Text(if (seconds > 0) "$label · $minutes:$remainder" else expired, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun RecoveryLink(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp), enabled = enabled, shape = MobileComponentShapes.button) {
        Text(text, textAlign = TextAlign.Center)
    }
}

@Composable
private fun recoverySubmit(enabled: Boolean, action: () -> Unit): () -> Unit {
    val focusManager = LocalFocusManager.current
    return {
        if (enabled) {
            focusManager.clearFocus()
            action()
        }
    }
}
