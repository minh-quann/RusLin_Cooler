package app.ruslin.glass.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.ruslin.glass.core.ContinuousRoundedRectangle
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * In-window overlay host state so [LiquidDropdown] renders in the exact same Window
 * as the screen's [GlassBackdrop], enabling true real-time AGSL Liquid Glass refraction.
 */
@Stable
class LiquidDropdownHostState {
    internal var activeOverlay by mutableStateOf<(@Composable () -> Unit)?>(null)

    val isAnyOpen: Boolean
        get() = activeOverlay != null
}

@Composable
fun rememberLiquidDropdownHostState(): LiquidDropdownHostState =
    remember { LiquidDropdownHostState() }

val LocalLiquidDropdownHost = staticCompositionLocalOf<LiquidDropdownHostState?> { null }

@Composable
fun LiquidDropdownOverlayHost(
    state: LiquidDropdownHostState,
    modifier: Modifier = Modifier,
) {
    val overlay = state.activeOverlay
    if (overlay != null) {
        Box(modifier = modifier.fillMaxSize()) {
            overlay()
        }
    }
}

/**
 * Generic reusable Liquid Glass dropdown selector matching [HonorOneShotMorphMenu] physics,
 * real-time AGSL `HONOR_ONESHOT_AGSL` refraction, and press-and-hold / drag-to-select gestures.
 */
@Composable
fun <T> LiquidDropdown(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    selectedItem: T,
    items: List<T>,
    onSelectItem: (T) -> Unit,
    itemKey: (T) -> Any,
    itemLabel: (T) -> String,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    triggerBackdrop: GlassBackdrop? = backdrop,
    hostState: LiquidDropdownHostState? = LocalLiquidDropdownHost.current,
    itemSubtitle: ((T) -> String)? = null,
    selectedBadge: ((T) -> String)? = null,
    itemLeadingIcon: (@Composable (T) -> Unit)? = null,
    searchable: Boolean = false,
    searchHint: String = "",
    searchPredicate: ((T, String) -> Boolean)? = null,
    collapsedHeight: Dp = 44.dp,
    expandedHeight: Dp = 336.dp,
    backdropBlurRadius: Dp = 4.dp,
    isDark: Boolean = false,
    textPrimary: Color = if (isDark) Color.White else Color(0xFF111418),
    textSecondary: Color = if (isDark) Color(0x99FFFFFF) else Color(0x994B5563),
    chipBg: Color = if (isDark) Color(0x18FFFFFF) else Color(0x0D000000),
    divider: Color = if (isDark) Color(0x1FFFFFFF) else Color(0x18000000),
    accentColor: Color = Color(0xFF0A84FF),
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    var searchQuery by remember { mutableStateOf("") }
    var visibleLimit by remember { mutableStateOf(16) }
    var anchorPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var anchorSize by remember { mutableStateOf(IntSize.Zero) }

    var isMorphActive by remember { mutableStateOf(expanded) }
    var isMorphSettled by remember { mutableStateOf(expanded) }
    var firstRun by remember { mutableStateOf(true) }
    if (expanded && !isMorphActive) {
        isMorphActive = true
    }

    val initVal = if (expanded) 1f else 0f
    val bgWAnim = remember { Animatable(initVal) }
    val bgHAnim = remember { Animatable(initVal) }
    val winYAnim = remember { Animatable(initVal) }
    val cornerAnim = remember { Animatable(initVal) }
    val contentAnim = remember { Animatable(initVal) }

    var hoveredIndex by remember { mutableStateOf<Int?>(null) }
    val pillYAnim = remember { Animatable(0f) }
    val pillAlphaAnim = remember { Animatable(0f) }
    val dragNudgeX = remember { Animatable(0f) }
    val dragNudgeY = remember { Animatable(0f) }

    val listState = rememberLazyListState()

    val itemRowHeightDp = 46.dp
    val itemGapDp = 2.dp
    val itemStepDp = itemRowHeightDp + itemGapDp
    val searchAreaHeightDp = if (searchable) 52.dp else 8.dp
    val listTopOffsetPx = with(density) { (collapsedHeight + searchAreaHeightDp).toPx() }
    val itemStepPx = with(density) { itemStepDp.toPx() }
    val maxNudgeXPx = with(density) { 8.dp.toPx() }
    val maxNudgeYPx = with(density) { 10.dp.toPx() }
    val collapsedPx = with(density) { collapsedHeight.toPx() }
    val expandedPx = with(density) { expandedHeight.toPx() }

    val baseBackdropBlurEffect = remember(density, backdropBlurRadius) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdropBlurRadius > 0.dp) {
            val blurPx = with(density) { backdropBlurRadius.toPx() }
            AndroidRenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        } else {
            null
        }
    }

    val filteredItems = remember(items, searchQuery, searchable) {
        val q = searchQuery.trim()
        if (!searchable || q.isEmpty()) {
            items
        } else {
            items.filter { item ->
                searchPredicate?.invoke(item, q) ?: itemLabel(item).contains(q, ignoreCase = true)
            }
        }
    }

    LaunchedEffect(searchQuery) {
        visibleLimit = 16
    }

    val pagedItems = remember(filteredItems, visibleLimit) {
        if (filteredItems.size <= visibleLimit) filteredItems else filteredItems.take(visibleLimit)
    }

    LaunchedEffect(isMorphActive, listState, filteredItems.size) {
        if (!isMorphActive) {
            visibleLimit = 16
            return@LaunchedEffect
        }
        snapshotFlow {
            val info = listState.layoutInfo
            val lastIdx = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastIdx to info.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (lastIdx, total) ->
                if (total > 0 && lastIdx >= total - 5 && visibleLimit < filteredItems.size) {
                    visibleLimit = (visibleLimit + 20).coerceAtMost(filteredItems.size)
                }
            }
    }

    val latestFiltered by rememberUpdatedState(pagedItems)
    val latestSelectedItem by rememberUpdatedState(selectedItem)
    val latestOnSelect by rememberUpdatedState(onSelectItem)
    val latestOnExpandedChange by rememberUpdatedState(onExpandedChange)
    val isExpandedState by rememberUpdatedState(expanded)

    LaunchedEffect(hoveredIndex) {
        val idx = hoveredIndex
        if (idx != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            val targetY = idx * itemStepPx
            if (pillAlphaAnim.value < 0.05f) {
                pillYAnim.snapTo(targetY)
            } else {
                launch { pillYAnim.animateTo(targetY, spring(dampingRatio = 0.74f, stiffness = 460f)) }
            }
            launch { pillAlphaAnim.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 600f)) }
        } else {
            pillAlphaAnim.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 500f))
        }
    }

    LaunchedEffect(expanded) {
        if (!expanded) {
            hoveredIndex = null
            searchQuery = ""
            launch { dragNudgeX.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 280f)) }
            launch { dragNudgeY.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 280f)) }
        }
        if (firstRun) {
            firstRun = false
            return@LaunchedEffect
        }
        isMorphSettled = false
        appearance.setTouching(true, SystemClock.uptimeMillis())
        coroutineScope {
            if (expanded) {
                // Exact Honor OneShot SHOW springs
                launch { bgWAnim.animateTo(1f, spring(0.7001f, 194.96f, visibilityThreshold = 0.001f)) }
                launch { bgHAnim.animateTo(1f, spring(0.8000f, 194.96f, visibilityThreshold = 0.001f)) }
                launch { winYAnim.animateTo(1f, spring(0.7501f, 322.27f, visibilityThreshold = 0.001f)) }
                launch { cornerAnim.animateTo(1f, spring(1.0000f, 246.74f, visibilityThreshold = 0.001f)) }
                launch { contentAnim.animateTo(1f, spring(1.0000f, 631.65f, visibilityThreshold = 0.001f)) }
            } else {
                // Exact Honor OneShot EXIT springs
                launch { bgWAnim.animateTo(0f, spring(0.8499f, 438.65f, visibilityThreshold = 0.001f)) }
                launch { bgHAnim.animateTo(0f, spring(0.8499f, 438.65f, visibilityThreshold = 0.001f)) }
                launch { winYAnim.animateTo(0f, spring(0.8501f, 322.27f, visibilityThreshold = 0.001f)) }
                launch { cornerAnim.animateTo(0f, spring(1.0000f, 438.65f, visibilityThreshold = 0.001f)) }
                launch { contentAnim.animateTo(0f, spring(1.0000f, 631.65f, visibilityThreshold = 0.001f)) }
            }
        }
        appearance.setTouching(false, SystemClock.uptimeMillis())
        isMorphSettled = expanded
        if (!expanded) {
            isMorphActive = false
        }
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 438.65f),
        label = "liquidDropdownChevronRot",
    )

    fun itemIndexAt(localX: Float, localY: Float): Int? {
        val list = latestFiltered
        if (list.isEmpty()) return null
        val w = anchorSize.width.toFloat().coerceAtLeast(1f)
        if (localX < -24f || localX > w + 24f) return null
        val relY = localY - listTopOffsetPx
        if (relY < 0f || localY > expandedPx) return null
        val visibleOffset = listState.firstVisibleItemIndex
        val rawIndex = visibleOffset + (relY / itemStepPx).toInt()
        return rawIndex.takeIf { it in list.indices }
    }

    fun updateDirectionalNudge(delta: Offset) {
        val w = anchorSize.width.toFloat().coerceAtLeast(1f)
        val nx = (tanh((delta.x / (w * 0.45f)).toDouble()).toFloat()) * maxNudgeXPx
        val ny = (tanh((delta.y / (expandedPx * 0.45f)).toDouble()).toFloat()) * maxNudgeYPx
        scope.launch { dragNudgeX.snapTo(nx) }
        scope.launch { dragNudgeY.snapTo(ny) }
    }

    fun releaseDirectionalNudge() {
        scope.launch { dragNudgeX.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 260f)) }
        scope.launch { dragNudgeY.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 260f)) }
    }

    // Publish in-window Liquid Glass overlay into LiquidDropdownOverlayHost while active
    DisposableEffect(hostState) {
        onDispose {
            if (hostState != null) {
                hostState.activeOverlay = null
            }
        }
    }

    LaunchedEffect(isMorphActive, hostState) {
        if (hostState == null) return@LaunchedEffect
        if (!isMorphActive) {
            hostState.activeOverlay = null
            return@LaunchedEffect
        }
        hostState.activeOverlay = {
            var hostPosInRoot by remember { mutableStateOf(Offset.Zero) }
            var hostSize by remember { mutableStateOf(IntSize.Zero) }
            val morphShader = remember {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching { RuntimeShader(HONOR_ONESHOT_AGSL) }.getOrNull()
                } else {
                    null
                }
            }
            val morphLayer = rememberGraphicsLayer()
            var morphCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var settledSnapshotKey by remember { mutableStateOf<Triple<androidx.compose.ui.geometry.Size, Int, Int>?>(null) }

            val anchorW = anchorSize.width.coerceAtLeast(1)
            val anchorWDp = with(density) { anchorW.toDp() }
            val morphPad = 24.dp
            val morphPadPx = with(density) { morphPad.toPx() }
            val topMarginPx = with(density) { 16.dp.toPx() }
            val bottomMarginPx = with(density) { 16.dp.toPx() }
            val maxHostY = (hostSize.height - expandedPx - bottomMarginPx).coerceAtLeast(topMarginPx)
            val rawAnchorX = anchorPosInRoot.x - hostPosInRoot.x
            val rawAnchorY = anchorPosInRoot.y - hostPosInRoot.y
            val spaceBelow = hostSize.height - rawAnchorY - bottomMarginPx
            val openUpward = hostSize.height > 0 && spaceBelow < expandedPx
            val cardX = rawAnchorX.coerceIn(0f, (hostSize.width - anchorW).toFloat().coerceAtLeast(0f))
            val cardY = if (openUpward) {
                (rawAnchorY + collapsedPx - expandedPx).coerceAtLeast(topMarginPx)
            } else {
                rawAnchorY.coerceIn(topMarginPx, maxHostY)
            }
            val startHDp = collapsedHeight.value
            val endHDp = expandedHeight.value
            val startCenterYDp = if (openUpward) endHDp - startHDp * 0.5f else startHDp * 0.5f
            val endCenterYDp = endHDp * 0.5f
            val cardClipShape = remember { ContinuousRoundedRectangle(24.dp) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        if (coords.isAttached) {
                            hostPosInRoot = coords.positionInRoot()
                            hostSize = coords.size
                        }
                    },
            ) {
                // Tap-outside scrim
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { latestOnExpandedChange(false) }
                        },
                )

                val useAgslShader = morphShader != null && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                val surfaceWidthDp = anchorWDp + morphPad * 2
                val surfaceHeightDp = expandedHeight + morphPad * 2

                Box(
                    modifier = Modifier
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .offset {
                            IntOffset(
                                x = (cardX - morphPadPx).roundToInt(),
                                y = (cardY - morphPadPx).roundToInt(),
                            )
                        }
                        .requiredSize(surfaceWidthDp, surfaceHeightDp),
                ) {
                    if (useAgslShader) {
                        val anchorHalfW = anchorWDp.value * 0.5f

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { morphCoords = it }
                                .drawWithContent {
                                    val coords = morphCoords ?: return@drawWithContent
                                    if (!coords.isAttached || size.width <= 0f || size.height <= 0f) return@drawWithContent

                                    val nudgeX = dragNudgeX.value
                                    val nudgeY = dragNudgeY.value
                                    val canReuseSettled = expanded && isMorphSettled && abs(nudgeX) < 0.01f && abs(nudgeY) < 0.01f
                                    val snapKey = Triple(size, appearance.surface.toArgb(), appearance.highlight.toArgb())
                                    if (canReuseSettled && settledSnapshotKey == snapKey) {
                                        drawLayer(morphLayer)
                                        return@drawWithContent
                                    }

                                    val bgWVal = bgWAnim.value
                                    val bgHVal = bgHAnim.value
                                    val winYVal = winYAnim.value
                                    val cornerVal = cornerAnim.value.coerceIn(0f, 1f)

                                    val curWDp = anchorWDp.value
                                    val curHDp = lerp(startHDp, endHDp, bgHVal).coerceAtLeast(24f)
                                    val curCenterYDp = lerp(startCenterYDp, endCenterYDp, winYVal)
                                    val leanScaleX = 1f + (abs(nudgeX) / maxNudgeXPx.coerceAtLeast(1f)) * 0.025f
                                    val leanScaleY = 1f + (abs(nudgeY) / maxNudgeYPx.coerceAtLeast(1f)) * 0.025f

                                    val pillR = minOf(curWDp, curHDp) * 0.5f
                                    val radiusDp = minOf(lerp(startHDp * 0.5f, 24f, cornerVal), pillR)
                                    val p = ((bgWVal + bgHVal) * 0.5f).coerceIn(0f, 1f)
                                    val velocityBoost = ((abs(bgWAnim.velocity) + abs(bgHAnim.velocity)) / 10f).coerceIn(0f, 1f)

                                    morphLayer.record(
                                        IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                                    ) {
                                        backdrop!!.drawInto(
                                            drawScope = this,
                                            density = density,
                                            targetCoordinates = coords,
                                            targetSize = size,
                                            paddingPx = 0f,
                                            transformBlock = {},
                                        )
                                    }

                                    val shader = morphShader!!
                                    val padPx = morphPad.toPx()
                                    val halfWPx = (curWDp * leanScaleX * 0.5f).dp.toPx()
                                    val halfHPx = (curHDp * leanScaleY * 0.5f).dp.toPx()
                                    val cxPx = padPx + anchorHalfW.dp.toPx() + nudgeX
                                    val cyPx = padPx + curCenterYDp.dp.toPx() + nudgeY
                                    val startAnchorCenterY = padPx + startCenterYDp.dp.toPx()
                                    shader.setFloatUniform("centerA", cxPx, startAnchorCenterY)
                                    shader.setFloatUniform("radiusA", 0f)
                                    shader.setFloatUniform("centerB", cxPx, cyPx)
                                    shader.setFloatUniform("halfSizeB", halfWPx, halfHPx)
                                    shader.setFloatUniform("radiusB", radiusDp.dp.toPx())
                                    shader.setFloatUniform("smoothness", 0f)
                                    shader.setFloatUniform("refractionHeight", (14f + 12f * p + 10f * velocityBoost).dp.toPx())
                                    shader.setFloatUniform("refractionAmount", (24f + 16f * p + 14f * velocityBoost).dp.toPx())
                                    shader.setFloatUniform("chromaticStrength", 0.65f + 1.0f * velocityBoost)

                                    val surf = appearance.surface.copy(
                                        alpha = (appearance.surface.alpha * lerp(1f, 1.15f, p)).coerceAtMost(0.62f),
                                    )
                                    val hi = appearance.highlight.copy(
                                        alpha = (appearance.highlight.alpha + 0.18f * velocityBoost).coerceAtMost(1f),
                                    )
                                    shader.setColorUniform("surfaceColor", surf.toArgb())
                                    shader.setColorUniform("highlightColor", hi.toArgb())
                                    shader.setColorUniform("shadowColor", appearance.shadow.toArgb())

                                    val shaderEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
                                    val chained = baseBackdropBlurEffect?.let { blur ->
                                        AndroidRenderEffect.createChainEffect(shaderEffect, blur)
                                    } ?: shaderEffect
                                    morphLayer.renderEffect = chained.asComposeRenderEffect()
                                    settledSnapshotKey = if (canReuseSettled) snapKey else null

                                    drawLayer(morphLayer)
                                },
                        )
                    } else {
                        // Fallback Liquid Glass surface (API < 33) with exact Honor GPU transform
                        Box(
                            modifier = Modifier
                                .padding(morphPad)
                                .width(anchorWDp)
                                .height(expandedHeight)
                                .graphicsLayer {
                                    val bgWVal = bgWAnim.value
                                    val bgHVal = bgHAnim.value
                                    val nudgeX = dragNudgeX.value
                                    val nudgeY = dragNudgeY.value
                                    val curWDp = anchorWDp.value
                                    val curHDp = lerp(startHDp, endHDp, bgHVal).coerceAtLeast(24f)
                                    val curCenterYDp = lerp(startCenterYDp, endCenterYDp, winYAnim.value)
                                    val leanScaleX = 1f + (abs(nudgeX) / maxNudgeXPx.coerceAtLeast(1f)) * 0.025f
                                    val leanScaleY = 1f + (abs(nudgeY) / maxNudgeYPx.coerceAtLeast(1f)) * 0.025f

                                    transformOrigin = TransformOrigin.Center
                                    translationX = nudgeX
                                    translationY = (curCenterYDp - endHDp * 0.5f).dp.toPx() + nudgeY
                                    scaleX = ((curWDp * leanScaleX) / anchorWDp.value).coerceIn(0.25f, 1.12f)
                                    scaleY = ((curHDp * leanScaleY) / endHDp).coerceIn(0.10f, 1.12f)
                                }
                                .liquidGlass(
                                    backdrop = backdrop,
                                    shape = {
                                        val curWDp = anchorWDp.value
                                        val curHDp = lerp(startHDp, endHDp, bgHAnim.value).coerceAtLeast(24f)
                                        val pillR = minOf(curWDp, curHDp) * 0.5f
                                        val rawCornerDp = lerp(startHDp * 0.5f, 24f, cornerAnim.value.coerceIn(0f, 1f))
                                        ContinuousRoundedRectangle(minOf(rawCornerDp, pillR).dp)
                                    },
                                    style = {
                                        LiquidGlassStyle(
                                            blurRadius = backdropBlurRadius,
                                            refractionHeight = 14.dp,
                                            refractionAmount = 24.dp,
                                            surfaceColor = appearance.surface,
                                            highlightColor = appearance.highlight,
                                            highlightWidth = 0.85.dp,
                                            shadowRadius = 24.dp,
                                            shadowOffsetY = 8.dp,
                                        )
                                    },
                                ),
                        )
                    }

                    // Fixed-size foreground content container driven purely on GPU graphicsLayer
                    // (0 recompositions & 0 layout passes per morph frame, matching HonorOneShotMorphMenu).
                    Box(
                        modifier = Modifier
                            .padding(morphPad)
                            .width(anchorWDp)
                            .height(expandedHeight)
                            .graphicsLayer {
                                val bgWVal = bgWAnim.value
                                val bgHVal = bgHAnim.value
                                val nudgeX = dragNudgeX.value
                                val nudgeY = dragNudgeY.value
                                val contentProgress = contentAnim.value.coerceIn(0f, 1f)
                                val curWDp = anchorWDp.value
                                val curHDp = lerp(startHDp, endHDp, bgHVal).coerceAtLeast(24f)
                                val curCenterYDp = lerp(startCenterYDp, endCenterYDp, winYAnim.value)
                                val leanScaleX = 1f + (abs(nudgeX) / maxNudgeXPx.coerceAtLeast(1f)) * 0.025f
                                val leanScaleY = 1f + (abs(nudgeY) / maxNudgeYPx.coerceAtLeast(1f)) * 0.025f

                                transformOrigin = TransformOrigin.Center
                                translationX = nudgeX
                                translationY = (curCenterYDp - endHDp * 0.5f).dp.toPx() + nudgeY
                                scaleX = ((curWDp * leanScaleX) / anchorWDp.value).coerceIn(0.25f, 1.12f)
                                scaleY = ((curHDp * leanScaleY) / endHDp).coerceIn(0.10f, 1.12f)
                                alpha = contentProgress
                                shape = cardClipShape
                                clip = true
                            },
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Spacer(modifier = Modifier.height(collapsedHeight))

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp),
                            ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(0.6.dp)
                                            .background(divider),
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))

                                    if (searchable) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(36.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f),
                                                )
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            DropdownSearchIcon(tint = textSecondary, modifier = Modifier.size(13.dp))
                                            Box(
                                                modifier = Modifier.weight(1f),
                                                contentAlignment = Alignment.CenterStart,
                                            ) {
                                                if (searchQuery.isEmpty() && searchHint.isNotEmpty()) {
                                                    Text(
                                                        text = searchHint,
                                                        color = textSecondary.copy(alpha = 0.7f),
                                                        fontSize = 13.sp,
                                                        maxLines = 1,
                                                        fontFamily = FontFamily.Default,
                                                    )
                                                }
                                                BasicTextField(
                                                    value = searchQuery,
                                                    onValueChange = { searchQuery = it },
                                                    singleLine = true,
                                                    cursorBrush = SolidColor(accentColor),
                                                    textStyle = TextStyle(
                                                        color = textPrimary,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        fontFamily = FontFamily.Default,
                                                    ),
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                            if (searchQuery.isNotEmpty()) {
                                                DropdownClearIcon(
                                                    tint = textSecondary,
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clickable { searchQuery = "" },
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                    }

                                    val listHeight = (expandedHeight - collapsedHeight - searchAreaHeightDp - 4.dp)
                                        .coerceAtLeast(120.dp)
                                    val currentSelected = latestSelectedItem
                                    val selectedKey = itemKey(currentSelected)
                                    val hoverPillColor = if (isDark) {
                                        Color.White.copy(alpha = 0.14f)
                                    } else {
                                        Color.Black.copy(alpha = 0.07f)
                                    }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(listHeight),
                                    ) {
                                        // Gliding liquid selection pill during hold-and-drag
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(itemRowHeightDp)
                                                .graphicsLayer {
                                                    translationY = pillYAnim.value -
                                                        (listState.firstVisibleItemIndex * itemStepPx + listState.firstVisibleItemScrollOffset)
                                                    alpha = pillAlphaAnim.value
                                                }
                                                .clip(CircleShape)
                                                .background(hoverPillColor),
                                        )

                                        LazyColumn(
                                            state = listState,
                                            modifier = Modifier.fillMaxSize(),
                                            contentPadding = PaddingValues(bottom = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(itemGapDp),
                                        ) {
                                            itemsIndexed(
                                                items = latestFiltered,
                                                key = { _, it -> itemKey(it) },
                                                contentType = { _, _ -> "liquid_dropdown_item" },
                                            ) { _, item ->
                                                val isSelected = itemKey(item) == selectedKey
                                                val subtitle = itemSubtitle?.invoke(item)
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(itemRowHeightDp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isSelected) accentColor.copy(alpha = 0.14f) else Color.Transparent,
                                                        )
                                                        .clickable {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            latestOnSelect(item)
                                                            latestOnExpandedChange(false)
                                                        }
                                                        .padding(horizontal = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    itemLeadingIcon?.invoke(item)
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = itemLabel(item),
                                                            color = if (isSelected) accentColor else textPrimary,
                                                            fontSize = 13.5.sp,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            fontFamily = FontFamily.Default,
                                                        )
                                                        if (!subtitle.isNullOrBlank()) {
                                                            Text(
                                                                text = subtitle,
                                                                color = textSecondary,
                                                                fontSize = 11.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                fontFamily = FontFamily.Default,
                                                            )
                                                        }
                                                    }
                                                    if (isSelected) {
                                                        DropdownCheckIcon(
                                                            tint = accentColor,
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                        }
                    }

                    // Keep the morphed trigger row unblurred & unscaled riding smoothly with the top edge
                    // while the underlying trigger stays hidden until the collapse morph completes.
                    Box(
                        modifier = Modifier
                            .padding(morphPad)
                            .width(anchorWDp)
                            .height(collapsedHeight)
                            .graphicsLayer {
                                val curHDp = lerp(startHDp, endHDp, bgHAnim.value).coerceAtLeast(24f)
                                val curCenterYDp = lerp(startCenterYDp, endCenterYDp, winYAnim.value)
                                val curTopDp = curCenterYDp - curHDp * 0.5f
                                translationX = dragNudgeX.value
                                translationY = curTopDp.dp.toPx() + dragNudgeY.value
                            },
                    ) {
                        DropdownTriggerRow(
                            item = latestSelectedItem,
                            itemKey = itemKey,
                            itemLabel = itemLabel,
                            selectedBadge = selectedBadge,
                            itemLeadingIcon = itemLeadingIcon,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            chevronTint = if (expanded) accentColor else textSecondary,
                            chevronRotation = chevronRotation,
                            height = collapsedHeight,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardClipShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnExpandedChange(false)
                                },
                        )
                    }
                }
            }
        }
    }

    // Trigger pill (44dp) with real Liquid Glass + Honor press-and-hold / drag-to-select gesture
    val triggerMod = Modifier
        .fillMaxWidth()
        .height(collapsedHeight)
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                anchorPosInRoot = coords.positionInRoot()
                anchorSize = coords.size
            }
        }
        .graphicsLayer { alpha = if (isMorphActive) 0f else 1f }
        .then(
            if (triggerBackdrop != null) {
                Modifier.liquidGlass(
                    backdrop = triggerBackdrop,
                    shape = { CircleShape },
                    style = {
                        LiquidGlassStyle(
                            blurRadius = 2.dp,
                            refractionHeight = 8.dp,
                            refractionAmount = 14.dp,
                            surfaceColor = appearance.surface,
                            highlightColor = appearance.highlight,
                            highlightWidth = 0.65.dp,
                            shadowRadius = 8.dp,
                            shadowOffsetY = 2.dp,
                        )
                    },
                )
            } else {
                Modifier
                    .clip(CircleShape)
                    .background(chipBg)
                    .border(0.75.dp, divider, CircleShape)
            },
        )
        .pointerInput(collapsedHeight, expandedHeight, searchable) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (isExpandedState) return@awaitEachGesture
                val startPos = down.position
                var lastPos = startPos
                var openedByHold = false
                var wasDragged = false
                var cancelledByScroll = false
                val holdJob = scope.launch {
                    delay(220L)
                    openedByHold = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnExpandedChange(true)
                    hoveredIndex = itemIndexAt(lastPos.x, lastPos.y)
                }
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: run {
                        cancelledByScroll = true
                        break
                    }
                    if (!change.pressed) {
                        if (!cancelledByScroll) {
                            change.consume()
                        }
                        break
                    }
                    lastPos = change.position
                    val delta = lastPos - startPos
                    if (!openedByHold) {
                        // Yield immediately to parent vertical scroll so touching the trigger to scroll never opens the menu.
                        if (change.isConsumed || delta.getDistance() > viewConfiguration.touchSlop) {
                            holdJob.cancel()
                            cancelledByScroll = true
                            break
                        }
                    } else {
                        wasDragged = wasDragged || delta.getDistance() > viewConfiguration.touchSlop
                        hoveredIndex = itemIndexAt(lastPos.x, lastPos.y)
                        updateDirectionalNudge(delta)
                    }
                    if (openedByHold) {
                        change.consume()
                    }
                }
                holdJob.cancel()
                releaseDirectionalNudge()
                if (cancelledByScroll) {
                    hoveredIndex = null
                    return@awaitEachGesture
                }
                if (!openedByHold) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    latestOnExpandedChange(true)
                } else if (wasDragged) {
                    val selected = hoveredIndex
                    hoveredIndex = null
                    val list = latestFiltered
                    if (selected != null && selected in list.indices) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnSelect(list[selected])
                        latestOnExpandedChange(false)
                    }
                } else {
                    hoveredIndex = null
                }
            }
        }

    Box(modifier = modifier.fillMaxWidth()) {
        DropdownTriggerRow(
            item = selectedItem,
            itemKey = itemKey,
            itemLabel = itemLabel,
            selectedBadge = selectedBadge,
            itemLeadingIcon = itemLeadingIcon,
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            chevronTint = textSecondary,
            chevronRotation = chevronRotation,
            height = collapsedHeight,
            modifier = triggerMod,
        )
    }
}

@Composable
private fun <T> DropdownTriggerRow(
    item: T,
    itemKey: (T) -> Any,
    itemLabel: (T) -> String,
    selectedBadge: ((T) -> String)?,
    itemLeadingIcon: (@Composable (T) -> Unit)?,
    textPrimary: Color,
    textSecondary: Color,
    chevronTint: Color,
    chevronRotation: Float,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(height)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedContent(
            targetState = item,
            contentKey = { itemKey(it) },
            transitionSpec = {
                (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(260, easing = FastOutSlowInEasing)))
                    .togetherWith(
                        fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                            scaleOut(targetScale = 0.94f, animationSpec = tween(180, easing = FastOutSlowInEasing)),
                    )
            },
            label = "dropdownTriggerItem",
            modifier = Modifier.weight(1f),
        ) { current ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemLeadingIcon?.invoke(current)
                Text(
                    text = itemLabel(current),
                    color = textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontFamily = FontFamily.Default,
                    modifier = Modifier.weight(1f),
                )
                val badge = selectedBadge?.invoke(current)
                if (!badge.isNullOrBlank()) {
                    Text(
                        text = badge,
                        color = textSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.Default,
                    )
                }
            }
        }
        DropdownChevronIcon(
            tint = chevronTint,
            modifier = Modifier
                .size(13.dp)
                .graphicsLayer { rotationZ = chevronRotation },
        )
    }
}

@Composable
private fun DropdownChevronIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.34f)
            lineTo(w * 0.50f, h * 0.68f)
            lineTo(w * 0.84f, h * 0.34f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun DropdownSearchIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.32f
        val center = Offset(size.width * 0.42f, size.height * 0.42f)
        val stroke = size.minDimension * 0.14f
        drawCircle(color = tint, radius = r, center = center, style = Stroke(width = stroke))
        drawLine(
            color = tint,
            start = Offset(center.x + r * 0.72f, center.y + r * 0.72f),
            end = Offset(size.width * 0.88f, size.height * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun DropdownClearIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.16f
        val p1 = size.minDimension * 0.22f
        val p2 = size.minDimension * 0.78f
        drawLine(tint, Offset(p1, p1), Offset(p2, p2), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(p2, p1), Offset(p1, p2), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun DropdownCheckIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.52f)
            lineTo(w * 0.40f, h * 0.76f)
            lineTo(w * 0.84f, h * 0.24f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
