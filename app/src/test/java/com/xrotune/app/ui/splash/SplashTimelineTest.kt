package com.xrotune.app.ui.splash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashTimelineTest {

    @Test
    fun introIsExactlyThreeSeconds() {
        assertEquals(3000L, SplashTimeline.DURATION_MS)
        assertEquals(3.0f, SplashTimeline.END, 0.0001f)
    }

    @Test
    fun scenesAreOrdered() {
        val marks = listOf(
            SplashTimeline.AWAKEN_END,
            SplashTimeline.STREAK_START,
            SplashTimeline.IMPACT,
            SplashTimeline.LOGO_END,
            SplashTimeline.RINGS_START,
            SplashTimeline.RINGS_END,
            SplashTimeline.BRAND_START,
            SplashTimeline.HOLD_START,
            SplashTimeline.FILL_START,
            SplashTimeline.HOLE_START,
            SplashTimeline.END
        )
        marks.zipWithNext().forEach { (a, b) ->
            assertTrue("scene marks must not go backwards: $a -> $b", a <= b)
        }
    }

    @Test
    fun irisFinishesBeforeTheClockStops() {
        assertTrue(SplashTimeline.FILL_START < SplashTimeline.HOLE_START)
        assertTrue(SplashTimeline.HOLE_START < SplashTimeline.END)
    }
}
