package com.ecosuma.app.mobile.screens

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ecosuma.app.mobile.domain.AccessoryCategory
import com.ecosuma.app.mobile.domain.EcoPersonajeCatalog
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.ecosuma.app.mobile.domain.MobilePasswordRecoveryValidation
import com.ecosuma.app.mobile.domain.validateProfileFields
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import com.ecosuma.app.mobile.theme.MobileAccent
import com.ecosuma.app.mobile.theme.MobileAppearance
import com.ecosuma.app.mobile.theme.MobileTextSize
import com.ecosuma.app.mobile.theme.MobileThemeMode
import com.ecosuma.app.mobile.ui.CustomizationSync
import com.ecosuma.app.mobile.ui.MobileProfileState
import com.ecosuma.app.mobile.ui.MobileProfileViewModel

@Composable
internal fun MobileProfileScreen(
    state: MobileProfileState,
    model: MobileProfileViewModel,
    onOpen: (Page) -> Unit,
    modifier: Modifier,
    googleAvailable: Boolean = false
) {
    CitizenPage(modifier) {
        CitizenLoadFeedback(state.profile, "perfil", { model.loadProfile(force = true) })
        state.profileMessage?.let { Text(it) }
        state.profile.content?.let { profile ->
            CitizenCard(Modifier.fillMaxWidth()) {
                Text(profile.fullName, style = MaterialTheme.typography.headlineSmall)
                ProfileFact("Correo electrónico", profile.email)
                ProfileFact("Teléfono", profile.phone)
                ProfileFact("Colonia", profile.colonia)
                ProfileFact("Rol", if (profile.role == "CIUDADANO") "Ciudadano" else profile.role)
                ProfileFact("Fecha de registro", profile.registrationDate?.citizenDate())
            }
            CitizenLink("Editar perfil", MobileCitizenIcon.Person) { onOpen(Page.EditProfile) }
        }
        CitizenCard(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                state.customization.content?.let { MobileEcoPersonajeArt(it, Modifier.size(144.dp)) }
            }
            CitizenLoadFeedback(state.customization, "EcoPersonaje", { model.loadCustomization(force = true) })
            CitizenLink("Mi EcoPersonaje", MobileCitizenIcon.Leaf) { onOpen(Page.EcoPersonaje) }
        }
        CitizenLink("Cambiar contraseña", MobileCitizenIcon.Person) { onOpen(Page.ChangePassword) }
        if (googleAvailable) CitizenLink("Vincular Google", MobileCitizenIcon.Person) { onOpen(Page.LinkGoogle) }
        CitizenLink("Preferencias de avisos", MobileCitizenIcon.Bell) { onOpen(Page.NotificationPreferences) }
        CitizenLink("Apariencia", MobileCitizenIcon.Info) { onOpen(Page.Appearance) }
    }
}

@Composable
private fun ProfileFact(label: String, value: String?) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "Sin registrar", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun MobileEditProfileScreen(
    state: MobileProfileState,
    model: MobileProfileViewModel,
    onSaved: () -> Unit,
    modifier: Modifier
) {
    CitizenPage(modifier) {
        CitizenLoadFeedback(state.profile, "perfil", { model.loadProfile(force = true) })
        val profile = state.profile.content ?: return@CitizenPage
        var first by remember(profile) { mutableStateOf(profile.firstName) }
        var last by remember(profile) { mutableStateOf(profile.lastName) }
        var phone by remember(profile) { mutableStateOf(profile.phone.orEmpty()) }
        var colonia by remember(profile) { mutableStateOf(profile.colonia.orEmpty()) }
        val validation = validateProfileFields(first, last, phone, colonia, profile.colonia)
        val enabled = !state.savingProfile && !state.profile.loading
        OutlinedTextField(first, { first = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text("Nombre") })
        OutlinedTextField(last, { last = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text("Apellido") })
        ProfileFact("Correo electrónico", profile.email)
        OutlinedTextField(
            phone, { phone = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
            label = { Text("Teléfono") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            supportingText = { Text("Opcional. Usa entre 10 y 15 dígitos.") }
        )
        OutlinedTextField(colonia, { colonia = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text("Colonia") })
        validation?.let { ProfileError(it) }
        state.profileMessage?.let { Text(it) }
        if (state.savingProfile) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(
            onClick = { model.saveProfile(first, last, phone, colonia.trim().takeIf(String::isNotEmpty), onSaved) },
            enabled = enabled && validation == null
        ) { Text("Guardar perfil") }
    }
}

@Composable
internal fun MobileChangePasswordScreen(state: MobileProfileState, model: MobileProfileViewModel, modifier: Modifier) {
    var current by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    DisposableEffect(model) {
        onDispose {
            current = ""
            password = ""
            confirmation = ""
            model.clearPasswordFeedback()
        }
    }
    val validation = MobilePasswordRecoveryValidation.validatePassword(password, confirmation)
    val enabled = !state.changingPassword
    CitizenPage(modifier) {
        ProfilePasswordField("Contraseña actual", current, { current = it }, enabled)
        ProfilePasswordField("Nueva contraseña", password, { password = it }, enabled)
        ProfilePasswordField("Confirmar contraseña", confirmation, { confirmation = it }, enabled)
        Text("Usa al menos ocho caracteres, una mayúscula, una minúscula y un número. Máximo 72 bytes UTF-8.")
        if (password.isNotEmpty()) validation.passwordError?.let { ProfileError(it) }
        if (confirmation.isNotEmpty()) validation.confirmationError?.let { ProfileError(it) }
        val samePassword = current.isNotEmpty() && current == password
        if (samePassword) ProfileError("La nueva contraseña debe ser diferente de la actual.")
        state.passwordMessage?.let { if (state.passwordChanged) Text(it) else ProfileError(it) }
        if (state.changingPassword) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(
            onClick = {
                model.clearPasswordFeedback()
                model.changePassword(current, password, confirmation)
                current = ""
                password = ""
                confirmation = ""
            },
            enabled = enabled && current.isNotBlank() && !samePassword && validation.isValid
        ) { Text("Cambiar contraseña") }
    }
}

@Composable
private fun ProfilePasswordField(label: String, value: String, change: (String) -> Unit, enabled: Boolean) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = change, modifier = Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }, enabled = enabled) {
                Text(if (visible) "Ocultar" else "Mostrar")
            }
        }
    )
}

@Composable
internal fun MobileEcoPersonajeScreen(
    state: MobileProfileState,
    model: MobileProfileViewModel,
    reduceMotion: Boolean,
    onWardrobe: () -> Unit,
    modifier: Modifier
) {
    var reset by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf("saludo") }
    var playback by remember { mutableStateOf<EcoActionPlayback?>(null) }
    val systemReducesMotion = Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()
    val quiet = reduceMotion || systemReducesMotion
    val editable = state.canEditCustomization
    CitizenPage(modifier) {
        CitizenLoadFeedback(state.customization, "EcoPersonaje", { model.loadCustomization(force = true) })
        val draft = state.draft ?: return@CitizenPage
        EcoPreview(draft, playback?.takeIf { EcoPersonajeCatalog.actionAvailable(it.id, draft) }, quiet)
        val name = draft.name.orEmpty()
        OutlinedTextField(
            name, { model.edit { draft -> draft.copy(name = it) } }, Modifier.fillMaxWidth(),
            enabled = editable, singleLine = true, label = { Text("Nombre del EcoPersonaje") },
            supportingText = { Text("${name.codePointCount(0, name.length)}/28") },
            isError = name.trim().codePointCount(0, name.trim().length) > 28
        )
        ProfileChoices("Personaje", EcoPersonajeCatalog.CHARACTERS, draft.characterId, { it.id }, { it.name },
            editable, image = { MobileEcoPersonajeArt(MobileCustomization(characterId = it.id), Modifier.size(30.dp), decorative = true) }) {
            playback = null
            model.edit { draft -> draft.copy(characterId = it.id) }
        }
        ProfileChoices("Tono", EcoPersonajeCatalog.TONES, draft.toneId, { it.id }, { it.name }, editable) {
            model.edit { draft -> draft.copy(toneId = it.id) }
        }
        ProfileChoices("Fondo", EcoPersonajeCatalog.BACKGROUNDS, draft.backgroundId, { it.id }, { it.name }, editable) {
            model.edit { draft -> draft.copy(backgroundId = it.id) }
        }
        if (!quiet) {
            val actions = EcoPersonajeCatalog.ACTIONS.filter { EcoPersonajeCatalog.actionAvailable(it.id, draft) }
            val selected = action.takeIf { item -> actions.any { it.id == item } } ?: "saludo"
            ProfileChoices("Animación", actions, selected, { it.id }, { it.name }) { action = it.id }
            OutlinedButton(onClick = { playback = EcoActionPlayback(selected, (playback?.sequence ?: 0) + 1) }) {
                Text("Probar animación")
            }
        }
        OutlinedButton(onClick = onWardrobe, enabled = editable) { Text("Abrir vestidor") }
        CustomizationSave(state, model)
        TextButton(onClick = { reset = true }, enabled = editable) { Text("Restablecer valores predeterminados") }
    }
    if (reset) AlertDialog(
        onDismissRequest = { reset = false },
        title = { Text("¿Restablecer EcoPersonaje?") },
        text = { Text("Se restablecerá el borrador. Pulsa Guardar para aplicar los valores predeterminados.") },
        confirmButton = { TextButton(onClick = { model.restoreDefaults(); playback = null; reset = false }) { Text("Restablecer") } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text("Volver") } }
    )
}

@Composable
internal fun MobileWardrobeScreen(
    state: MobileProfileState,
    model: MobileProfileViewModel,
    onCancel: () -> Unit,
    modifier: Modifier
) {
    var category by remember { mutableStateOf(AccessoryCategory.Head) }
    CitizenPage(modifier) {
        CitizenLoadFeedback(state.customization, "vestidor", { model.loadCustomization(force = true) })
        val draft = state.draft ?: return@CitizenPage
        EcoPreview(draft)
        val equipped = EcoPersonajeCatalog.ACCESSORIES.filter { it.id in draft.equippedIds }
        CitizenHeading("Accesorios equipados")
        Text(equipped.joinToString { it.name }.ifEmpty { "Ningún accesorio equipado" })
        ProfileChoices("Conjuntos", EcoPersonajeCatalog.OUTFITS, draft.outfitId, { it.id }, { it.name },
            state.canEditCustomization, onSelect = model::applyOutfit)
        ProfileChoices("Categorías", AccessoryCategory.entries, category.name, { it.name }, { it.label }) { category = it }
        val options = EcoPersonajeCatalog.ACCESSORIES.filter { it.category == category }
        val selected = equipped.firstOrNull { it.category == category }?.id
        ProfileChoices(
            category.label, listOf<String?>(null) + options.map { it.id }, selected,
            { it }, { id -> options.firstOrNull { it.id == id }?.name ?: "Ninguno" },
            enabled = state.canEditCustomization, image = { if (it != null) MobileEcoAccessoryArt(it, Modifier.size(32.dp)) }
        ) { model.equip(category, it) }
        CustomizationSave(state, model)
        OutlinedButton(onClick = onCancel, enabled = !state.savingCustomization) { Text("Cancelar cambios del vestidor") }
    }
}

@Composable
private fun EcoPreview(value: MobileCustomization, playback: EcoActionPlayback? = null, reducedMotion: Boolean = false) {
    CitizenCard(Modifier.fillMaxWidth()) {
        value.name?.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            MobileEcoPersonajeArt(value, Modifier.size(172.dp), playback, reducedMotion)
        }
    }
}

private val MobileProfileState.canEditCustomization: Boolean
    get() = !savingCustomization && !customization.loading &&
        customizationSync != CustomizationSync.CheckingSave && customizationSync != CustomizationSync.CheckingConflict

@Composable
private fun CustomizationSave(state: MobileProfileState, model: MobileProfileViewModel) {
    var confirm by remember { mutableStateOf(false) }
    val draft = state.draft ?: return
    val server = state.customization.content ?: return
    val review = state.customizationSync == CustomizationSync.ReviewConflict ||
        state.customizationSync == CustomizationSync.ReviewUncertain || server.revision != draft.revision
    state.customizationMessage?.let { Text(it) }
    if (state.savingCustomization) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (review && state.canEditCustomization) {
        CitizenHeading("Versión actual del servidor")
        EcoPreview(server)
        OutlinedButton(onClick = model::reloadServerCustomization) { Text("Recargar versión del servidor") }
    }
    val name = draft.name?.trim().orEmpty()
    Button(
        onClick = { if (review) confirm = true else model.saveCustomization() },
        enabled = state.canEditCustomization && name.codePointCount(0, name.length) <= 28 && (draft != server || review)
    ) { Text(if (review) "Guardar mi borrador…" else "Guardar") }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("¿Guardar tu borrador?") },
        text = { Text("Tu borrador reemplazará la versión del servidor que acabas de revisar.") },
        confirmButton = { TextButton(onClick = { confirm = false; model.saveCustomization(confirmReviewed = true) }) { Text("Guardar borrador") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Seguir revisando") } }
    )
}

@Composable
internal fun MobileAppearanceScreen(value: MobileAppearance, update: (MobileAppearance) -> Unit, modifier: Modifier) {
    CitizenPage(modifier) {
        ProfileChoices("Tema", MobileThemeMode.entries, value.mode.name, { it.name }, {
            when (it) {
                MobileThemeMode.System -> "Sistema"
                MobileThemeMode.Light -> "Claro"
                MobileThemeMode.Dark -> "Oscuro"
            }
        }) { update(value.copy(mode = it)) }
        ProfileChoices("Color", MobileAccent.entries, value.accent.name, { it.name }, {
            when (it) {
                MobileAccent.Forest -> "Bosque"
                MobileAccent.Blue -> "Azul"
                MobileAccent.Lavender -> "Lavanda"
                MobileAccent.Terracotta -> "Terracota"
            }
        }) { update(value.copy(accent = it)) }
        ProfileChoices("Tamaño de letra", MobileTextSize.entries, value.textSize.name, { it.name },
            { if (it == MobileTextSize.Standard) "Estándar" else "Grande" }) { update(value.copy(textSize = it)) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Movimiento reducido", Modifier.weight(1f))
            Switch(checked = value.reducedMotion, onCheckedChange = { update(value.copy(reducedMotion = it)) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ProfileChoices(
    title: String, items: List<T>, selected: String?, key: (T) -> String?, label: (T) -> String,
    enabled: Boolean = true, image: (@Composable (T) -> Unit)? = null, onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CitizenHeading(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item ->
                FilterChip(selected = selected == key(item), onClick = { onSelect(item) },
                    label = { Text(label(item)) }, enabled = enabled, leadingIcon = image?.let { { it(item) } })
            }
        }
    }
}

@Composable
private fun ProfileError(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}
