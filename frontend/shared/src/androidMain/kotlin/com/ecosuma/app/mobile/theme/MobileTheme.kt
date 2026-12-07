package com.ecosuma.app.mobile.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class MobileThemeMode {
    System, Light, Dark;

    internal fun isDark(systemDark: Boolean): Boolean = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }
}

enum class MobileTextSize(internal val multiplier: Float) {
    Standard(1f), Large(1.15f)
}

object MobileComponentShapes {
    val card = RoundedCornerShape(16.dp)
    val button = CircleShape
    val textField = RoundedCornerShape(12.dp)
    val dialog = RoundedCornerShape(24.dp)

    internal val materialShapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = textField,
        medium = card,
        large = dialog,
        extraLarge = RoundedCornerShape(28.dp)
    )
}

internal fun mobileTypography(textSize: MobileTextSize): Typography {
    val scale = textSize.multiplier
    fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = weight,
        fontSize = (size * scale).sp,
        lineHeight = (line * scale).sp
    )

    return Typography(
        displayLarge = style(52, 60, FontWeight.Bold),
        displayMedium = style(44, 52, FontWeight.Bold),
        displaySmall = style(36, 44, FontWeight.Bold),
        headlineLarge = style(32, 40, FontWeight.Bold),
        headlineMedium = style(28, 36, FontWeight.SemiBold),
        headlineSmall = style(24, 32, FontWeight.SemiBold),
        titleLarge = style(22, 30, FontWeight.SemiBold),
        titleMedium = style(18, 26, FontWeight.SemiBold),
        titleSmall = style(16, 22, FontWeight.Medium),
        bodyLarge = style(16, 24),
        bodyMedium = style(14, 22),
        bodySmall = style(12, 18),
        labelLarge = style(14, 20, FontWeight.SemiBold),
        labelMedium = style(12, 16, FontWeight.Medium),
        labelSmall = style(11, 16, FontWeight.Medium)
    )
}

@Composable
fun MobileTheme(
    mode: MobileThemeMode = MobileThemeMode.System,
    accent: MobileAccent = MobileAccent.Forest,
    textSize: MobileTextSize = MobileTextSize.Standard,
    content: @Composable () -> Unit
) {
    val dark = mode.isDark(isSystemInDarkTheme())
    CompositionLocalProvider(LocalMobileSemanticColors provides mobileSemanticColors(dark)) {
        MaterialTheme(
            colorScheme = mobileColorScheme(dark, accent),
            typography = mobileTypography(textSize),
            shapes = MobileComponentShapes.materialShapes,
            content = content
        )
    }
}
