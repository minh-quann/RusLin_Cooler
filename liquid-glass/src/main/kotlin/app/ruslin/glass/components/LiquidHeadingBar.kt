package app.ruslin.glass.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.ruslin.glass.core.CapsuleShape
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.backdropSource
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.core.rememberCombinedGlassBackdrop
import app.ruslin.glass.core.rememberGlassBackdrop
import app.ruslin.glass.physics.InteractiveHighlight
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@Immutable
data class LiquidHeadingTab(
    val key: String,
    val label: String,
    val count: Int? = null,
)

private data class HeadingTabLayout(
    val x: Float,
    val width: Float,
)

/**
 * Liquid Glass capsule heading / segmented tab bar:
 * - Supports equal-width segmented mode (`flexTabs = true`, with interactive press & drag-to-scrub)
 *   and horizontally scrollable auto-centering mode (`flexTabs = false`, with per-tab dynamic width).
 * - Uses the 3-layer Liquid Glass optical architecture (frosted outer capsule track, hidden
 *   accent-tinted active text layer, and floating refracting Liquid Glass lens pill).
 * - Defers all spring animation reads to layout/draw/layer phases (zero recompositions during slide).
 */
@Composable
fun LiquidHeadingBar(
    tabs: List<LiquidHeadingTab>,
    selectedKey: String,
    onTabSelect: (String) -> Unit,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    flexTabs: Boolean = false,
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    accentColor: Color = appearance.ink,
    height: Dp = 44.dp,
) {
    if (tabs.isEmpty()) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop

    val tabsBackdrop = rememberGlassBackdrop()
    val pillBackdrop = rememberCombinedGlassBackdrop(backdrop, tabsBackdrop)
    val scrollState = rememberScrollState()

    val tabLayouts = remember { mutableStateMapOf<String, HeadingTabLayout>() }
    var isReady by remember { mutableStateOf(false) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }

    val indicatorX = remember { Animatable(0f) }
    val indicatorWidth = remember { Animatable(0f) }
    val pressProgress = remember { Animatable(0f) }
    val panelOffset = remember { Animatable(0f) }

    val latestTabs by rememberUpdatedState(tabs)
    val latestSelectedKey by rememberUpdatedState(selectedKey)
    val latestOnTabSelect by rememberUpdatedState(onTabSelect)

    val innerHeight = (height - 8.dp).coerceAtLeast(24.dp)
    val padPx = with(density) { 4.dp.toPx() }
    val maxEdgeNudgePx = with(density) { 4.dp.toPx() }

    val bgColor = backdrop?.backgroundColor
    val rawBrightBgFactor = if (bgColor != null && bgColor.alpha >= 0.5f) {
        ((bgColor.luminance() - 0.72f) / 0.20f).coerceIn(0f, 1f)
    } else {
        0f
    }

    val interactiveHighlight = remember(scope) {
        InteractiveHighlight(
            animationScope = scope,
            position = { size, offset ->
                Offset(
                    x = if (offset != Offset.Zero) {
                        offset.x
                    } else {
                        padPx + (indicatorX.value - scrollState.value) + indicatorWidth.value * 0.5f + panelOffset.value
                    },
                    y = size.height / 2f,
                )
            },
        )
    }

    // Snap on first measurement; spring-animate x/width and auto-center scroll on subsequent changes.
    val selectedLayout = tabLayouts[selectedKey]
    LaunchedEffect(selectedKey, selectedLayout, viewportWidthPx, flexTabs, tabs) {
        if (selectedKey.isEmpty() || tabs.none { it.key == selectedKey }) {
            isReady = false
            return@LaunchedEffect
        }
        val layout = selectedLayout ?: return@LaunchedEffect
        if (!isReady) {
            indicatorX.snapTo(layout.x)
            indicatorWidth.snapTo(layout.width)
            isReady = true
        } else {
            launch {
                indicatorX.animateTo(layout.x, spring(dampingRatio = 0.78f, stiffness = 360f))
            }
            launch {
                indicatorWidth.animateTo(layout.width, spring(dampingRatio = 0.80f, stiffness = 360f))
            }
            // Subtle optical lens shimmer while gliding between tabs.
            if (pressProgress.value < 0.25f) {
                launch {
                    pressProgress.animateTo(0.65f, spring(dampingRatio = 0.85f, stiffness = 520f))
                    pressProgress.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 320f))
                }
            }
        }

        if (!flexTabs && viewportWidthPx > 0) {
            // Debounce slightly like HeadingBar.tsx (50ms) to avoid overlapping scroll animations.
            delay(50L)
            val targetScroll = (layout.x + layout.width * 0.5f - viewportWidthPx * 0.5f)
                .roundToInt()
                .coerceIn(0, scrollState.maxValue)
            scrollState.animateScrollTo(targetScroll)
        }
    }

    fun tabIndexAtX(contentX: Float): Int {
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        latestTabs.forEachIndexed { idx, tab ->
            val l = tabLayouts[tab.key] ?: return@forEachIndexed
            if (contentX >= l.x && contentX <= l.x + l.width) return idx
            val center = l.x + l.width * 0.5f
            val dist = abs(contentX - center)
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = idx
            }
        }
        return bestIdx
    }

    val barScaleBlock: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
        translationX = panelOffset.value
        val p = pressProgress.value
        val s = lerp(1f, 1f + 8.dp.toPx() / size.width.coerceAtLeast(1f), p)
        scaleX = s
        scaleY = s
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        contentAlignment = Alignment.CenterStart,
    ) {
        val innerViewportWidth = (maxWidth - 8.dp).coerceAtLeast(1.dp)

        // Interactive press & drag-to-scrub gesture for equal-width segmented mode (flexTabs = true).
        // Yields immediately to parent vertical scroll and restores the active tab if scrolled.
        val flexGestureModifier = if (flexTabs) {
            Modifier.pointerInput(tabs.size, touchSlop, padPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val now = SystemClock.uptimeMillis()
                    appearance.setTouching(true, now)
                    interactiveHighlight.onDragStart(down.position)

                    var hoveredIdx = tabIndexAtX(down.position.x - padPx)
                    var horizontalLocked = false
                    var cancelledByScroll = false

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: run {
                                cancelledByScroll = true
                                break
                            }
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!horizontalLocked) {
                                if (change.isConsumed || (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.1f)) {
                                    cancelledByScroll = true
                                    break
                                }
                                if (change.changedToUp()) {
                                    hoveredIdx = tabIndexAtX(change.position.x - padPx)
                                    break
                                }
                                if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                                    horizontalLocked = true
                                    scope.launch {
                                        pressProgress.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 460f))
                                    }
                                }
                            } else if (change.changedToUpIgnoreConsumed()) {
                                hoveredIdx = tabIndexAtX(change.position.x - padPx)
                                break
                            }

                            if (horizontalLocked) {
                                change.consume()
                                interactiveHighlight.onDrag(change.position)
                                val localX = change.position.x - padPx
                                val idx = tabIndexAtX(localX)
                                if (idx != hoveredIdx) {
                                    hoveredIdx = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                val layout = tabLayouts[latestTabs.getOrNull(idx)?.key]
                                if (layout != null) {
                                    val maxX = (size.width - padPx * 2f - layout.width).coerceAtLeast(0f)
                                    val rawX = localX - layout.width * 0.5f
                                    val clampedX = rawX.coerceIn(0f, maxX)
                                    val overflow = rawX - clampedX
                                    if (overflow != 0f) {
                                        val nudge = maxEdgeNudgePx * sign(overflow) *
                                            (1f - 1f / (1f + abs(overflow) / 48f))
                                        scope.launch { panelOffset.snapTo(nudge) }
                                    } else if (panelOffset.value != 0f) {
                                        scope.launch { panelOffset.snapTo(0f) }
                                    }
                                    scope.launch { indicatorX.snapTo(clampedX) }
                                    scope.launch {
                                        indicatorWidth.animateTo(
                                            layout.width,
                                            spring(dampingRatio = 0.85f, stiffness = 480f),
                                        )
                                    }
                                }
                            }
                        }
                    } finally {
                        interactiveHighlight.onDragEnd()
                        appearance.setTouching(false, SystemClock.uptimeMillis())
                        scope.launch { pressProgress.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 340f)) }
                        scope.launch { panelOffset.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 350f)) }
                    }

                    if (cancelledByScroll) {
                        tabLayouts[latestSelectedKey]?.let { l ->
                            scope.launch { indicatorX.animateTo(l.x, spring(dampingRatio = 0.78f, stiffness = 360f)) }
                            scope.launch { indicatorWidth.animateTo(l.width, spring(dampingRatio = 0.80f, stiffness = 360f)) }
                        }
                    } else {
                        val targetTab = latestTabs.getOrNull(hoveredIdx)
                        if (targetTab != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            tabLayouts[targetTab.key]?.let { l ->
                                scope.launch { indicatorX.animateTo(l.x, spring(dampingRatio = 0.78f, stiffness = 360f)) }
                                scope.launch { indicatorWidth.animateTo(l.width, spring(dampingRatio = 0.80f, stiffness = 360f)) }
                            }
                            latestOnTabSelect(targetTab.key)
                        }
                    }
                }
            }
        } else {
            Modifier
        }

        // 1. Frosted refracting outer capsule track + unselected tab labels.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .liquidGlass(
                    backdrop = backdrop,
                    shape = { CapsuleShape },
                    style = {
                        val brightSurfaceFactor = rawBrightBgFactor * (1f - appearance.progress.value)
                        val lightTrackSurface = lerp(
                            Color(0xFFFCFCFC).copy(alpha = 0.55f),
                            Color(0xFF767680).copy(alpha = 0.09f),
                            brightSurfaceFactor,
                        )
                        val barSurface = lerp(
                            lightTrackSurface,
                            Color(0xFF222224).copy(alpha = 0.58f),
                            appearance.progress.value,
                        )
                        LiquidGlassStyle(
                            blurRadius = 1.dp,
                            refractionHeight = 16.dp,
                            refractionAmount = 16.dp,
                            chromaticAberration = false,
                            surfaceColor = barSurface,
                            highlightColor = appearance.highlight,
                            innerShadowRadius = (2f * brightSurfaceFactor).dp,
                            innerShadowOffsetY = (1f * brightSurfaceFactor).dp,
                            innerShadowColor = Color.Black.copy(alpha = 0.03f * brightSurfaceFactor),
                            shadowRadius = lerp(12f, 4f, brightSurfaceFactor).dp,
                            shadowOffsetY = lerp(6f, 2f, brightSurfaceFactor).dp,
                            shadowColor = appearance.shadow.copy(
                                alpha = appearance.shadow.alpha * (1f - 0.6f * brightSurfaceFactor),
                            ),
                        )
                    },
                    transformBlock = barScaleBlock,
                )
                .then(interactiveHighlight.modifier)
                .padding(4.dp)
                .clip(CapsuleShape)
                .onGloballyPositioned { viewportWidthPx = it.size.width }
                .then(flexGestureModifier),
            contentAlignment = Alignment.CenterStart,
        ) {
            HeadingBarTabsRow(
                tabs = tabs,
                selectedKey = selectedKey,
                flexTabs = flexTabs,
                innerViewportWidth = innerViewportWidth,
                innerHeight = innerHeight,
                scrollState = scrollState,
                textColor = appearance.secondaryInk,
                fontWeight = FontWeight.Normal,
                interactive = !flexTabs,
                onMeasure = { key, x, width ->
                    val prev = tabLayouts[key]
                    if (prev == null || abs(prev.x - x) > 0.5f || abs(prev.width - width) > 0.5f) {
                        tabLayouts[key] = HeadingTabLayout(x, width)
                    }
                },
                onSelect = { key ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTabSelect(key)
                },
            )
        }

        // 2. Hidden accent-tinted active text layer captured into tabsBackdrop for crisp pill refraction.
        Box(
            modifier = Modifier
                .clearAndSetSemantics {}
                .fillMaxWidth()
                .height(height)
                .alpha(0f)
                .backdropSource(tabsBackdrop),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = { CapsuleShape },
                        style = {
                            val p = pressProgress.value
                            val brightSurfaceFactor = rawBrightBgFactor * (1f - appearance.progress.value)
                            val lightTrackSurface = lerp(
                                Color(0xFFFCFCFC).copy(alpha = 0.55f),
                                Color(0xFF767680).copy(alpha = 0.09f),
                                brightSurfaceFactor,
                            )
                            val barSurface = lerp(
                                lightTrackSurface,
                                Color(0xFF222224).copy(alpha = 0.58f),
                                appearance.progress.value,
                            )
                            // Keep a crisp white capsule behind active text at rest on bright backgrounds,
                            // then turn translucent during press/drag for live refraction.
                            val activePillBackdrop = lerp(
                                barSurface,
                                Color.White.copy(alpha = lerp(0.95f, 0.22f, p)),
                                brightSurfaceFactor,
                            )
                            LiquidGlassStyle(
                                blurRadius = 1.dp,
                                refractionHeight = (16f * p).dp,
                                refractionAmount = (16f * p).dp,
                                chromaticAberration = false,
                                surfaceColor = activePillBackdrop,
                                highlightColor = Color.Transparent,
                                shadowRadius = 0.dp,
                                shadowColor = Color.Transparent,
                            )
                        },
                        transformBlock = barScaleBlock,
                    )
                    .padding(4.dp)
                    .clip(CapsuleShape),
                contentAlignment = Alignment.CenterStart,
            ) {
                HeadingBarTabsRow(
                    tabs = tabs,
                    selectedKey = selectedKey,
                    flexTabs = flexTabs,
                    innerViewportWidth = innerViewportWidth,
                    innerHeight = innerHeight,
                    scrollState = scrollState,
                    textColor = accentColor,
                    fontWeight = FontWeight.SemiBold,
                    interactive = false,
                    onMeasure = { _, _, _ -> },
                    onSelect = {},
                )
            }
        }

        // 3. Floating Liquid Glass lens pill on top, dynamically matching each tab's x & width.
        if (isReady) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .padding(4.dp)
                    .clip(CapsuleShape),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .height(innerHeight)
                        .layout { measurable, constraints ->
                            val w = indicatorWidth.value.roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(
                                constraints.copy(minWidth = w, maxWidth = w),
                            )
                            layout(placeable.width, placeable.height) {
                                placeable.place(0, 0)
                            }
                        }
                        .liquidGlass(
                            backdrop = pillBackdrop,
                            shape = { CapsuleShape },
                            style = {
                                val p = pressProgress.value
                                val brightSurfaceFactor = rawBrightBgFactor * (1f - appearance.progress.value)
                                LiquidGlassStyle(
                                    blurRadius = 0.dp,
                                    refractionHeight = (8f * p).dp,
                                    refractionAmount = (12f * p).dp,
                                    chromaticAberration = true,
                                    surfaceColor = appearance.activeLensTint.copy(
                                        alpha = appearance.activeLensTint.alpha *
                                            (1f - brightSurfaceFactor) *
                                            (1f - p * 0.85f),
                                    ),
                                    highlightColor = Color.White.copy(
                                        alpha = lerp(0.18f, appearance.highlight.alpha, p),
                                    ),
                                    innerShadowRadius = (6f * p).dp,
                                    innerShadowOffsetY = (3f * p).dp,
                                    innerShadowColor = Color.Black.copy(alpha = 0.14f * p),
                                    shadowRadius = lerp(12f, 6f, (1f - p) * brightSurfaceFactor).dp,
                                    shadowOffsetY = lerp(3f, 2f, (1f - p) * brightSurfaceFactor).dp,
                                    shadowColor = Color.Black.copy(
                                        alpha = lerp(
                                            appearance.shadow.alpha * p,
                                            lerp(0.10f, appearance.shadow.alpha, p),
                                            brightSurfaceFactor,
                                        ),
                                    ),
                                )
                            },
                            transformBlock = {
                                val scrollOffset = if (flexTabs) 0f else scrollState.value.toFloat()
                                translationX = indicatorX.value - scrollOffset + panelOffset.value
                                val p = pressProgress.value
                                val velocityBoost = (abs(indicatorX.velocity) / 4000f).coerceIn(0f, 0.08f)
                                scaleX = 1f + 0.05f * p + velocityBoost
                                scaleY = 1f + 0.08f * p - velocityBoost * 0.4f
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun HeadingBarTabsRow(
    tabs: List<LiquidHeadingTab>,
    selectedKey: String,
    flexTabs: Boolean,
    innerViewportWidth: Dp,
    innerHeight: Dp,
    scrollState: androidx.compose.foundation.ScrollState,
    textColor: Color,
    fontWeight: FontWeight,
    interactive: Boolean,
    onMeasure: (key: String, x: Float, width: Float) -> Unit,
    onSelect: (String) -> Unit,
) {
    val rowModifier = if (flexTabs) {
        Modifier
            .fillMaxWidth()
            .height(innerHeight)
    } else if (interactive) {
        Modifier
            .fillMaxWidth()
            .height(innerHeight)
            .horizontalScroll(scrollState)
            .widthIn(min = innerViewportWidth)
    } else {
        // Hidden refraction layer: mirror horizontal scroll via graphicsLayer with ZERO
        // pointerInput modifiers so taps and horizontal drags pass straight through to Layer 1.
        Modifier
            .fillMaxWidth()
            .height(innerHeight)
            .wrapContentWidth(align = Alignment.Start, unbounded = true)
            .widthIn(min = innerViewportWidth)
            .graphicsLayer {
                translationX = -scrollState.value.toFloat()
            }
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        tabs.forEach { tab ->
            val isSelected = tab.key == selectedKey
            val displayLabel = if (tab.count != null) "${tab.label} (${tab.count})" else tab.label
            val interactionSource = remember { MutableInteractionSource() }

            Box(
                modifier = Modifier
                    .then(if (flexTabs) Modifier.weight(1f) else Modifier)
                    .fillMaxHeight()
                    .clip(CapsuleShape)
                    .onGloballyPositioned { coords ->
                        onMeasure(tab.key, coords.positionInParent().x, coords.size.width.toFloat())
                    }
                    .then(
                        if (interactive) {
                            Modifier
                                .semantics {
                                    role = Role.Tab
                                    selected = isSelected
                                }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                ) {
                                    onSelect(tab.key)
                                }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = if (flexTabs && tabs.size >= 4) 4.dp else 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val labelFontSize = if (flexTabs && tabs.size >= 5) 13.sp else 14.sp
                if (!flexTabs) {
                    // Lock each scrollable tab slot to max(Normal, SemiBold) in both Layer 1 and Layer 2
                    // so non-duplexed OEM fonts never accumulate X drift or clip active labels.
                    val counterweightWeight = if (fontWeight == FontWeight.SemiBold) {
                        FontWeight.Normal
                    } else {
                        FontWeight.SemiBold
                    }
                    Text(
                        text = displayLabel,
                        fontSize = labelFontSize,
                        fontWeight = counterweightWeight,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier
                            .clearAndSetSemantics {}
                            .drawWithContent {},
                    )
                }
                Text(
                    text = displayLabel,
                    color = textColor,
                    fontSize = labelFontSize,
                    fontWeight = fontWeight,
                    maxLines = 1,
                    softWrap = false,
                    overflow = if (flexTabs) TextOverflow.Ellipsis else TextOverflow.Clip,
                )
            }
        }
    }
}
