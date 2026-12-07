package com.ecosuma.app.mobile.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosuma.app.mobile.data.MobileGoogleOperation
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.data.validGoogleName
import com.ecosuma.app.mobile.ui.MobileGoogleViewModel

@Composable
internal fun MobileGoogleForm(
    model: MobileGoogleViewModel,
    session: MobileSessionManager.Credentials? = null,
    onCancel: () -> Unit,
    onDone: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    DisposableEffect(model) {
        onDispose {
            password = ""
            model.abandon()
        }
    }
    CitizenPage(modifier) {
        CitizenHeading(if (session == null) "Crear cuenta con Google" else "Vincular Google")
        if (!model.available) {
            Text("Google no está configurado para esta app.")
            TextButton(onClick = onCancel) { Text("Volver") }
            return@CitizenPage
        }
        if (session == null) {
            Text("Confirma tu nombre y apellido para crear tu cuenta de ciudadano al continuar con Google.")
            OutlinedTextField(first, { first = it }, Modifier.fillMaxWidth(), enabled = !state.busy, singleLine = true,
                label = { Text("Nombre") })
            OutlinedTextField(last, { last = it }, Modifier.fillMaxWidth(), enabled = !state.busy, singleLine = true,
                label = { Text("Apellido") })
        } else {
            Text("Confirma tu contraseña actual y vuelve a autenticarte con la cuenta de Google que quieres vincular.")
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(), enabled = !state.busy, singleLine = true,
                label = { Text("Contraseña actual") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { TextButton(onClick = { visible = !visible }, enabled = !state.busy) {
                    Text(if (visible) "Ocultar" else "Mostrar")
                } }
            )
        }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(
            onClick = {
                val operation = if (session == null) MobileGoogleOperation.Register(first, last)
                    else MobileGoogleOperation.Link(session, password)
                password = ""
                visible = false
                model.start(context, operation, onDone)
            },
            enabled = !state.busy && if (session == null) validGoogleName(first) && validGoogleName(last) else password.isNotBlank()
        ) { Text(if (session == null) "Crear mi cuenta con Google" else "Vincular cuenta de Google") }
        TextButton(onClick = onCancel) { Text("Cancelar") }
    }
}
