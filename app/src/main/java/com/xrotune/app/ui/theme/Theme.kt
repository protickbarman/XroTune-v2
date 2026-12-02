package com.xrotune.app.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.xrotune.app.ui.components.NoRippleIndication

private fun blackOrangeScheme(c: EncoreColors) = darkColorScheme(
    primary = c.green,
    onPrimary = c.onGreen,
    primaryContainer = c.greenDeep,
    onPrimaryContainer = c.greenBright,
    secondary = c.green,
    onSecondary = c.onGreen,
    secondaryContainer = c.contrasting,
    onSecondaryContainer = c.textPrimary,
    tertiary = c.greenBright,
    onTertiary = c.onGreen,
    background = c.base,
    onBackground = c.textPrimary,
    surface = c.base,
    onSurface = c.textPrimary,
    surfaceVariant = c.tinted,
    onSurfaceVariant = c.textSubdued,
    surfaceContainer = c.elevated,
    surfaceContainerHigh = c.contrasting,
    surfaceContainerHighest = c.card,
    outline = c.divider,
    outlineVariant = c.divider,
    scrim = c.scrim,
    error = c.error,
    onError = c.textPrimary
)

/**
 * XroTune always uses pure black + orange. Light / system themes are disabled.
 * [amoledBlack] and [darkTheme] are kept only for call-site compatibility and are ignored.
 */
@Composable
fun XroTuneTheme(
    darkTheme: Boolean = true,
    amoledBlack: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = EncoreBlackOrange

    CompositionLocalProvider(
        LocalEncore provides palette,
        LocalIndication provides NoRippleIndication
    ) {
        MaterialTheme(
            colorScheme = blackOrangeScheme(palette),
            typography = XroTuneTypography,
            shapes = EncoreShapes,
            content = content
        )
    }
}
