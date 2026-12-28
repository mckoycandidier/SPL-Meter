package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val ColorTokenHighest = androidx.compose.ui.graphics.Color(0xFF283442)
private val ColorTokenOutlineVariant = androidx.compose.ui.graphics.Color(0xFF1E2732)

private val SplDarkColorScheme = darkColorScheme(
    primary = TealAccent,
    onPrimary = ObsidianBg,
    primaryContainer = EmeraldSoft,
    onPrimaryContainer = TealAccent,
    secondary = SplModerate,
    onSecondary = ObsidianBg,
    secondaryContainer = SplModerateContainer,
    onSecondaryContainer = SplModerate,
    tertiary = SplElevated,
    onTertiary = ObsidianBg,
    error = SplBad,
    onError = InkPrimary,
    errorContainer = SplBadContainer,
    onErrorContainer = SplBad,
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = CharcoalSurface,
    onSurface = InkPrimary,
    surfaceVariant = GraphiteCard,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = CharcoalSurface,
    surfaceContainer = GraphiteCard,
    surfaceContainerHigh = SlateElevated,
    surfaceContainerHighest = ColorTokenHighest,
    outline = HairlineBorder,
    outlineVariant = ColorTokenOutlineVariant,
)

private val SplShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SplMeterTheme(
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = SplDarkColorScheme,
        typography = SplTypography,
        shapes = SplShapes,
        content = content,
    )
}
