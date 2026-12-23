package app.ruslin.glass.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.ruslin.glass.core.CapsuleShape
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.backdropSource
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.core.rememberCombinedGlassBackdrop
import app.ruslin.glass.core.rememberGlassBackdrop
import app.ruslin.glass.physics.DampedDragAnimation
import app.ruslin.glass.physics.GlassTabGesture
import app.ruslin.glass.physics.InteractiveHighlight
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

internal val LocalLiquidBottomTabScale = staticCompositionLocalOf { { 1f } }

/**
 * Floating Liquid Glass bottom tab bar built with a 3-layer architecture:
 * 1. Frosted refracting bar background (blur 8dp + lens 20dp + InteractiveHighlight) + unselected icons
 * 2. Hidden accent-tinted & scaled (1.2x) frosted icon layer captured into tabsBackdrop
 * 3. Floating Liquid Glass pill lens (48dp -> 67dp) refracting backdrop + tabsBackdrop via InverseLayerScope
 */
@Composable
fun LiquidBottomTabs(
    selectedTabIndex: Int,
    onTabSelected: (Int) -> Unit,
    tabCount: Int,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    accentColor: Color = Color(0xFF0088FF),
    activeContent: (@Composable RowScope.(activeIndex: Int) -> Unit)? = null,
    content: @Composable RowScope.(activeIndex: Int) -> Unit,
) {
    require(tabCount > 0) { "tabCount must be positive" }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var visualTabIndex by remember { mutableIntStateOf(selectedTabIndex.coerceIn(0, tabCount - 1)) }
    val tabsBackdrop = rememberGlassBackdrop()
    val pillBackdrop = rememberCombinedGlassBackdrop(backdrop, tabsBackdrop)
    val panelOffset = remember { Animatable(0f) }

    val drag = remember(scope, tabCount) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = selectedTabIndex.coerceIn(0, tabCount - 1).toFloat(),
            valueRange = 0f..(tabCount - 1).coerceAtLeast(1).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 67f / 48f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> },
        )
    }

    LaunchedEffect(selectedTabIndex, tabCount) {
        val clamped = selectedTabIndex.coerceIn(0, tabCount - 1)
        visualTabIndex = clamped
        if (abs(drag.targetValue - clamped.toFloat()) > 0.01f) {
            drag.animateToValue(clamped.toFloat())
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val innerWidth = (maxWidth - 8.dp).coerceAtLeast(1.dp)
        val slotWidth = innerWidth / tabCount
        val slotWidthPx = with(density) { slotWidth.toPx() }.coerceAtLeast(1f)
        val padPx = with(density) { 4.dp.toPx() }
        val maxEdgeNudgePx = with(density) { 4.dp.toPx() }
        val barScaleBlock: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
            translationX = panelOffset.value
            val progress = drag.pressProgress
            val s = lerp(1f, 1f + 16.dp.toPx() / size.width.coerceAtLeast(1f), progress)
            scaleX = s
            scaleY = s
        }
        val interactiveHighlight = remember(scope, tabCount, slotWidthPx, padPx) {
            InteractiveHighlight(
                animationScope = scope,
                position = { size, offset ->
                    Offset(
                        x = if (offset != Offset.Zero) {
                            offset.x
                        } else {
                            padPx + (drag.value + 0.5f) * slotWidthPx + panelOffset.value
                        },
                        y = size.height / 2f,
                    )
                },
            )
        }

        val gestureModifier = Modifier.pointerInput(tabCount, slotWidthPx, padPx, touchSlop) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val now = SystemClock.uptimeMillis()
                appearance.setTouching(true, now)
                interactiveHighlight.onDragStart(down.position)
                val gesture = GlassTabGesture(down.position.x, down.position.y, touchSlop)
                val downIndex = (((down.position.x - padPx) / slotWidthPx).toInt()).coerceIn(0, tabCount - 1)
                drag.beginPointer(downIndex.toFloat(), down.uptimeMillis)
                visualTabIndex = downIndex

                var releasedIndex = downIndex
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed()) {
                            releasedIndex = (((change.position.x - padPx) / slotWidthPx).toInt()).coerceIn(0, tabCount - 1)
                            break
                        }
                        interactiveHighlight.onDrag(change.position)
                        if (gesture.move(change.position.x, change.position.y)) {
                            val rawContinuous = ((change.position.x - padPx) / slotWidthPx) - 0.5f
                            val clamped = rawContinuous.coerceIn(0f, (tabCount - 1).toFloat())
                            val overflow = rawContinuous - clamped
                            if (overflow != 0f) {
                                val nudge = maxEdgeNudgePx * sign(overflow) * (1f - 1f / (1f + abs(overflow) * 2f))
                                scope.launch { panelOffset.snapTo(nudge) }
                            } else if (panelOffset.value != 0f) {
                                scope.launch { panelOffset.snapTo(0f) }
                            }
                            drag.movePointer(clamped, change.uptimeMillis)
                            val hovered = clamped.roundToInt().coerceIn(0, tabCount - 1)
                            if (hovered != visualTabIndex) {
                                visualTabIndex = hovered
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                } finally {
                    interactiveHighlight.onDragEnd()
                    appearance.setTouching(false, SystemClock.uptimeMillis())
                    scope.launch { panelOffset.animateTo(0f, spring(0.7f, 350f)) }
                }

                val targetIndex = if (gesture.dragging) {
                    drag.value.roundToInt().coerceIn(0, tabCount - 1)
                } else {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    releasedIndex
                }
                drag.endPointer(targetIndex.toFloat())
                visualTabIndex = targetIndex
                onTabSelected(targetIndex)
            }
        }

        // 1. Frosted refracting bar background + neutral unselected tab items.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { CapsuleShape },
                    luminanceLayer = null,
                    style = {
                        // Luminance sampling temporarily disabled to avoid GPU->CPU readback stalls.
                        val lightSurface = Color(0xFFFCFCFC).copy(alpha = 0.55f)
                        val barSurface = lerp(
                            lightSurface,
                            Color(0xFF222224).copy(alpha = 0.58f),
                            appearance.progress.value,
                        )
                        LiquidGlassStyle(
                            blurRadius = 1.dp,
                            refractionHeight = 20.dp,
                            refractionAmount = 20.dp,
                            chromaticAberration = false,
                            surfaceColor = barSurface,
                            highlightColor = appearance.highlight,
                            shadowRadius = 16.dp,
                            shadowOffsetY = 8.dp,
                            shadowColor = appearance.shadow,
                        )
                    },
                    transformBlock = barScaleBlock,
                )
                .then(interactiveHighlight.modifier)
                .padding(4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content(-1)
        }

        // 2. Hidden accent-tinted & scaled icon + frosted glass layer captured into tabsBackdrop.
        CompositionLocalProvider(
            LocalLiquidBottomTabScale provides {
                lerp(1f, 1.2f, drag.pressProgress)
            },
        ) {
            Row(
                modifier = Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .backdropSource(tabsBackdrop)
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = { CapsuleShape },
                        style = {
                            val p = drag.pressProgress
                            LiquidGlassStyle(
                                blurRadius = 1.dp,
                                refractionHeight = (20f * p).dp,
                                refractionAmount = (20f * p).dp,
                                chromaticAberration = false,
                                surfaceColor = appearance.containerSurface,
                                highlightColor = appearance.highlight.copy(alpha = appearance.highlight.alpha * p),
                                shadowRadius = 0.dp,
                                shadowColor = Color.Transparent,
                            )
                        },
                        transformBlock = {
                            translationX = panelOffset.value
                        },
                    )
                    .then(interactiveHighlight.modifier)
                    .height(48.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeContent != null) {
                    activeContent(visualTabIndex)
                } else {
                    content(visualTabIndex)
                }
            }
        }

        // 3. Floating Liquid Glass lens pill on top, refracting combined backdrop + tabsBackdrop.
        Box(
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .liquidGlass(
                    backdrop = pillBackdrop,
                    shape = { CapsuleShape },
                    style = {
                        val p = drag.pressProgress
                        LiquidGlassStyle(
                            blurRadius = 0.dp,
                            refractionHeight = (8.5f * p).dp,
                            refractionAmount = (12f * p).dp,
                            chromaticAberration = true,
                            surfaceColor = appearance.activeLensTint.copy(
                                alpha = appearance.activeLensTint.alpha * (1f - p),
                            ),
                            highlightColor = Color.White.copy(
                                alpha = appearance.highlight.alpha * p,
                            ),
                            innerShadowRadius = (8f * p).dp,
                            innerShadowOffsetY = (4f * p).dp,
                            innerShadowColor = Color.Black.copy(alpha = 0.15f * p),
                            shadowRadius = 16.dp,
                            shadowOffsetY = 4.dp,
                            shadowColor = appearance.shadow.copy(alpha = appearance.shadow.alpha * p),
                        )
                    },
                    transformBlock = {
                        translationX = drag.value * slotWidthPx + panelOffset.value
                        val velocity = drag.velocity / 10f
                        scaleX = drag.scaleX / (1f - (velocity * 0.75f).coerceIn(-0.2f, 0.2f))
                        scaleY = drag.scaleY * (1f - (velocity * 0.25f).coerceIn(-0.2f, 0.2f))
                    },
                )
                .height(48.dp)
                .width(slotWidth),
        )

        // 4. Full-bar touch overlay capturing taps and continuous drag gestures.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CapsuleShape)
                .then(gestureModifier),
        )
    }
}

/**
 * Individual tab slot inside [LiquidBottomTabs].
 */
@Composable
fun RowScope.LiquidBottomTab(
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    label: (@Composable () -> Unit)? = null,
) {
    val scale = LocalLiquidBottomTabScale.current
    Column(
        modifier = modifier
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            }
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        icon()
        if (label != null) {
            label()
        }
    }
}
