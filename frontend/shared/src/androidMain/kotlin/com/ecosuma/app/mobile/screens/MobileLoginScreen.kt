package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosuma.app.mobile.theme.MobileAccent
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.theme.MobileTextSize
import com.ecosuma.app.mobile.theme.MobileTheme
import com.ecosuma.app.mobile.theme.MobileThemeMode
import com.ecosuma.app.mobile.ui.MobileLoginUiState
import com.ecosuma.app.mobile.ui.MobileLoginViewModel
import com.example.myapplication1.shared.R

/** The caller owns navigation and observes the session separately. */
@Composable
internal fun MobileLoginScreen(
    viewModel: MobileLoginViewModel,
    modifier: Modifier = Modifier,
    onForgotPassword: (() -> Unit)? = null,
    isGoogleSignInAvailable: Boolean = false,
    onGoogleSignIn: (() -> Unit)? = null,
    onGoogleRegister: (() -> Unit)? = null,
    googleBusy: Boolean = false,
    googleMessage: String? = null,
    canAttachDevice: Boolean = false,
    canTransferDevice: Boolean = false
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var attach by remember(canAttachDevice, canTransferDevice) { mutableStateOf(false) }
    MobileLoginContent(
        state = state,
        onEmailChange = viewModel::onEmailChange,
        onPasswordChange = viewModel::onPasswordChange,
        onTogglePassword = viewModel::togglePasswordVisibility,
        onSubmit = { viewModel.login(attach && canAttachDevice, attach && canTransferDevice) },
        onForgotPassword = onForgotPassword,
        isGoogleSignInAvailable = isGoogleSignInAvailable,
        onGoogleSignIn = onGoogleSignIn,
        onGoogleRegister = onGoogleRegister,
        googleBusy = googleBusy,
        googleMessage = googleMessage,
        deviceOption = if (canAttachDevice) { { enabled ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(attach, { attach = it }, enabled = enabled)
                Text(if (canTransferDevice) "Trasladar los avisos a esta cuenta" else "Vincular este dispositivo para recibir avisos")
            }
        } } else null,
        modifier = modifier
    )
}

@Composable
private fun MobileLoginContent(
    state: MobileLoginUiState,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTogglePassword: () -> Unit,
    onSubmit: () -> Unit,
    onForgotPassword: (() -> Unit)?,
    isGoogleSignInAvailable: Boolean = false,
    onGoogleSignIn: (() -> Unit)? = null,
    onGoogleRegister: (() -> Unit)? = null,
    googleBusy: Boolean = false,
    googleMessage: String? = null,
    deviceOption: (@Composable (Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val passwordFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val formEnabled = !state.isLoading && !state.isAuthenticated && !googleBusy
    val submit = {
        if (formEnabled) {
            focusManager.clearFocus()
            onSubmit()
        }
    }
    val fieldColors = MobileAuthFieldColors()

    Surface(modifier = modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Box(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 488.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                MobileAuthLogo()
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "¡Bienvenido!",
                        style = typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Inicia sesión en tu cuenta.",
                        style = typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    LoginField("Correo electrónico") {
                        OutlinedTextField(
                            value = state.email,
                            onValueChange = onEmailChange,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .semantics { contentDescription = "Correo electrónico" },
                            singleLine = true,
                            enabled = formEnabled,
                            shape = MobileComponentShapes.textField,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { passwordFocus.requestFocus() }),
                            isError = state.emailError != null,
                            supportingText = state.emailError?.let { message -> { LoginFieldError(message) } }
                        )
                    }
                    LoginField("Contraseña") {
                        OutlinedTextField(
                            value = state.password,
                            onValueChange = onPasswordChange,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRequester(passwordFocus)
                                .semantics { contentDescription = "Contraseña" },
                            singleLine = true,
                            enabled = formEnabled,
                            shape = MobileComponentShapes.textField,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            visualTransformation = if (state.isPasswordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                TextButton(
                                    enabled = formEnabled,
                                    onClick = onTogglePassword,
                                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                                        contentDescription = if (state.isPasswordVisible) {
                                            "Ocultar contraseña"
                                        } else {
                                            "Mostrar contraseña"
                                        }
                                    },
                                    shape = MobileComponentShapes.button
                                ) {
                                    Text(if (state.isPasswordVisible) "Ocultar" else "Mostrar")
                                }
                            },
                            isError = state.passwordError != null,
                            supportingText = state.passwordError?.let { message -> { LoginFieldError(message) } }
                        )
                    }
                    if (onForgotPassword == null) {
                        Text(
                            text = "¿Olvidaste tu contraseña?",
                            modifier = Modifier.align(Alignment.End).semantics {
                                stateDescription = "Recuperación aún no disponible"
                            },
                            style = typography.labelLarge,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.End
                        )
                    } else {
                        TextButton(
                            onClick = onForgotPassword,
                            enabled = formEnabled,
                            modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
                            shape = MobileComponentShapes.button
                        ) {
                            Text("¿Olvidaste tu contraseña?", textDecoration = TextDecoration.Underline)
                        }
                    }

                    deviceOption?.invoke(formEnabled)
                    state.errorMessage?.let { message ->
                        MobileAuthMessage(message, isError = true)
                    }
                    MobileAuthPrimaryButton(
                        text = if (state.isAuthenticated) "Sesión iniciada" else "Iniciar sesión",
                        loadingText = "Iniciando sesión…".takeIf { state.isLoading },
                        onClick = submit,
                        enabled = formEnabled
                    )
                }

                GoogleSignInSection(
                    isAvailable = isGoogleSignInAvailable && onGoogleSignIn != null,
                    formEnabled = formEnabled,
                    onSignIn = onGoogleSignIn
                )
                googleMessage?.let { MobileAuthMessage(it, isError = true) }
                if (googleBusy) Text("Comprobando el acceso con Google…")
                if (isGoogleSignInAvailable && onGoogleRegister != null) {
                    TextButton(onClick = onGoogleRegister, enabled = formEnabled) { Text("Crear cuenta con Google") }
                }
            }
        }
    }
}

@Composable
internal fun MobileAuthLogo() {
    Image(
        painter = painterResource(R.drawable.logo_ecosuma_web),
        contentDescription = "EcoSuma, cada acción suma",
        modifier = Modifier.widthIn(max = 272.dp).fillMaxWidth().aspectRatio(1010f / 389f),
        contentScale = ContentScale.Fit
    )
}

@Composable
internal fun MobileAuthFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.secondary,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    errorContainerColor = MaterialTheme.colorScheme.surface,
    disabledContainerColor = MaterialTheme.colorScheme.surface
)

@Composable
internal fun MobileAuthMessage(message: String, isError: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (isError) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (isError) colors.onErrorContainer else colors.onSecondaryContainer,
        shape = MobileComponentShapes.textField,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Text(message, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun MobileAuthPrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    loadingText: String? = null
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled && loadingText == null,
        shape = MobileComponentShapes.button,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = colors.surfaceVariant,
            disabledContentColor = colors.onSurfaceVariant
        )
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        ) {
            if (loadingText != null) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp
                )
            }
            Text(loadingText ?: text, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun LoginField(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clearAndSetSemantics { }
        )
        content()
    }
}

@Composable
private fun GoogleSignInSection(
    isAvailable: Boolean,
    formEnabled: Boolean,
    onSignIn: (() -> Unit)?
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
            Text("o continúa con", style = typography.bodyMedium, color = colors.onSurfaceVariant)
            HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onSignIn?.invoke() },
                enabled = isAvailable && formEnabled,
                shape = MobileComponentShapes.button,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                border = BorderStroke(1.dp, if (isAvailable && formEnabled) colors.outline else colors.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.surface,
                    contentColor = colors.onSurface,
                    disabledContainerColor = colors.surface,
                    disabledContentColor = colors.onSurfaceVariant
                )
            ) {
                Text("Continuar con Google", textAlign = TextAlign.Center)
            }
            if (!isAvailable) {
                Text(
                    text = "Pendiente de configuración",
                    style = typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun LoginFieldError(message: String) {
    Text(
        text = message,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Preview(name = "Claro", widthDp = 393, heightDp = 800)
@Composable
private fun MobileLoginLightPreview() {
    MobileTheme(mode = MobileThemeMode.Light) {
        MobileLoginPreviewContent()
    }
}

@Preview(name = "Oscuro", widthDp = 393, heightDp = 800)
@Composable
private fun MobileLoginDarkPreview() {
    MobileTheme(mode = MobileThemeMode.Dark) {
        MobileLoginPreviewContent()
    }
}

@Preview(name = "Error · texto ampliado", widthDp = 320, heightDp = 840, fontScale = 1.3f)
@Composable
private fun MobileLoginErrorPreview() {
    MobileTheme(mode = MobileThemeMode.Light, accent = MobileAccent.Blue, textSize = MobileTextSize.Large) {
        MobileLoginPreviewContent(
            MobileLoginUiState(
                emailError = "Ingresa tu correo electrónico.",
                passwordError = "Ingresa tu contraseña.",
                errorMessage = "No se pudo conectar. Revisa tu conexión e inténtalo de nuevo."
            )
        )
    }
}

@Preview(name = "Carga", widthDp = 393, heightDp = 800)
@Composable
private fun MobileLoginLoadingPreview() {
    MobileTheme(mode = MobileThemeMode.Dark, accent = MobileAccent.Lavender) {
        MobileLoginPreviewContent(MobileLoginUiState(isLoading = true))
    }
}

@Composable
private fun MobileLoginPreviewContent(state: MobileLoginUiState = MobileLoginUiState()) {
    MobileLoginContent(
        state = state,
        onEmailChange = {},
        onPasswordChange = {},
        onTogglePassword = {},
        onSubmit = {},
        onForgotPassword = null
    )
}
