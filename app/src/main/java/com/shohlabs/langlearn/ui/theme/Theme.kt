package com.shohlabs.langlearn.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.ui.responsive.ProvideResponsiveLayout

// ZABONOMUZ v2 neutral editorial brand tokens (mirrors shared/spec/design-tokens.json).
// Green and red are reserved strictly for answer/error feedback.
val BrandPrimary = Color(0xFF11698E)
val BrandPrimaryDark = Color(0xFF7CC8E8)
val BrandSecondary = Color(0xFF6B5CA5)
val BrandSecondaryDark = Color(0xFFC9BFFF)
val BrandAccentAmber = Color(0xFFE8A33D)
val BrandAccentAmberDark = Color(0xFFFFC876)

val BrandBackgroundLight = Color(0xFFFAF8F5)
val BrandTextLight = Color(0xFF22242A)
val BrandSubtextLight = Color(0xFF5F6370)
val BrandOutlineLight = Color(0xFFD8DCE3)

val BrandBackgroundDark = Color(0xFF121316)
val BrandSurfaceDark = Color(0xFF1C1D21)
val BrandTextDark = Color(0xFFF1F1F4)
val BrandSubtextDark = Color(0xFFB5B8C2)
val BrandOutlineDark = Color(0xFF343741)

// Backward-compatible aliases referenced by existing screens
val BrandGreen = BrandPrimary
val BrandGreenDark = BrandPrimaryDark

@Immutable
data class ExtendedColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val accentAmber: Color,
    val accentContainer: Color,
)

private val LightExtendedColors = ExtendedColors(
    success = Color(0xFF1E8E3E),
    onSuccess = Color.White,
    successContainer = Color(0xFFDCF5E3),
    error = Color(0xFFC5221F),
    onError = Color.White,
    errorContainer = Color(0xFFFCE5E4),
    warning = Color(0xFF9A5B00),
    warningContainer = Color(0xFFFFF1D6),
    accentAmber = BrandAccentAmber,
    accentContainer = Color(0xFFFFF0D4),
)

private val DarkExtendedColors = ExtendedColors(
    success = Color(0xFF6DD58C),
    onSuccess = Color(0xFF053313),
    successContainer = Color(0xFF0E4C21),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4C0604),
    errorContainer = Color(0xFF6B110E),
    warning = Color(0xFFFFB95C),
    warningContainer = Color(0xFF5A3400),
    accentAmber = BrandAccentAmberDark,
    accentContainer = Color(0xFF543500),
)

val LocalExtendedColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColors = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4EEF9),
    onPrimaryContainer = Color(0xFF062B3C),
    secondary = BrandSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAE5F9),
    onSecondaryContainer = Color(0xFF231946),
    tertiary = BrandAccentAmber,
    onTertiary = Color(0xFF2A1800),
    tertiaryContainer = Color(0xFFFFF0D4),
    onTertiaryContainer = Color(0xFF382100),
    error = Color(0xFFC5221F),
    onError = Color.White,
    errorContainer = Color(0xFFFCE5E4),
    onErrorContainer = Color(0xFF4C0706),
    background = BrandBackgroundLight,
    onBackground = BrandTextLight,
    surface = BrandBackgroundLight,
    onSurface = BrandTextLight,
    surfaceVariant = Color(0xFFF3F0EA),
    onSurfaceVariant = BrandSubtextLight,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F4EE),
    surfaceContainer = Color(0xFFF3F0EA),
    surfaceContainerHigh = Color(0xFFEAE5DC),
    surfaceContainerHighest = Color(0xFFE2DDD3),
    outline = BrandOutlineLight,
    outlineVariant = Color(0xFFE5E2DA),
)

private val DarkColors = darkColorScheme(
    primary = BrandPrimaryDark,
    onPrimary = Color(0xFF043347),
    primaryContainer = Color(0xFF0A4862),
    onPrimaryContainer = Color(0xFFCBEBFB),
    secondary = BrandSecondaryDark,
    onSecondary = Color(0xFF2B1E5C),
    secondaryContainer = Color(0xFF3B3163),
    onSecondaryContainer = Color(0xFFE9E3FF),
    tertiary = BrandAccentAmberDark,
    onTertiary = Color(0xFF3D2400),
    tertiaryContainer = Color(0xFF543500),
    onTertiaryContainer = Color(0xFFFFE6C0),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF4C0604),
    errorContainer = Color(0xFF6B110E),
    onErrorContainer = Color(0xFFFFDAD6),
    background = BrandBackgroundDark,
    onBackground = BrandTextDark,
    surface = BrandBackgroundDark,
    onSurface = BrandTextDark,
    surfaceVariant = Color(0xFF23252B),
    onSurfaceVariant = BrandSubtextDark,
    surfaceContainerLowest = Color(0xFF17181C),
    surfaceContainerLow = BrandSurfaceDark,
    surfaceContainer = Color(0xFF23252B),
    surfaceContainerHigh = Color(0xFF2B2D35),
    surfaceContainerHighest = Color(0xFF343741),
    outline = BrandOutlineDark,
    outlineVariant = Color(0xFF2B2D35),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.25.sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
)

/** Scalable language chip colors (never conflict with green success or red error). */
@Immutable
data class LanguageColors(
    val tajik: Color,
    val russian: Color,
    val english: Color,
    val uzbek: Color,
) {
    fun of(language: Language): Color = when (language) {
        Language.TAJIK -> tajik
        Language.RUSSIAN -> russian
        Language.ENGLISH -> english
        Language.UZBEK -> uzbek
    }
}

private val LightLanguageColors = LanguageColors(
    tajik = Color(0xFF0E7490),
    russian = Color(0xFF7C3AED),
    english = Color(0xFF1D4ED8),
    uzbek = Color(0xFFB45309),
)
private val DarkLanguageColors = LanguageColors(
    tajik = Color(0xFF67E8F9),
    russian = Color(0xFFC4B5FD),
    english = Color(0xFF93C5FD),
    uzbek = Color(0xFFFCD34D),
)

val LocalLanguageColors = staticCompositionLocalOf { LightLanguageColors }

@Composable
fun TajikDictionaryTheme(
    themeSetting: ThemeSetting = ThemeSetting.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeSetting) {
        ThemeSetting.SYSTEM -> isSystemInDarkTheme()
        ThemeSetting.LIGHT -> false
        ThemeSetting.DARK -> true
    }
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> DarkColors
        else -> LightColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalLanguageColors provides if (dark) DarkLanguageColors else LightLanguageColors,
        LocalExtendedColors provides if (dark) DarkExtendedColors else LightExtendedColors,
    ) {
        ProvideResponsiveLayout {
            MaterialTheme(
                colorScheme = colors,
                typography = AppTypography,
                shapes = AppShapes,
                content = content,
            )
        }
    }
}
