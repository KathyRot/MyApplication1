package com.ecosuma.app.mobile.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Valores confirmados en la auditoría.
private val LightBackground = Color(0xFFF7F6EF)
private val LightText = Color(0xFF18362A)
private val LightAction = Color(0xFF174A36)
private val LightFocus = Color(0xFF297A54)
private val DarkBackground = Color(0xFF121619)
private val DarkSurface = Color(0xFF1E2529)
private val DarkControl = Color(0xFF2B353B)
private val DarkText = Color(0xFFEAF0ED)
private val DarkFocus = Color(0xFF75C99A)
private val Pending = Color(0xFFF3CD71)
private val Rejected = Color(0xFFA82020)

enum class MobileAccent(
    val brandColor: Color,
    internal val darkAction: Color,
    internal val lightContainer: Color,
    internal val darkContainer: Color
) {
    // El primer valor de cada opción proviene de la auditoría.
    Forest(Color(0xFF24533A), DarkFocus, Color(0xFFD9EDDF), Color(0xFF24533A)),
    Blue(Color(0xFF28576C), Color(0xFF8AC1DC), Color(0xFFD9EEF7), Color(0xFF244A5C)),
    Lavender(Color(0xFF624986), Color(0xFFC7ACEA), Color(0xFFF0E5FA), Color(0xFF503A6D)),
    Terracotta(Color(0xFF8B4735), Color(0xFFF0AE9C), Color(0xFFF9E4DB), Color(0xFF6A392D))
}

@Immutable
data class MobileSemanticColors(
    val success: Color,
    val warning: Color,
    val error: Color,
    val information: Color,
    val pending: Color,
    val onPending: Color,
    val rejected: Color,
    val onRejected: Color
)

/** Acompaña los estados con texto o con un icono que tenga una etiqueta accesible. */
val mobileStatusColors: MobileSemanticColors
    @Composable @ReadOnlyComposable get() = LocalMobileSemanticColors.current

private val LightSemanticColors = MobileSemanticColors(
    success = Color(0xFF1F6B43),
    warning = Color(0xFF684900),
    error = Rejected,
    information = Color(0xFF245C83),
    pending = Pending,
    onPending = Color(0xFF3E2B06),
    rejected = Rejected,
    onRejected = Color.White
)

private val DarkSemanticColors = LightSemanticColors.copy(
    success = Color(0xFF8AD7A8),
    warning = Pending,
    error = Color(0xFFFFB4AB),
    information = Color(0xFF91CBF0)
)

internal val LocalMobileSemanticColors = staticCompositionLocalOf { LightSemanticColors }

internal fun mobileSemanticColors(dark: Boolean): MobileSemanticColors =
    if (dark) DarkSemanticColors else LightSemanticColors

private val LightScheme = lightColorScheme(
    background = LightBackground,
    onBackground = LightText,
    surface = Color.White,
    onSurface = LightText,
    surfaceVariant = Color(0xFFE7EDE7),
    onSurfaceVariant = Color(0xFF51685B),
    outline = Color(0xFF61766A),
    outlineVariant = Color(0xFFC3D0C6),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDCE4DD),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F8F3),
    surfaceContainer = Color(0xFFEDF1EB),
    surfaceContainerHigh = Color(0xFFE6ECE5),
    surfaceContainerHighest = Color(0xFFE0E8E0),
    inverseSurface = DarkSurface,
    inverseOnSurface = DarkText,
    error = LightSemanticColors.error,
    onError = Color.White,
    errorContainer = Color(0xFFFFE3DE),
    onErrorContainer = Color(0xFF6F1919)
)

private val DarkScheme = darkColorScheme(
    background = DarkBackground,
    onBackground = DarkText,
    surface = DarkSurface,
    onSurface = DarkText,
    surfaceVariant = DarkControl,
    onSurfaceVariant = Color(0xFFA9BDB1),
    outline = Color(0xFF8DA399),
    outlineVariant = Color(0xFF42544E),
    surfaceBright = Color(0xFF354147),
    surfaceDim = DarkBackground,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = Color(0xFF181E22),
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = Color(0xFF242C31),
    surfaceContainerHighest = DarkControl,
    inverseSurface = Color.White,
    inverseOnSurface = LightText,
    error = DarkSemanticColors.error,
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF70201D),
    onErrorContainer = Color(0xFFFFDAD4)
)

internal fun mobileColorScheme(dark: Boolean, accent: MobileAccent): ColorScheme {
    val base = if (dark) DarkScheme else LightScheme
    val lightAction = if (accent == MobileAccent.Forest) LightAction else accent.brandColor
    val action = if (dark) accent.darkAction else lightAction
    val focus = if (!dark && accent == MobileAccent.Forest) LightFocus else action
    val onAction = if (dark) DarkBackground else Color.White
    val container = if (dark) accent.darkContainer else accent.lightContainer
    val onContainer = if (dark) DarkText else LightText
    return base.copy(
        primary = action,
        onPrimary = onAction,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        inversePrimary = if (dark) lightAction else accent.darkAction,
        secondary = focus,
        onSecondary = onAction,
        secondaryContainer = container,
        onSecondaryContainer = onContainer,
        tertiary = if (dark) DarkFocus else MobileAccent.Forest.brandColor,
        onTertiary = onAction,
        tertiaryContainer = if (dark) MobileAccent.Forest.darkContainer else MobileAccent.Forest.lightContainer,
        onTertiaryContainer = onContainer,
        surfaceTint = action,
        primaryFixed = accent.lightContainer,
        primaryFixedDim = accent.darkAction,
        onPrimaryFixed = LightText,
        onPrimaryFixedVariant = LightText,
        secondaryFixed = accent.lightContainer,
        secondaryFixedDim = accent.darkAction,
        onSecondaryFixed = LightText,
        onSecondaryFixedVariant = LightText,
        tertiaryFixed = MobileAccent.Forest.lightContainer,
        tertiaryFixedDim = DarkFocus,
        onTertiaryFixed = LightText,
        onTertiaryFixedVariant = LightText
    )
}
