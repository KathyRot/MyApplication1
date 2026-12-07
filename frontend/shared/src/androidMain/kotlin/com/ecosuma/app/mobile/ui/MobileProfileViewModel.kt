package com.ecosuma.app.mobile.ui

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobileCitizenResult
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.domain.AccessoryCategory
import com.ecosuma.app.mobile.domain.EcoPersonajeCatalog
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.ecosuma.app.mobile.domain.MobileProfileUseCase
import com.ecosuma.app.mobile.domain.MobileUserProfile
import com.ecosuma.app.mobile.domain.OutfitItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class CustomizationSync {
    Ready, CheckingConflict, CheckingSave, ReviewConflict, ReviewUncertain
}

internal data class MobileProfileState(
    val profile: MobileCitizenLoad<MobileUserProfile> = MobileCitizenLoad(),
    val customization: MobileCitizenLoad<MobileCustomization> = MobileCitizenLoad(),
    val draft: MobileCustomization? = null,
    val customizationSync: CustomizationSync = CustomizationSync.Ready,
    val savingCustomization: Boolean = false,
    val customizationMessage: String? = null,
    val savingProfile: Boolean = false,
    val profileMessage: String? = null,
    val changingPassword: Boolean = false,
    val passwordMessage: String? = null,
    val passwordChanged: Boolean = false
)

@MainThread
internal class MobileProfileViewModel(
    private val profile: MobileProfileUseCase,
    private val sessions: MobileSessionManager,
    private val session: MobileSessionManager.Credentials,
    private val onPasswordChanged: () -> Unit = {},
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val requests = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private val mutableState = MutableStateFlow(MobileProfileState())
    val state = mutableState.asStateFlow()
    private var wardrobeSnapshot: MobileCustomization? = null

    init {
        viewModelScope.launch {
            sessions.activeCredentials.collect {
                if (it !== session) {
                    requests.cancel()
                    clear()
                }
            }
        }
    }

    fun loadProfile(force: Boolean = false) {
        val current = state.value
        if (!profile.isSessionCurrent() || current.profile.loading || current.savingProfile ||
            (!force && (current.profile.content != null || current.profile.failure != null))
        ) return
        mutableState.update { it.copy(profile = it.profile.copy(loading = true, failure = null)) }
        requests.launch { fetchProfile() }
    }

    private suspend fun fetchProfile() {
        val result = profile.getProfile()
        if (!profile.isSessionCurrent()) return
        mutableState.update {
            it.copy(profile = when (result) {
                is MobileCitizenResult.Success -> MobileCitizenLoad(content = result.value)
                is Failure -> MobileCitizenLoad(content = it.profile.content, failure = result)
            })
        }
    }

    fun saveProfile(firstName: String, lastName: String, phone: String?, colonia: String?, onSaved: () -> Unit) {
        val current = state.value
        if (!profile.isSessionCurrent() || current.profile.content == null ||
            current.profile.loading || current.savingProfile
        ) return
        mutableState.update { it.copy(savingProfile = true, profileMessage = null) }
        requests.launch {
            val result = profile.updateProfile(firstName, lastName, phone, colonia)
            if (!profile.isSessionCurrent()) return@launch
            if (result is MobileCitizenResult.Success) {
                val confirmed = state.value.profile.content
                mutableState.update {
                    it.copy(profile = MobileCitizenLoad(confirmed?.copy(
                        firstName = firstName.trim(),
                        lastName = lastName.trim(),
                        fullName = "${firstName.trim()} ${lastName.trim()}",
                        phone = phone?.trim()?.takeIf(String::isNotEmpty),
                        colonia = colonia?.trim() ?: confirmed.colonia
                    )), profileMessage = "Perfil guardado.")
                }
                fetchProfile()
                if (!profile.isSessionCurrent()) return@launch
                mutableState.update { it.copy(savingProfile = false) }
                onSaved()
            } else {
                mutableState.update { it.copy(savingProfile = false, profileMessage = mutationFailure(result)) }
            }
        }
    }

    fun changePassword(current: String, password: String, confirmation: String) {
        if (!profile.isSessionCurrent() || state.value.changingPassword || state.value.passwordChanged) return
        mutableState.update { it.copy(changingPassword = true, passwordMessage = null) }
        requests.launch {
            val result = profile.changePassword(current, password, confirmation)
            if (!profile.isSessionCurrent()) return@launch
            val success = result is MobileCitizenResult.Success
            val message = when (result) {
                is MobileCitizenResult.Success -> "Contraseña actualizada."
                Failure.Forbidden -> "La contraseña actual es incorrecta."
                else -> mutationFailure(result)
            }
            mutableState.update { it.copy(changingPassword = false, passwordChanged = success, passwordMessage = message) }
            if (success) {
                onPasswordChanged()
                sessions.invalidateIfCurrent(session)
            }
        }
    }

    fun clearPasswordFeedback() {
        mutableState.update { it.copy(passwordMessage = null, passwordChanged = false) }
    }

    fun loadCustomization(force: Boolean = false) {
        val current = state.value
        val load = current.customization
        if (!profile.isSessionCurrent() || current.savingCustomization || load.loading ||
            (!force && (load.content != null || load.failure != null))
        ) return
        mutableState.update { it.copy(customization = load.copy(loading = true, failure = null)) }
        requests.launch { fetchCustomization() }
    }

    private suspend fun fetchCustomization(attempted: MobileCustomization? = null) {
        val result = profile.getCustomization()
        if (!profile.isSessionCurrent()) return
        mutableState.update { current ->
            when (result) {
                is Failure -> current.copy(customization = current.customization.copy(loading = false, failure = result))
                is MobileCitizenResult.Success -> {
                    val saved = result.value
                    val draft = current.draft
                    when (current.customizationSync) {
                        CustomizationSync.CheckingConflict -> current.copy(
                            customization = MobileCitizenLoad(saved),
                            customizationSync = CustomizationSync.ReviewConflict,
                            customizationMessage = "El EcoPersonaje cambió en otro dispositivo. Revisa ambas versiones antes de guardar."
                        )
                        CustomizationSync.CheckingSave -> {
                            val pending = attempted ?: draft
                            val matched = pending != null && saved.revision > pending.revision &&
                                saved.sameSettings(pending)
                            current.copy(
                                customization = MobileCitizenLoad(saved),
                                draft = if (matched) saved else draft,
                                customizationSync = if (matched) CustomizationSync.Ready else CustomizationSync.ReviewUncertain,
                                customizationMessage = if (matched) "EcoPersonaje guardado."
                                else "No se pudo confirmar el guardado. Revisa la versión actual antes de volver a guardar."
                            )
                        }
                        else -> current.copy(
                            customization = MobileCitizenLoad(saved),
                            draft = if (draft == current.customization.content || draft == null) saved else draft
                        )
                    }
                }
            }
        }
    }

    fun edit(transform: (MobileCustomization) -> MobileCustomization) {
        val current = state.value
        val draft = current.draft ?: return
        if (!profile.isSessionCurrent() || current.savingCustomization ||
            current.customizationSync == CustomizationSync.CheckingSave ||
            current.customizationSync == CustomizationSync.CheckingConflict
        ) return
        mutableState.update { it.copy(draft = transform(draft), customizationMessage = null) }
    }

    fun equip(category: AccessoryCategory, id: String?) {
        if (id != null && EcoPersonajeCatalog.accessoryCategory(id) != category) return
        edit { draft ->
            val others = draft.equippedIds.filter { EcoPersonajeCatalog.accessoryCategory(it) != category }
            draft.copy(equippedIds = if (id == null) others else others + id)
        }
    }

    fun applyOutfit(outfit: OutfitItem) = edit {
        it.copy(equippedIds = outfit.equippedIds, outfitId = outfit.id)
    }

    fun restoreDefaults() = edit { EcoPersonajeCatalog.DEFAULT_CUSTOMIZATION.copy(revision = it.revision) }

    fun beginWardrobe() { wardrobeSnapshot = state.value.draft }

    fun endWardrobe() {
        val snapshot = wardrobeSnapshot
        wardrobeSnapshot = null
        if (snapshot != null && state.value.customizationSync == CustomizationSync.Ready) {
            edit { snapshot }
        }
    }

    fun reloadServerCustomization() {
        val current = state.value
        if (!profile.isSessionCurrent() || current.savingCustomization ||
            (current.customizationSync !in setOf(CustomizationSync.ReviewConflict, CustomizationSync.ReviewUncertain) &&
                current.draft?.revision == current.customization.content?.revision)
        ) return
        val server = current.customization.content ?: return
        wardrobeSnapshot = server
        mutableState.update { it.copy(draft = server, customizationSync = CustomizationSync.Ready, customizationMessage = null) }
    }

    fun saveCustomization(confirmReviewed: Boolean = false) {
        val current = state.value
        val draft = current.draft ?: return
        val server = current.customization.content ?: return
        if (!profile.isSessionCurrent() || current.savingCustomization || current.customization.loading ||
            current.customizationSync == CustomizationSync.CheckingSave ||
            current.customizationSync == CustomizationSync.CheckingConflict ||
            ((current.customizationSync != CustomizationSync.Ready || draft.revision != server.revision) && !confirmReviewed)
        ) return
        val expected = if (confirmReviewed) server.revision else draft.revision
        val attempted = draft.copy(name = draft.name?.trim()?.takeIf(String::isNotEmpty), revision = expected)
        if (attempted.name?.let { it.codePointCount(0, it.length) > 28 } == true) return
        mutableState.update { it.copy(savingCustomization = true, customizationMessage = null) }
        requests.launch {
            val result = profile.updateCustomization(attempted, expected)
            if (!profile.isSessionCurrent()) return@launch
            when (result) {
                is MobileCitizenResult.Success -> {
                    wardrobeSnapshot = result.value
                    mutableState.update {
                        it.copy(customization = MobileCitizenLoad(result.value), draft = result.value,
                            customizationSync = CustomizationSync.Ready, customizationMessage = "EcoPersonaje guardado.")
                    }
                }
                else -> {
                    val conflict = result == Failure.Conflict
                    mutableState.update {
                        it.copy(
                            draft = draft.copy(revision = expected),
                            customization = it.customization.copy(loading = true, failure = null),
                            customizationSync = if (conflict) CustomizationSync.CheckingConflict else CustomizationSync.CheckingSave,
                            customizationMessage = if (conflict) "Consultando la versión del otro dispositivo…"
                            else "Verificando el resultado del guardado…"
                        )
                    }
                    fetchCustomization(attempted)
                    if (state.value.customizationSync == CustomizationSync.Ready) {
                        wardrobeSnapshot = state.value.customization.content
                    }
                }
            }
            if (profile.isSessionCurrent()) mutableState.update { it.copy(savingCustomization = false) }
        }
    }

    override fun onCleared() = clear()

    private fun clear() {
        wardrobeSnapshot = null
        mutableState.value = MobileProfileState()
    }

    private fun MobileCustomization.sameSettings(other: MobileCustomization): Boolean =
        copy(name = name?.trim()?.takeIf(String::isNotEmpty), equippedIds = equippedIds.sorted(), revision = 0) ==
            other.copy(name = other.name?.trim()?.takeIf(String::isNotEmpty), equippedIds = other.equippedIds.sorted(), revision = 0)

    private fun mutationFailure(result: MobileCitizenResult<*>): String = when (result) {
        Failure.Conflict -> "La actualización entró en conflicto. Actualiza la pantalla antes de volver a intentarlo."
        Failure.Connection, Failure.Server, Failure.Incompatible -> "No se pudo confirmar la actualización."
        else -> "No se pudo realizar la actualización."
    }
}
