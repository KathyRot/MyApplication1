package com.ecosuma.app.mobile.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MobileThemeTest {
    @Test
    fun resolvesSystemAndExplicitModes() {
        assertFalse(MobileThemeMode.System.isDark(false))
        assertTrue(MobileThemeMode.System.isDark(true))
        assertFalse(MobileThemeMode.Light.isDark(true))
        assertTrue(MobileThemeMode.Dark.isDark(false))
    }

    @Test
    fun preservesAuditedInstitutionalColors() {
        val light = mobileColorScheme(false, MobileAccent.Forest)
        val dark = mobileColorScheme(true, MobileAccent.Forest)
        assertEquals(Color(0xFFF7F6EF), light.background)
        assertEquals(Color.White, light.surface)
        assertEquals(Color(0xFF18362A), light.onSurface)
        assertEquals(Color(0xFF174A36), light.primary)
        assertEquals(Color(0xFF297A54), light.secondary)
        assertEquals(Color(0xFF121619), dark.background)
        assertEquals(Color(0xFF1E2529), dark.surface)
        assertEquals(Color(0xFF2B353B), dark.surfaceVariant)
        assertEquals(Color(0xFFEAF0ED), dark.onSurface)
        assertEquals(Color(0xFF75C99A), dark.primary)
    }

    @Test
    fun checksTextAndControlContrastForEveryModeAndAccent() {
        for (dark in listOf(false, true)) {
            for (accent in MobileAccent.entries) {
                val c = mobileColorScheme(dark, accent)
                val labelPairs = listOf(
                    c.onBackground to c.background,
                    c.onSurface to c.surface,
                    c.onSurface to c.surfaceVariant,
                    c.onSurfaceVariant to c.surface,
                    c.onSurfaceVariant to c.surfaceVariant,
                    c.onPrimary to c.primary,
                    c.onPrimaryContainer to c.primaryContainer,
                    c.onSecondary to c.secondary,
                    c.onSecondaryContainer to c.secondaryContainer,
                    c.onTertiary to c.tertiary,
                    c.onTertiaryContainer to c.tertiaryContainer,
                    c.onError to c.error,
                    c.onErrorContainer to c.errorContainer,
                    c.inverseOnSurface to c.inverseSurface,
                    c.inversePrimary to c.inverseSurface,
                    c.onPrimaryFixed to c.primaryFixedDim,
                    c.onSecondaryFixed to c.secondaryFixedDim,
                    c.onTertiaryFixed to c.tertiaryFixedDim
                )
                for ((foreground, background) in labelPairs) {
                    assertContrast(foreground, background, 4.5f, "$accent dark=$dark text")
                }
                for (surface in listOf(c.background, c.surface, c.surfaceVariant)) {
                    assertContrast(c.outline, surface, 3f, "$accent dark=$dark outline")
                    assertContrast(c.secondary, surface, 3f, "$accent dark=$dark focus")
                    assertContrast(c.primary, surface, 3f, "$accent dark=$dark action")
                }
            }
        }
    }

    @Test
    fun keepsOperationalColorsAndChecksSemanticContrast() {
        for (dark in listOf(false, true)) {
            val semantic = mobileSemanticColors(dark)
            assertEquals(Color(0xFFF3CD71), semantic.pending)
            assertEquals(Color(0xFFA82020), semantic.rejected)
            assertContrast(semantic.onPending, semantic.pending, 4.5f, "pending")
            assertContrast(semantic.onRejected, semantic.rejected, 4.5f, "rejected")
            for (accent in MobileAccent.entries) {
                val scheme = mobileColorScheme(dark, accent)
                assertEquals(semantic.error, scheme.error)
                for (foreground in listOf(semantic.success, semantic.warning, semantic.error, semantic.information)) {
                    assertContrast(foreground, scheme.surface, 4.5f, "semantic dark=$dark")
                }
            }
        }
    }

    @Test
    fun appliesOptionalTextScalingInSp() {
        val standard = mobileTypography(MobileTextSize.Standard)
        val large = mobileTypography(MobileTextSize.Large)
        assertEquals(FontFamily.SansSerif, standard.bodyLarge.fontFamily)
        assertEquals(16f, standard.bodyLarge.fontSize.value)
        assertTrue(standard.bodyLarge.fontSize.isSp)
        assertEquals(18.4f, large.bodyLarge.fontSize.value, 0.01f)
        assertEquals(27.6f, large.bodyLarge.lineHeight.value, 0.01f)
    }

    private fun assertContrast(foreground: Color, background: Color, minimum: Float, label: String) {
        val first = foreground.luminance()
        val second = background.luminance()
        val ratio = (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
        assertTrue(ratio >= minimum, "$label: $foreground on $background = $ratio, minimum $minimum")
    }
}
