package app.ruslin.glass

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.ruslin.glass.components.HonorSheetMotion
import app.ruslin.glass.components.computeDragHandoffProgress
import app.ruslin.glass.components.computeLiquidButtonTransform
import app.ruslin.glass.components.computeNormalizedFlingVelocity
import app.ruslin.glass.components.computeSheetDragOffset
import app.ruslin.glass.components.computeSheetFrameTransform
import app.ruslin.glass.components.shouldDismissSheet
import app.ruslin.glass.core.CapsuleShape
import app.ruslin.glass.core.ContinuousRoundedRectangle
import app.ruslin.glass.physics.GlassTabGesture
import app.ruslin.glass.theme.RegularGlassAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.tanh

class LiquidGlassCoreTest {

    @Test
    fun capsuleShapeCreatesHalfMinDimensionCornerRadius() {
        val outline = CapsuleShape.createOutline(
            size = Size(200f, 60f),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(1f),
        ) as Outline.Rounded
        assertEquals(30f, outline.roundRect.topLeftCornerRadius.x, 0.001f)
        assertEquals(30f, outline.roundRect.bottomRightCornerRadius.y, 0.001f)
    }

    @Test
    fun continuousRoundedRectangleZeroRadiusFallsBackToRoundedOutline() {
        val zeroA = ContinuousRoundedRectangle(0.dp)
        val zeroB = ContinuousRoundedRectangle(0.dp)
        assertEquals(zeroA, zeroB)
        val outline = zeroA.createOutline(
            size = Size(180f, 120f),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(2f),
        )
        assertTrue(outline is Outline.Rectangle)
    }

    @Test
    fun glassTabGestureRequiresExceedingTouchSlopBeforeDragging() {
        val gesture = GlassTabGesture(downX = 100f, downY = 40f, slop = 16f)
        assertFalse(gesture.move(108f, 44f))
        assertFalse(gesture.dragging)
        assertTrue(gesture.move(120f, 40f))
        assertTrue(gesture.dragging)
    }

    @Test
    fun regularGlassAppearanceHolds700MsAfterTouchRelease() {
        val appearance = RegularGlassAppearance(initialDark = false)
        appearance.setTouching(true, nowMillis = 1_000L)
        assertEquals(0L, appearance.remainingHold(1_000L))
        appearance.setTouching(false, nowMillis = 1_200L)
        assertEquals(700L, appearance.remainingHold(1_200L))
        assertEquals(200L, appearance.remainingHold(1_700L))
        assertEquals(0L, appearance.remainingHold(1_950L))
    }

    @Test
    fun compactPillButtonUsesUniformPressScale() {
        val transform = computeLiquidButtonTransform(
            width = 180f,
            height = 48f,
            pressExpansionPx = 4f,
            pressProgress = 1f,
            offsetX = 0f,
            offsetY = 0f,
        )
        val expected = 1f + 4f / 48f
        assertEquals(expected, transform.scaleX, 0.0001f)
        assertEquals(expected, transform.scaleY, 0.0001f)
        assertEquals(0f, transform.translationX, 0.0001f)
        assertEquals(0f, transform.translationY, 0.0001f)
    }

    @Test
    fun wideFullWidthButtonCapsHorizontalExpansionWhilePreservingVerticalPop() {
        val transform = computeLiquidButtonTransform(
            width = 388f,
            height = 44f,
            pressExpansionPx = 4f,
            pressProgress = 1f,
            offsetX = 0f,
            offsetY = 0f,
        )
        assertEquals(1f + 4f / 44f, transform.scaleY, 0.0001f)
        assertEquals(1f + 16f / 388f, transform.scaleX, 0.0001f)
        assertEquals(16f, (transform.scaleX - 1f) * 388f, 0.01f)
    }

    @Test
    fun dragOffsetAppliesDampedTranslationAndDirectionalStretch() {
        val width = 180f
        val height = 48f
        val offsetX = 60f
        val offsetY = 12f
        val transform = computeLiquidButtonTransform(
            width = width,
            height = height,
            pressExpansionPx = 4f,
            pressProgress = 1f,
            offsetX = offsetX,
            offsetY = offsetY,
        )
        val expectedTx = height * tanh((0.05f * offsetX / height).toDouble()).toFloat()
        val expectedTy = height * tanh((0.05f * offsetY / height).toDouble()).toFloat()
        assertEquals(expectedTx, transform.translationX, 0.0001f)
        assertEquals(expectedTy, transform.translationY, 0.0001f)

        val baseScale = 1f + 4f / height
        val expectedScaleX =
            baseScale + (4f / height) * abs(cos(atan2(offsetY, offsetX)) * offsetX / width)
        assertEquals(expectedScaleX, transform.scaleX, 0.0001f)
        assertTrue(transform.scaleX > baseScale)
    }

    @Test
    fun sheetDragOffsetTracksDownwardOneToOneAndAppliesUpwardRubberband() {
        assertEquals(75f, computeSheetDragOffset(25f, 50f), 0.0001f)
        val rubberband = computeSheetDragOffset(0f, -60f, maxUpwardRubberbandPx = 24f)
        assertTrue(rubberband < 0f && rubberband > -24f)
    }

    @Test
    fun sheetDismissTriggersOnDistanceOrDownwardFlingVelocity() {
        assertTrue(
            shouldDismissSheet(
                offsetY = 30f,
                velocityY = 950f,
                sheetHeightPx = 600f,
                maxDragThresholdPx = 120f,
            )
        )
        assertTrue(
            shouldDismissSheet(
                offsetY = 125f,
                velocityY = 0f,
                sheetHeightPx = 600f,
                maxDragThresholdPx = 120f,
            )
        )
        assertFalse(
            shouldDismissSheet(
                offsetY = 40f,
                velocityY = 100f,
                sheetHeightPx = 600f,
                maxDragThresholdPx = 120f,
            )
        )
    }

    @Test
    fun honorSheetMotionUsesVerifiedMagicOsViewDragHelperSprings() {
        assertEquals(322.27f, HonorSheetMotion.EnterSpring.stiffness, 0.01f)
        assertEquals(0.90f, HonorSheetMotion.EnterSpring.dampingRatio, 0.001f)

        assertEquals(194.98f, HonorSheetMotion.ExitSpring.stiffness, 0.01f)
        assertEquals(0.90f, HonorSheetMotion.ExitSpring.dampingRatio, 0.001f)

        assertEquals(322.27f, HonorSheetMotion.FlingExitSpring.stiffness, 0.01f)
        assertEquals(0.90f, HonorSheetMotion.FlingExitSpring.dampingRatio, 0.001f)

        assertEquals(194.98f, HonorSheetMotion.BounceBackSpring.stiffness, 0.01f)
        assertEquals(0.90f, HonorSheetMotion.BounceBackSpring.dampingRatio, 0.001f)
        assertEquals(150, HonorSheetMotion.CenterExitSpec.durationMillis)
    }

    @Test
    fun sheetFrameTransformHidesUnmeasuredFrameAndAnimatesBottomSheetsWithoutGhostAlpha() {
        val unmeasured = computeSheetFrameTransform(
            progress = 0f,
            dragOffsetY = 0f,
            measuredHeightPx = 0f,
            bottomPaddingPx = 0f,
            isBottom = true,
            subtleBottomScale = false,
            isExiting = false,
        )
        assertEquals(0f, unmeasured.alpha, 0.0001f)

        // Full edge-to-edge sheet: opaque slide from exact measured height, clamps overshoot at 0f
        val fullSheetStart = computeSheetFrameTransform(
            progress = 0f,
            dragOffsetY = 0f,
            measuredHeightPx = 1800f,
            bottomPaddingPx = 0f,
            isBottom = true,
            subtleBottomScale = false,
            isExiting = false,
        )
        assertEquals(1800f, fullSheetStart.translationY, 0.01f)
        assertEquals(1f, fullSheetStart.scaleX, 0.0001f)
        assertEquals(1f, fullSheetStart.alpha, 0.0001f)
        assertEquals(1f, fullSheetStart.pivotY, 0.0001f)

        val fullSheetOvershoot = computeSheetFrameTransform(
            progress = 1.04f,
            dragOffsetY = 0f,
            measuredHeightPx = 1800f,
            bottomPaddingPx = 0f,
            isBottom = true,
            subtleBottomScale = false,
            isExiting = false,
        )
        assertEquals(0f, fullSheetOvershoot.translationY, 0.0001f)

        // Floating bottom modal: slides from height + padding with 0.95 -> 1.0 scale around bottom pivot
        val floatingStart = computeSheetFrameTransform(
            progress = 0f,
            dragOffsetY = 0f,
            measuredHeightPx = 800f,
            bottomPaddingPx = 24f,
            isBottom = true,
            subtleBottomScale = true,
            isExiting = false,
        )
        assertEquals(824f, floatingStart.translationY, 0.01f)
        assertEquals(0.95f, floatingStart.scaleX, 0.0001f)
        assertEquals(0.95f, floatingStart.scaleY, 0.0001f)
        assertEquals(1f, floatingStart.alpha, 0.0001f)
        assertEquals(1f, floatingStart.pivotY, 0.0001f)
    }

    @Test
    fun sheetFrameTransformHandlesCenterDialogEnterExitAndDragHandoff() {
        val centerEnterStart = computeSheetFrameTransform(
            progress = 0.5f,
            dragOffsetY = 0f,
            measuredHeightPx = 500f,
            bottomPaddingPx = 16f,
            isBottom = false,
            subtleBottomScale = false,
            isExiting = false,
        )
        assertEquals(0.925f, centerEnterStart.scaleX, 0.0001f)
        assertEquals(0.80f, centerEnterStart.alpha, 0.0001f)
        assertEquals(0.5f, centerEnterStart.pivotY, 0.0001f)

        val centerExitMid = computeSheetFrameTransform(
            progress = 0.5f,
            dragOffsetY = 0f,
            measuredHeightPx = 500f,
            bottomPaddingPx = 16f,
            isBottom = false,
            subtleBottomScale = false,
            isExiting = true,
        )
        assertEquals(0.95f, centerExitMid.scaleX, 0.0001f)
        assertEquals(0.50f, centerExitMid.alpha, 0.0001f)

        assertEquals(0.75f, computeDragHandoffProgress(dragOffsetY = 250f, travelPx = 1000f), 0.0001f)
        assertEquals(0f, computeDragHandoffProgress(dragOffsetY = 1400f, travelPx = 1000f), 0.0001f)
        assertEquals(-2.5f, computeNormalizedFlingVelocity(velocityY = 2500f, travelPx = 1000f), 0.0001f)
        assertEquals(-12f, computeNormalizedFlingVelocity(velocityY = 50_000f, travelPx = 1000f), 0.0001f)
    }
}
