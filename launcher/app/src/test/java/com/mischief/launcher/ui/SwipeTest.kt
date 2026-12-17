package com.mischief.launcher.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeTest {
    @Test
    fun aQuickShortFlickOpensTheDrawer() {
        assertTrue(isDrawerFlick(distancePx = 120f, velocityPx = 3000f, minDistancePx = 100f, minVelocityPx = 2300f))
    }

    @Test
    fun slowOrTinyDragsDoNot() {
        assertFalse(isDrawerFlick(distancePx = 300f, velocityPx = 800f, minDistancePx = 100f, minVelocityPx = 2300f))
        assertFalse(isDrawerFlick(distancePx = 30f, velocityPx = 5000f, minDistancePx = 100f, minVelocityPx = 2300f))
        assertFalse(isDrawerFlick(distancePx = 200f, velocityPx = -4000f, minDistancePx = 100f, minVelocityPx = 2300f))
    }
}
