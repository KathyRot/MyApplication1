package com.ecosuma.app.mobile.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class MobileAppearance(
    val mode: MobileThemeMode = MobileThemeMode.System,
    val accent: MobileAccent = MobileAccent.Forest,
    val textSize: MobileTextSize = MobileTextSize.Standard,
    val reducedMotion: Boolean = false
)

internal class MobileAppearanceStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("ecosuma_appearance", Context.MODE_PRIVATE))

    private val mutableState = MutableStateFlow(MobileAppearance(
        mode = enumValue(preferences.getString("theme", null), MobileThemeMode.System),
        accent = enumValue(preferences.getString("accent", null), MobileAccent.Forest),
        textSize = enumValue(preferences.getString("text_size", null), MobileTextSize.Standard),
        reducedMotion = preferences.getBoolean("reduced_motion", false)
    ))
    val state = mutableState.asStateFlow()

    fun update(value: MobileAppearance) {
        preferences.edit()
            .putString("theme", value.mode.name)
            .putString("accent", value.accent.name)
            .putString("text_size", value.textSize.name)
            .putBoolean("reduced_motion", value.reducedMotion)
            .apply()
        mutableState.value = value
    }

    private inline fun <reified E : Enum<E>> enumValue(value: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == value } ?: fallback
}
