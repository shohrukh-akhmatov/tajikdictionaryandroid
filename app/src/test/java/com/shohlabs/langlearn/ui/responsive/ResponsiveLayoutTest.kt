package com.shohlabs.langlearn.ui.responsive

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveLayoutTest {

    @Test
    fun narrowPhoneUsesCompactMetricsAndBottomNav() {
        val metrics = computeResponsiveLayoutMetrics(widthDp = 320, heightDp = 640)
        assertEquals(WindowWidthClass.COMPACT, metrics.widthClass)
        assertEquals(WindowHeightClass.MEDIUM, metrics.heightClass)
        assertTrue(metrics.isNarrowPhone)
        assertFalse(metrics.useNavigationRail)
        assertEquals(12.dp, metrics.screenHorizontalPadding)
        assertEquals(12.dp, metrics.cardPadding)
    }

    @Test
    fun standardPhoneUsesCompactMetricsAndBottomNav() {
        val metrics = computeResponsiveLayoutMetrics(widthDp = 390, heightDp = 844)
        assertEquals(WindowWidthClass.COMPACT, metrics.widthClass)
        assertEquals(WindowHeightClass.MEDIUM, metrics.heightClass)
        assertFalse(metrics.isNarrowPhone)
        assertFalse(metrics.useNavigationRail)
        assertEquals(16.dp, metrics.screenHorizontalPadding)
        assertEquals(640.dp, metrics.contentMaxWidth)
    }

    @Test
    fun phoneLandscapeSwitchesToMediumWidthCompactHeightAndNavigationRail() {
        val metrics = computeResponsiveLayoutMetrics(widthDp = 800, heightDp = 360)
        assertEquals(WindowWidthClass.MEDIUM, metrics.widthClass)
        assertEquals(WindowHeightClass.COMPACT, metrics.heightClass)
        assertFalse(metrics.isNarrowPhone)
        assertTrue(metrics.useNavigationRail)
        assertEquals(24.dp, metrics.screenHorizontalPadding)
        assertEquals(720.dp, metrics.contentMaxWidth)
    }

    @Test
    fun tabletUsesExpandedMetricsNavigationRailAndBoundedContentWidth() {
        val metrics = computeResponsiveLayoutMetrics(widthDp = 1024, heightDp = 768)
        assertEquals(WindowWidthClass.EXPANDED, metrics.widthClass)
        assertEquals(WindowHeightClass.MEDIUM, metrics.heightClass)
        assertTrue(metrics.useNavigationRail)
        assertEquals(32.dp, metrics.screenHorizontalPadding)
        assertEquals(880.dp, metrics.contentMaxWidth)
    }
}
