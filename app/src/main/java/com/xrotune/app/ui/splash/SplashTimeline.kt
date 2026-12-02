package com.xrotune.app.ui.splash

/**
 * Single source of truth for the intro timeline. Everything in SplashView is driven by
 * this one clock, so the seven scenes can never drift apart.
 */
object SplashTimeline {
    const val DURATION_MS = 3000L

    const val AWAKEN_END = 0.40f
    const val STREAK_START = 0.40f
    const val IMPACT = 0.90f
    const val LOGO_END = 1.45f
    const val RINGS_START = 1.45f
    const val RINGS_END = 1.90f
    const val BRAND_START = 1.90f
    const val HOLD_START = 2.40f
    const val FILL_START = 2.72f
    const val HOLE_START = 2.86f
    const val END = 3.00f
}
