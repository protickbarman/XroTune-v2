package com.xrotune.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * XroTune fixed pure-black palette with warm orange accent.
 * Light / system themes are intentionally removed — the app always runs on black.
 *
 * Accent family (still named green* for call-site compatibility):
 *   green       = primary orange
 *   greenPressed / greenBright / greenDeep = pressed / bright / deep variants
 */
@Immutable
data class EncoreColors(
    val base: Color,
    val tinted: Color,
    val elevated: Color,
    val contrasting: Color,
    val card: Color,
    val placeholder: Color,
    val green: Color,
    val greenPressed: Color,
    val greenBright: Color,
    val greenDeep: Color,
    val onGreen: Color,
    val textPrimary: Color,
    val textSubdued: Color,
    val divider: Color,
    val scrim: Color,
    val error: Color,
    val warning: Color,
    val isDark: Boolean
)

/** Pure black base + warm orange accent. Only palette used by the app. */
val EncoreBlackOrange = EncoreColors(
    base = Color(0xFF000000),
    tinted = Color(0xFF0A0A0A),
    elevated = Color(0xFF121212),
    contrasting = Color(0xFF1A1A1A),
    card = Color(0xFF222222),
    placeholder = Color(0xFF333333),
    // Orange accent family
    green = Color(0xFFFF6B00),          // primary orange
    greenPressed = Color(0xFFE55A00),   // pressed
    greenBright = Color(0xFFFF8C33),    // bright / hover
    greenDeep = Color(0xFFCC5500),      // deep / container
    onGreen = Color(0xFF000000),
    textPrimary = Color(0xFFFFFFFF),
    textSubdued = Color(0xFFA0A0A0),
    divider = Color(0xFF1F1F1F),
    scrim = Color(0xE6000000),
    error = Color(0xFFFF3B30),
    warning = Color(0xFFFFB020),
    isDark = true
)

// Keep old names as aliases so any leftover references compile cleanly
val EncoreAmoled = EncoreBlackOrange
val EncoreDark = EncoreBlackOrange
val EncoreLight = EncoreBlackOrange

val LocalEncore = staticCompositionLocalOf { EncoreBlackOrange }

object Encore {
    val colors: EncoreColors
        @Composable
        @ReadOnlyComposable
        get() = LocalEncore.current
}
