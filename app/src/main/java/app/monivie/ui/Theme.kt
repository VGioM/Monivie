package app.monivie.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.monivie.data.Category

@Immutable
data class MvColors(
    val accent: Color,
    val onAccent: Color,
    val background: Color,
    val card: Color,
    val field: Color,
    val separator: Color,
    val text: Color,
    val textSecondary: Color,
    val good: Color,
    val bad: Color,
    val isDark: Boolean,
) {
    fun category(c: Category): Color = when (c) {
        Category.SLEEP -> if (isDark) Color(0xFF9A8CFF) else Color(0xFF6B5BE0)
        Category.HEART -> if (isDark) Color(0xFFFF6B70) else Color(0xFFD8343A)
        Category.BODY -> if (isDark) Color(0xFF45C4B5) else Color(0xFF13897C)
        Category.VITALS -> if (isDark) Color(0xFFF4B04F) else Color(0xFFB86E00)
        Category.ACTIVITY -> if (isDark) Color(0xFF5DD07A) else Color(0xFF248A3D)
        Category.NUTRITION -> if (isDark) Color(0xFF5AA8F5) else Color(0xFF1F6FC0)
    }
}

private val Dark = MvColors(
    accent = Color(0xFFFF5A5F),
    onAccent = Color(0xFF1A0607),
    background = Color(0xFF0E1114),
    card = Color(0xFF181C21),
    field = Color(0xFF232930),
    separator = Color(0xFF262C33),
    text = Color(0xFFF2F4F7),
    textSecondary = Color(0xFF9AA3AE),
    good = Color(0xFF4CD083),
    bad = Color(0xFFFF7A6B),
    isDark = true,
)

private val Light = MvColors(
    accent = Color(0xFFD8343A),
    onAccent = Color(0xFFFFFFFF),
    background = Color(0xFFF3F4F6),
    card = Color(0xFFFFFFFF),
    field = Color(0xFFECEEF1),
    separator = Color(0xFFE1E4E8),
    text = Color(0xFF14171A),
    textSecondary = Color(0xFF5F6670),
    good = Color(0xFF1E8E4F),
    bad = Color(0xFFC9372C),
    isDark = false,
)

val LocalMv = staticCompositionLocalOf { Dark }

private fun MvColors.toMaterial(): ColorScheme =
    if (isDark) darkColorScheme(
        primary = accent, onPrimary = onAccent, background = background, onBackground = text,
        surface = card, onSurface = text, surfaceVariant = field, onSurfaceVariant = textSecondary,
        outline = separator, surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = field,
        secondaryContainer = field, onSecondaryContainer = text,
    ) else lightColorScheme(
        primary = accent, onPrimary = onAccent, background = background, onBackground = text,
        surface = card, onSurface = text, surfaceVariant = field, onSurfaceVariant = textSecondary,
        outline = separator, surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = field,
        secondaryContainer = field, onSecondaryContainer = text,
    )

private val MvType = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

/** [mode] : 0 = système, 1 = clair, 2 = sombre. */
@Composable
fun MonivieTheme(mode: Int = 0, content: @Composable () -> Unit) {
    val dark = when (mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val colors = if (dark) Dark else Light
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalMv provides colors) {
        MaterialTheme(colorScheme = colors.toMaterial(), typography = MvType, content = content)
    }
}

object Palette {
    val colors: MvColors @Composable get() = LocalMv.current
}
