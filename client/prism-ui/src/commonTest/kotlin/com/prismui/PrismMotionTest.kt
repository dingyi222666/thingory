package com.prismui

import com.prismui.components.DockSpringState
import com.prismui.components.SegmentedSpringState
import com.prismui.components.switchThumbSizeDp
import com.prismui.glass.lensGlassSeen
import com.prismui.theme.PrismMotion
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrismMotionTest {

    @Test
    fun segmentedSpringLiftsStretchesAndSettles() {
        val state = SegmentedSpringState(initialX = 50f)
        val ratio = 36f / 28f
        val liftDist = 25f * ratio
        val goal = 210f

        var maxLift = 0f
        var maxStretch = 1f
        repeat(180) {
            state.advance(
                dtSeconds = 0.016f,
                goal = goal,
                dragging = false,
                ratio = ratio,
                liftDistanceDp = liftDist,
            )
            if (state.lift > maxLift) maxLift = state.lift
            if (state.stretch > maxStretch) maxStretch = state.stretch
        }

        assertTrue(maxLift > 0.6f, "Long slide should lift the glass lens, got maxLift=$maxLift")
        assertTrue(maxStretch > 1.04f, "Fast slide should stretch the lens horizontally, got maxStretch=$maxStretch")
        assertTrue(state.isSettled(goal, dragging = false, liftDistanceDp = liftDist), "Should settle within ~2.9s")
        assertTrue(abs(state.x - goal) < 0.02f)
    }

    @Test
    fun dockSpringLiftsJellyWobblesAndProjectsFlings() {
        val dock = DockSpringState(initialIndex = 0f)
        dock.pendingLiftRelease = true

        var peakLift = 0f
        var peakJelly = 0f
        repeat(180) {
            dock.advance(
                dtSeconds = 0.016f,
                lensGoal = 2f,
                dragging = false,
                pressed = false,
                stretchGoal = 0f,
            )
            if (dock.lift > peakLift) peakLift = dock.lift
            if (abs(dock.jelly) > peakJelly) peakJelly = abs(dock.jelly)
        }

        assertTrue(peakLift >= 0.97f, "Dock lens should fully lift during tap travel, got $peakLift")
        assertTrue(peakJelly > 0.05f, "Dock lens should wobble with velocity jelly, got $peakJelly")
        assertTrue(dock.isSettled(lensGoal = 2f, dragging = false, pressed = false), "Dock should settle")

        // Fling projection is clamped to +-1 slot from current base
        assertEquals(2, DockSpringState.projectFlingIndex(currentLens = 1.1f, velocitySlotsPerSec = 50f, count = 4))
        assertEquals(0, DockSpringState.projectFlingIndex(currentLens = 1.1f, velocitySlotsPerSec = -50f, count = 4))
    }

    @Test
    fun switchThumbDimensionsMatchUpstreamSpec() {
        val (restW, restH) = switchThumbSizeDp(on = 0f, press = 0f)
        assertEquals(24f, restW, 1e-4f)
        assertEquals(24f, restH, 1e-4f)

        val (midW, midH) = switchThumbSizeDp(on = 0.5f, press = 0f)
        assertEquals(34f, midW, 1e-3f)
        assertEquals(22f, midH, 1e-3f)

        val (heldW, heldH) = switchThumbSizeDp(on = 0f, press = 1f)
        assertEquals(40f, heldW, 1e-4f)
        assertEquals(40f, heldH, 1e-4f)

        val (heldMidW, heldMidH) = switchThumbSizeDp(on = 0.5f, press = 1f)
        assertEquals(50f, heldMidW, 1e-3f)
        assertEquals(38f, heldMidH, 1e-3f)
    }

    @Test
    fun dockRestGeometryStartsAtSelectedSlotAndMirrorsInRtl() {
        val dock = DockSpringState(initialIndex = 2f)
        val ltr = dock.lensRectDp(barWidthDp = 300f, count = 3, rtl = false)
        val rtl = dock.lensRectDp(barWidthDp = 300f, count = 3, rtl = true)
        assertEquals(4f + 2.5f * (292f / 3f), ltr.center.x, 1e-4f)
        assertEquals(300f - ltr.center.x, rtl.center.x, 1e-4f)
        assertEquals(54f, ltr.height, 1e-4f)
        assertEquals(ltr.width, rtl.width, 1e-4f)
        assertEquals(0f, lensGlassSeen(dock.lift))
    }

    @Test
    fun segmentedRestGeometryDoesNotStartAtTheLeftEdge() {
        val state = SegmentedSpringState(initialX = 222f)
        val rect = state.lensRectDp(100f, 44f, 36f, 36f / 28f)
        assertEquals(222f, rect.center.x, 1e-4f)
        assertEquals(22f, rect.center.y, 1e-4f)
        assertEquals(100f, rect.width, 1e-4f)
        assertEquals(36f, rect.height, 1e-4f)
        assertEquals(0f, lensGlassSeen(state.lift))
    }

    @Test
    fun rubberBandAndLensThresholdAreBounded() {
        assertEquals(0f, PrismMotion.rubberBand(0f, 40f), 1e-5f)
        val pos = PrismMotion.rubberBand(1000f, 40f)
        val neg = PrismMotion.rubberBand(-1000f, 40f)
        assertTrue(pos in 30f..40f, "Positive rubber-band should asymptotically approach limit, got $pos")
        assertEquals(-pos, neg, 1e-4f)

        assertEquals(0f, lensGlassSeen(0.002f), 1e-5f)
        assertEquals(0.5f, lensGlassSeen(0.5f), 1e-5f)
        assertEquals(1f, lensGlassSeen(1.4f), 1e-5f)
    }
}
