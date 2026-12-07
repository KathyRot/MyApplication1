package com.ecosuma.app.mobile.theme

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MobileAppearanceStoreTest {
    @Test
    fun persistsAllPreferencesAndRestoresSafeDefaultsForUnknownValues() {
        val values = mutableMapOf<String, Any>()
        val preferences = preferences(values)
        val store = MobileAppearanceStore(preferences)
        assertEquals(MobileAppearance(), store.state.value)
        val updated = MobileAppearance(MobileThemeMode.Dark, MobileAccent.Lavender, MobileTextSize.Large, true)
        store.update(updated)
        assertEquals(updated, store.state.value)
        assertEquals(updated, MobileAppearanceStore(preferences).state.value)
        assertEquals(setOf("theme", "accent", "text_size", "reduced_motion"), values.keys)
        values["theme"] = "future"
        values["accent"] = "future"
        values["text_size"] = "future"
        assertEquals(MobileAppearance(reducedMotion = true), MobileAppearanceStore(preferences).state.value)
    }

    @Test
    fun systemModeHonorsSystemThemeAndLargeTextScalesExistingTypography() {
        assertTrue(MobileThemeMode.System.isDark(true))
        assertFalse(MobileThemeMode.System.isDark(false))
        assertTrue(mobileTypography(MobileTextSize.Large).bodyLarge.fontSize.value >
            mobileTypography(MobileTextSize.Standard).bodyLarge.fontSize.value)
    }

    private fun preferences(values: MutableMap<String, Any>): SharedPreferences {
        val editor = proxy(SharedPreferences.Editor::class.java) { receiver, method, args ->
            when (method) {
                "putString", "putBoolean" -> {
                    values[args[0] as String] = args[1]!!
                    receiver
                }
                "apply" -> null
                else -> error(method)
            }
        }
        return proxy(SharedPreferences::class.java) { _, method, args ->
            when (method) {
                "getString", "getBoolean" -> values[args[0] as String] ?: args[1]
                "edit" -> editor
                else -> error(method)
            }
        }
    }

    private fun <T> proxy(type: Class<T>, call: (Any, String, Array<out Any?>) -> Any?): T =
        requireNotNull(type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { receiver, method, args ->
            call(receiver, method.name, args.orEmpty())
        }))
}
