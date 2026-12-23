package app.ruslin.glass.components

import android.graphics.Color as AndroidColor
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import app.ruslin.glass.core.ContinuousRoundedRectangle
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.physics.InteractiveHighlight
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Exact spring constants extracted from Honor MagicOS `/system/framework/framework.jar`
 * (`android.widget.HnPopupWindowOneShotAnimHelper.<clinit>`):
 *
 * SHOW:
 * - BG_WIDTH_INTERPOLATOR        : stiffness = 194.96f, damping = 19.55f -> dampingRatio = 0.7001f
 * - BG_HEIGHT_INTERPOLATOR       : stiffness = 194.96f, damping = 22.34f -> dampingRatio = 0.8000f
 * - BG_ROUND_CORNER_INTERPOLATOR : stiffness = 246.74f, damping = 31.42f -> dampingRatio = 1.0000f
 * - WINDOW_X_INTERPOLATOR        : stiffness = 194.96f, damping = 20.94f -> dampingRatio = 0.7498f
 * - WINDOW_Y_INTERPOLATOR        : stiffness = 322.27f, damping = 26.93f -> dampingRatio = 0.7501f
 * - ANCHOR_INTERPOLATOR          : stiffness = 438.65f, damping = 41.89f -> dampingRatio = 1.0000f
 * - ANCHOR_ALPHA_INTERPOLATOR    : stiffness = 1754.60f, damping = 83.78f -> dampingRatio = 1.0000f
 * - CONTENT_INTERPOLATOR         : stiffness = 631.65f, damping = 50.27f -> dampingRatio = 1.0000f
 *
 * EXIT (DISMISS):
 * - BG_WIDTH_EXIT_INTERPOLATOR   : stiffness = 438.65f, damping = 35.60f -> dampingRatio = 0.8499f
 * - BG_HEIGHT_EXIT_INTERPOLATOR  : stiffness = 438.65f, damping = 35.60f -> dampingRatio = 0.8499f
 * - BG_ROUND_EXIT_INTERPOLATOR   : stiffness = 438.65f, damping = 41.89f -> dampingRatio = 1.0000f
 * - WINDOW_X_EXIT_INTERPOLATOR   : stiffness = 631.65f, damping = 42.73f -> dampingRatio = 0.8501f
 * - WINDOW_Y_EXIT_INTERPOLATOR   : stiffness = 322.27f, damping = 30.52f -> dampingRatio = 0.8501f
 * - ANCHOR_EXIT_INTERPOLATOR     : stiffness = 438.65f, damping = 41.89f -> dampingRatio = 1.0000f
 * - CONTENT_EXIT_INTERPOLATOR    : stiffness = 631.65f, damping = 50.27f -> dampingRatio = 1.0000f
 * - HIGH_BLUR_RADIUS             : 15 (px)
 */
private const val HN_BG_WIDTH_SHOW_STIFFNESS = 194.96f
private const val HN_BG_WIDTH_SHOW_DAMPING = 0.7001f
private const val HN_BG_HEIGHT_SHOW_STIFFNESS = 194.96f
private const val HN_BG_HEIGHT_SHOW_DAMPING = 0.8000f
private const val HN_CORNER_SHOW_STIFFNESS = 246.74f
private const val HN_CORNER_SHOW_DAMPING = 1.0000f
private const val HN_WIN_X_SHOW_STIFFNESS = 194.96f
private const val HN_WIN_X_SHOW_DAMPING = 0.7498f
private const val HN_WIN_Y_SHOW_STIFFNESS = 322.27f
private const val HN_WIN_Y_SHOW_DAMPING = 0.7501f
private const val HN_ANCHOR_STIFFNESS = 438.65f
private const val HN_ANCHOR_DAMPING = 1.0000f
private const val HN_ANCHOR_ALPHA_STIFFNESS = 1754.60f
private const val HN_CONTENT_STIFFNESS = 631.65f
private const val HN_CONTENT_DAMPING = 1.0000f

private const val HN_BG_EXIT_STIFFNESS = 438.65f
private const val HN_BG_EXIT_DAMPING = 0.8499f
private const val HN_CORNER_EXIT_STIFFNESS = 438.65f
private const val HN_WIN_X_EXIT_STIFFNESS = 631.65f
private const val HN_WIN_X_EXIT_DAMPING = 0.8501f
private const val HN_WIN_Y_EXIT_STIFFNESS = 322.27f
private const val HN_WIN_Y_EXIT_DAMPING = 0.8501f
private const val HN_HIGH_BLUR_PX = 15f
private const val HN_BLUR_STEPS = 5 // 6 quantized RenderEffect buckets: 0, 3, 6, 9, 12, 15 px
private const val HN_BLUR_STEP_PX = HN_HIGH_BLUR_PX / HN_BLUR_STEPS
private const val HN_CARD_CORNER_DP = 24f

internal const val HONOR_ONESHOT_AGSL = """
uniform shader content;
uniform float2 centerA;
uniform float radiusA;
uniform float2 centerB;
uniform float2 halfSizeB;
uniform float radiusB;
uniform float smoothness;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float chromaticStrength;
layout(color) uniform half4 surfaceColor;
layout(color) uniform half4 highlightColor;
layout(color) uniform half4 shadowColor;

float smin(float a, float b, float k) {
    if (k <= 0.001) return min(a, b);
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float sdRoundedRect(float2 p, float2 halfSize, float r) {
    float rr = min(r, min(halfSize.x, halfSize.y));
    float2 q = abs(p) - (halfSize - float2(rr));
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rr;
}

float sdUnion(float2 p) {
    float dB = sdRoundedRect(p - centerB, halfSizeB, radiusB);
    if (radiusA <= 0.5) return dB;
    float dA = length(p - centerA) - radiusA;
    return smin(dA, dB, smoothness);
}

half4 main(float2 coord) {
    float sd = sdUnion(coord);
    if (sd > 18.0) return half4(0.0);

    float aa = smoothstep(1.5, -1.5, sd);
    if (aa <= 0.0) {
        float sh = shadowColor.a * exp(-sd * 0.22);
        return half4(shadowColor.rgb * sh, sh);
    }

    float eps = 1.5;
    float2 grad = float2(
        sdUnion(coord + float2(eps, 0.0)) - sdUnion(coord - float2(eps, 0.0)),
        sdUnion(coord + float2(0.0, eps)) - sdUnion(coord - float2(0.0, eps))
    );
    float2 normal = grad / max(length(grad), 0.0001);

    float edge = clamp(1.0 + sd / max(refractionHeight, 1.0), 0.0, 1.0);
    float intensity = 1.0 - sqrt(max(0.0, 1.0 - edge * edge));
    float2 baseOffset = intensity * refractionAmount * normal;
    float2 refracted = coord - baseOffset;

    float2 disp = baseOffset * (0.08 * chromaticStrength);
    half r = content.eval(refracted + disp).r;
    half g = content.eval(refracted).g;
    half b = content.eval(refracted - disp).b;
    half a = content.eval(refracted).a;
    half4 bg = half4(r, g, b, a);

    bg.rgb = mix(bg.rgb, surfaceColor.rgb, surfaceColor.a);

    float rim = smoothstep(-2.4, -0.2, sd);
    float topLeftBias = clamp(dot(normal, float2(-0.6, -0.8)) * 0.5 + 0.5, 0.25, 1.0);
    bg.rgb += highlightColor.rgb * (highlightColor.a * rim * topLeftBias * 0.85);

    return bg * aa;
}
"""

/**
 * Anchor corner for [HonorOneShotMorphMenu] expansion.
 * - [TopEnd]: button sits on the top-right; card expands leftward and downward.
 * - [TopStart]: button sits on the top-left; card expands rightward and downward.
 */
enum class MorphMenuAnchor {
    TopEnd,
    TopStart,
}

/**
 * Separate Compose implementation of Honor MagicOS's `HnPopupWindowOneShotAnimHelper`
 * (`OneShotPrimaryMenushow` / `OneShotPrimaryMenuDismiss`), kept in its own file for side-by-side comparison
 * with [LiquidMorphMenu].
 */
@Composable
fun HonorOneShotMorphMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    items: List<LiquidMorphMenuItem> = emptyList(),
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    collapsedSize: Dp = 44.dp,
    expandedWidth: Dp = 224.dp,
    itemHeight: Dp = 44.dp,
    maxExpandedHeight: Dp = 360.dp,
    expandedHeightOverride: Dp? = null,
    anchor: MorphMenuAnchor = MorphMenuAnchor.TopEnd,
    backdropBlurRadius: Dp = 1.dp,
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
    triggerContent: (@Composable () -> Unit)? = null,
    customContent: (@Composable () -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val initVal = if (expanded) 1f else 0f

    // 8 independent spring channels matching HnPopupWindowOneShotAnimHelper's ValueAnimators:
    val winXAnim = remember { Animatable(initVal) }
    val winYAnim = remember { Animatable(initVal) }
    val bgWAnim = remember { Animatable(initVal) }
    val bgHAnim = remember { Animatable(initVal) }
    val cornerAnim = remember { Animatable(initVal) }
    val anchorAnim = remember { Animatable(initVal) }
    val anchorAlphaAnim = remember { Animatable(if (expanded) 0f else 1f) }
    val contentAnim = remember { Animatable(initVal) }
    var firstRun by remember { mutableStateOf(true) }

    // Keep morph surface & content mounted only while expanded or actively closing so idle
    // closed menus hold minimal memory while avoiding mid-animation reallocations.
    var isMorphActive by remember { mutableStateOf(expanded) }
    var isMorphSettled by remember { mutableStateOf(expanded) }
    if (expanded && !isMorphActive) {
        isMorphActive = true
    }

    var hoveredIndex by remember { mutableStateOf<Int?>(null) }
    val pillYAnim = remember { Animatable(0f) }
    val pillAlphaAnim = remember { Animatable(0f) }
    val dragNudgeX = remember { Animatable(0f) }
    val dragNudgeY = remember { Animatable(0f) }

    val interactiveHighlight = remember(scope) {
        InteractiveHighlight(animationScope = scope)
    }

    // Dynamic height cap: switch to LazyColumn automatically when item count exceeds maxExpandedHeight.
    val fullContentHeight = (itemHeight * items.size) + 16.dp
    val isScrollable = customContent == null && fullContentHeight > maxExpandedHeight
    val expandedHeight = expandedHeightOverride ?: if (isScrollable) maxExpandedHeight else fullContentHeight
    val isStart = anchor == MorphMenuAnchor.TopStart
    val dirX = if (isStart) 1f else -1f
    val boxAlign = if (isStart) Alignment.TopStart else Alignment.TopEnd

    // Pre-cache quantized RenderEffects (matching Honor's quantizeBlur + HIGH_BLUR_RADIUS = 15px)
    // and base backdrop blur so zero RenderEffects are allocated during animation frames.
    val cachedBlurEffects: Array<ComposeRenderEffect?> = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Array(HN_BLUR_STEPS + 1) { step ->
                if (step == 0) {
                    null
                } else {
                    val r = step * HN_BLUR_STEP_PX
                    AndroidRenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
                        .asComposeRenderEffect()
                }
            }
        } else {
            arrayOfNulls(HN_BLUR_STEPS + 1)
        }
    }
    val baseBackdropBlurEffect = remember(density, backdropBlurRadius) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdropBlurRadius > 0.dp) {
            val blurPx = with(density) { backdropBlurRadius.toPx() }
            AndroidRenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        } else {
            null
        }
    }
    val cardClipShape = remember { ContinuousRoundedRectangle(HN_CARD_CORNER_DP.dp) }
    val pillClipShape = remember { ContinuousRoundedRectangle(18.dp) }

    fun blurEffectFor(blurPx: Float): ComposeRenderEffect? {
        val bucket = (blurPx / HN_BLUR_STEP_PX).roundToInt().coerceIn(0, HN_BLUR_STEPS)
        return cachedBlurEffects[bucket]
    }

    LaunchedEffect(hoveredIndex) {
        val idx = hoveredIndex
        if (idx != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            val targetY = with(density) { (8.dp + itemHeight * idx).toPx() }
            if (pillAlphaAnim.value < 0.05f) {
                pillYAnim.snapTo(targetY)
            } else {
                launch {
                    pillYAnim.animateTo(targetY, spring(dampingRatio = 0.74f, stiffness = 460f))
                }
            }
            launch {
                pillAlphaAnim.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 600f))
            }
        } else {
            pillAlphaAnim.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 500f))
        }
    }

    LaunchedEffect(expanded) {
        if (!expanded) {
            hoveredIndex = null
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
                launch { winXAnim.animateTo(1f, spring(HN_WIN_X_SHOW_DAMPING, HN_WIN_X_SHOW_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { winYAnim.animateTo(1f, spring(HN_WIN_Y_SHOW_DAMPING, HN_WIN_Y_SHOW_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { bgWAnim.animateTo(1f, spring(HN_BG_WIDTH_SHOW_DAMPING, HN_BG_WIDTH_SHOW_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { bgHAnim.animateTo(1f, spring(HN_BG_HEIGHT_SHOW_DAMPING, HN_BG_HEIGHT_SHOW_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { cornerAnim.animateTo(1f, spring(HN_CORNER_SHOW_DAMPING, HN_CORNER_SHOW_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { anchorAnim.animateTo(1f, spring(HN_ANCHOR_DAMPING, HN_ANCHOR_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { anchorAlphaAnim.animateTo(0f, spring(1f, HN_ANCHOR_ALPHA_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { contentAnim.animateTo(1f, spring(HN_CONTENT_DAMPING, HN_CONTENT_STIFFNESS, visibilityThreshold = 0.001f)) }
            } else {
                // Exact Honor OneShot EXIT springs
                launch { winXAnim.animateTo(0f, spring(HN_WIN_X_EXIT_DAMPING, HN_WIN_X_EXIT_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { winYAnim.animateTo(0f, spring(HN_WIN_Y_EXIT_DAMPING, HN_WIN_Y_EXIT_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { bgWAnim.animateTo(0f, spring(HN_BG_EXIT_DAMPING, HN_BG_EXIT_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { bgHAnim.animateTo(0f, spring(HN_BG_EXIT_DAMPING, HN_BG_EXIT_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { cornerAnim.animateTo(0f, spring(1f, HN_CORNER_EXIT_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { anchorAnim.animateTo(0f, spring(1f, HN_ANCHOR_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { anchorAlphaAnim.animateTo(1f, spring(1f, HN_ANCHOR_STIFFNESS, visibilityThreshold = 0.001f)) }
                launch { contentAnim.animateTo(0f, spring(1f, HN_CONTENT_STIFFNESS, visibilityThreshold = 0.001f)) }
            }
        }
        appearance.setTouching(false, SystemClock.uptimeMillis())
        isMorphSettled = expanded
        if (!expanded) {
            isMorphActive = false
        }
    }

    // Static layout metrics (zero Animatable reads in composition!)
    val startSizeDp = collapsedSize.value
    val endWDp = expandedWidth.value
    val endHDp = expandedHeight.value
    val expandedWPx = with(density) { expandedWidth.toPx() }
    val expandedHPx = with(density) { expandedHeight.toPx() }
    val collapsedPx = with(density) { collapsedSize.toPx() }
    val itemHPx = with(density) { itemHeight.toPx() }
    val verticalPadPx = with(density) { 8.dp.toPx() }
    val maxNudgeXPx = with(density) { 8.dp.toPx() }
    val maxNudgeYPx = with(density) { 10.dp.toPx() }

    fun itemIndexAt(menuX: Float, menuY: Float): Int? {
        if (items.isEmpty()) return null
        if (menuX < -24f || menuX > expandedWPx + 24f) return null
        val relY = menuY - verticalPadPx
        val maxY = minOf(itemHPx * items.size, expandedHPx - verticalPadPx * 2f)
        if (relY < 0f || relY > maxY) return null
        return (relY / itemHPx).toInt().coerceIn(0, items.lastIndex)
    }

    fun updateDirectionalNudge(deltaFromStart: Offset) {
        val nx = (tanh((deltaFromStart.x / (expandedWPx * 0.45f)).toDouble()).toFloat()) * maxNudgeXPx
        val ny = (tanh((deltaFromStart.y / (expandedHPx * 0.45f)).toDouble()).toFloat()) * maxNudgeYPx
        scope.launch { dragNudgeX.snapTo(nx) }
        scope.launch { dragNudgeY.snapTo(ny) }
    }

    fun releaseDirectionalNudge() {
        scope.launch { dragNudgeX.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 260f)) }
        scope.launch { dragNudgeY.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 260f)) }
    }

    val isExpandedState by rememberUpdatedState(expanded)
    val latestItems by rememberUpdatedState(items)
    val hasCustomContent = customContent != null

    Box(
        modifier = modifier
            .size(collapsedSize)
            .pointerInput(collapsedSize, expandedWidth, itemHeight, maxExpandedHeight, anchor, hasCustomContent) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (isExpandedState) return@awaitEachGesture
                    down.consume()
                    val startPos = down.position
                    var lastPos = startPos
                    var openedByHold = false
                    var wasDragged = false
                    val holdJob = scope.launch {
                        delay(160L)
                        openedByHold = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onExpandedChange(true)
                        if (!hasCustomContent) {
                            val menuX = if (isStart) lastPos.x else lastPos.x + (expandedWPx - collapsedPx)
                            hoveredIndex = itemIndexAt(menuX, lastPos.y)
                        }
                    }
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        lastPos = change.position
                        val delta = lastPos - startPos
                        if (!openedByHold && delta.getDistance() > viewConfiguration.touchSlop) {
                            holdJob.cancel()
                            openedByHold = true
                            wasDragged = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onExpandedChange(true)
                        }
                        if (openedByHold) {
                            wasDragged = wasDragged || delta.getDistance() > viewConfiguration.touchSlop
                            if (!hasCustomContent) {
                                val menuX = if (isStart) lastPos.x else lastPos.x + (expandedWPx - collapsedPx)
                                val menuY = lastPos.y
                                hoveredIndex = itemIndexAt(menuX, menuY)
                            }
                            updateDirectionalNudge(delta)
                        }
                        change.consume()
                    }
                    holdJob.cancel()
                    releaseDirectionalNudge()
                    if (!openedByHold) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onExpandedChange(true)
                    } else if (wasDragged && !hasCustomContent) {
                        val selected = hoveredIndex
                        hoveredIndex = null
                        if (selected != null && selected in latestItems.indices) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onExpandedChange(false)
                            latestItems[selected].onClick()
                        }
                    } else {
                        hoveredIndex = null
                    }
                }
            },
    ) {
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
        val useShader = morphShader != null && backdrop != null

        if (useShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Single-allocation morphBox: small when idle closed, fixed full overshoot bounds
            // during the entire open/close cycle so the GPU offscreen texture never reallocates.
            val morphPad = 28.dp
            val morphBoxW = if (isMorphActive) expandedWidth + morphPad * 2 + 24.dp else collapsedSize + morphPad * 2
            val morphBoxH = if (isMorphActive) expandedHeight + morphPad * 2 + 48.dp else collapsedSize + morphPad * 2

            Box(
                modifier = Modifier
                    .wrapContentSize(align = boxAlign, unbounded = true)
                    .offset(x = if (isStart) -morphPad else morphPad, y = -morphPad)
                    .size(morphBoxW, morphBoxH)
                    .onGloballyPositioned { morphCoords = it }
                    .drawWithContent {
                        val coords = morphCoords ?: return@drawWithContent
                        if (!coords.isAttached || size.width <= 0f || size.height <= 0f) return@drawWithContent

                        val nudgeX = dragNudgeX.value
                        val nudgeY = dragNudgeY.value
                        val canReuseSettled = expanded && isMorphSettled && abs(nudgeX) < 0.01f && abs(nudgeY) < 0.01f
                        val snapKey = Triple(size, appearance.surface.toArgb(), appearance.highlight.toArgb())
                        if (canReuseSettled && settledSnapshotKey == snapKey) {
                            // Reuse cached RenderNode while scrolling inner lists so AGSL + 1.6MP backdrop don't rerun every frame.
                            drawLayer(morphLayer)
                            return@drawWithContent
                        }

                        // Defer all spring reads into the draw phase (0 recompositions per frame).
                        val bgWVal = bgWAnim.value
                        val bgHVal = bgHAnim.value
                        val winXVal = winXAnim.value
                        val winYVal = winYAnim.value
                        val cornerVal = cornerAnim.value.coerceIn(0f, 1f)

                        val curWDp = lerp(startSizeDp, endWDp, bgWVal).coerceAtLeast(20f)
                        val curHDp = lerp(startSizeDp, endHDp, bgHVal).coerceAtLeast(20f)
                        val curCenterXDp = lerp(dirX * startSizeDp * 0.5f, dirX * endWDp * 0.5f, winXVal)
                        val curCenterYDp = lerp(startSizeDp * 0.5f, endHDp * 0.5f, winYVal)
                        val boxTopOffsetDp = curCenterYDp - curHDp * 0.5f

                        val leanScaleX = 1f + (abs(nudgeX) / maxNudgeXPx.coerceAtLeast(1f)) * 0.028f
                        val leanScaleY = 1f + (abs(nudgeY) / maxNudgeYPx.coerceAtLeast(1f)) * 0.028f
                        val activeWDp = curWDp * leanScaleX
                        val activeHDp = curHDp * leanScaleY

                        val pillR = minOf(curWDp, curHDp) * 0.5f
                        val radiusDp = minOf(lerp(startSizeDp * 0.5f, HN_CARD_CORNER_DP, cornerVal), pillR)
                        val p = ((bgWVal + bgHVal) * 0.5f).coerceIn(0f, 1f)
                        val velocityBoost = ((abs(bgWAnim.velocity) + abs(bgHAnim.velocity)) / 10f).coerceIn(0f, 1f)

                        val headProgress = (1f - p / 0.30f).coerceIn(0f, 1f)
                        val headR = startSizeDp * 0.5f * headProgress
                        val neckK = 24f * (abs(boxTopOffsetDp) / 8f).coerceIn(0f, 1f)

                        val padPx = morphPad.toPx()
                        val originX = if (isStart) padPx else size.width - padPx
                        val originY = padPx
                        val wPx = activeWDp.dp.toPx()
                        val hPx = activeHDp.dp.toPx()
                        val cxPx = originX + curCenterXDp.dp.toPx() + nudgeX
                        val cyPx = originY + curCenterYDp.dp.toPx() + nudgeY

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
                        shader.setFloatUniform("centerA", originX + dirX * collapsedPx * 0.5f, originY + collapsedPx * 0.5f)
                        shader.setFloatUniform("radiusA", headR.dp.toPx())
                        shader.setFloatUniform("centerB", cxPx, cyPx)
                        shader.setFloatUniform("halfSizeB", wPx * 0.5f, hPx * 0.5f)
                        shader.setFloatUniform("radiusB", radiusDp.dp.toPx())
                        shader.setFloatUniform("smoothness", neckK.dp.toPx())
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
            // Fallback glass surface (API < 33 or null backdrop) with fully deferred draw/layer reads.
            val baseW = if (isMorphActive) expandedWidth else collapsedSize
            val baseH = if (isMorphActive) expandedHeight else collapsedSize
            val baseWDp = baseW.value
            val baseHDp = baseH.value

            Box(
                modifier = Modifier
                    .wrapContentSize(align = boxAlign, unbounded = true)
                    .size(baseW, baseH)
                    .graphicsLayer {
                        val bgWVal = bgWAnim.value
                        val bgHVal = bgHAnim.value
                        val nudgeX = dragNudgeX.value
                        val nudgeY = dragNudgeY.value
                        val curWDp = lerp(startSizeDp, endWDp, bgWVal).coerceAtLeast(20f)
                        val curHDp = lerp(startSizeDp, endHDp, bgHVal).coerceAtLeast(20f)
                        val curCenterXDp = lerp(dirX * startSizeDp * 0.5f, dirX * endWDp * 0.5f, winXAnim.value)
                        val curCenterYDp = lerp(startSizeDp * 0.5f, endHDp * 0.5f, winYAnim.value)
                        val leanScaleX = 1f + (abs(nudgeX) / maxNudgeXPx.coerceAtLeast(1f)) * 0.028f
                        val leanScaleY = 1f + (abs(nudgeY) / maxNudgeYPx.coerceAtLeast(1f)) * 0.028f

                        transformOrigin = TransformOrigin.Center
                        translationX = (curCenterXDp - dirX * baseWDp * 0.5f).dp.toPx() + nudgeX
                        translationY = (curCenterYDp - baseHDp * 0.5f).dp.toPx() + nudgeY
                        scaleX = ((curWDp * leanScaleX) / baseWDp).coerceIn(0.15f, 1.25f)
                        scaleY = ((curHDp * leanScaleY) / baseHDp).coerceIn(0.15f, 1.25f)
                    }
                    .liquidGlass(
                        backdrop = backdrop,
                        shape = {
                            val curWDp = lerp(startSizeDp, endWDp, bgWAnim.value).coerceAtLeast(20f)
                            val curHDp = lerp(startSizeDp, endHDp, bgHAnim.value).coerceAtLeast(20f)
                            val pillR = minOf(curWDp, curHDp) * 0.5f
                            val rawCornerDp = lerp(startSizeDp * 0.5f, HN_CARD_CORNER_DP, cornerAnim.value.coerceIn(0f, 1f))
                            ContinuousRoundedRectangle(minOf(rawCornerDp, pillR).dp)
                        },
                        style = {
                            val p = ((bgWAnim.value + bgHAnim.value) * 0.5f).coerceIn(0f, 1f)
                            val velocityBoost = ((abs(bgWAnim.velocity) + abs(bgHAnim.velocity)) / 10f).coerceIn(0f, 1f)
                            val leanBoost = ((abs(dragNudgeX.value) + abs(dragNudgeY.value)) / (maxNudgeXPx + maxNudgeYPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            LiquidGlassStyle(
                                blurRadius = backdropBlurRadius,
                                refractionHeight = (14f + 12f * p + 8f * velocityBoost + 4f * leanBoost).dp,
                                refractionAmount = (26f + 16f * p + 16f * velocityBoost + 6f * leanBoost).dp,
                                depthEffect = true,
                                chromaticAberration = true,
                                chromaticAberrationStrength = 0.65f + 0.90f * velocityBoost + 0.25f * leanBoost,
                                vibrancy = 1f + 0.18f * velocityBoost,
                                surfaceColor = appearance.surface.copy(
                                    alpha = (appearance.surface.alpha * lerp(1f, 1.15f, p)).coerceAtMost(0.62f),
                                ),
                                highlightColor = appearance.highlight.copy(
                                    alpha = (appearance.highlight.alpha + 0.18f * velocityBoost + 0.08f * leanBoost).coerceAtMost(1f),
                                ),
                                shadowRadius = lerp(10f, 24f, p).dp,
                                shadowOffsetY = lerp(3f, 10f, p).dp,
                                shadowColor = appearance.shadow,
                            )
                        },
                    ),
            )
        }

        // Menu content container: mounted only while expanded/closing, fixed layout size
        // (expandedWidth x expandedHeight) so all morph translation, scale, alpha, and quantized
        // blur run purely on the GPU graphicsLayer with 0 recompositions and 0 layout passes.
        if (isMorphActive) {
            Box(
                modifier = Modifier
                    .wrapContentSize(align = boxAlign, unbounded = true)
                    .size(expandedWidth, expandedHeight)
                    .graphicsLayer {
                        val bgWVal = bgWAnim.value
                        val bgHVal = bgHAnim.value
                        val nudgeX = dragNudgeX.value
                        val nudgeY = dragNudgeY.value
                        val contentProgress = contentAnim.value.coerceIn(0f, 1f)

                        val curWDp = lerp(startSizeDp, endWDp, bgWVal).coerceAtLeast(20f)
                        val curHDp = lerp(startSizeDp, endHDp, bgHVal).coerceAtLeast(20f)
                        val curCenterXDp = lerp(dirX * startSizeDp * 0.5f, dirX * endWDp * 0.5f, winXAnim.value)
                        val curCenterYDp = lerp(startSizeDp * 0.5f, endHDp * 0.5f, winYAnim.value)
                        val leanScaleX = 1f + (abs(nudgeX) / maxNudgeXPx.coerceAtLeast(1f)) * 0.028f
                        val leanScaleY = 1f + (abs(nudgeY) / maxNudgeYPx.coerceAtLeast(1f)) * 0.028f

                        transformOrigin = TransformOrigin.Center
                        translationX = (curCenterXDp - dirX * endWDp * 0.5f).dp.toPx() + nudgeX
                        translationY = (curCenterYDp - endHDp * 0.5f).dp.toPx() + nudgeY
                        scaleX = ((curWDp * leanScaleX) / endWDp).coerceIn(0.25f, 1.12f)
                        scaleY = ((curHDp * leanScaleY) / endHDp).coerceIn(0.25f, 1.12f)
                        alpha = contentProgress
                        shape = cardClipShape
                        clip = true
                        renderEffect = blurEffectFor(HN_HIGH_BLUR_PX * (1f - contentProgress))
                    }
                    .then(if (customContent == null) interactiveHighlight.modifier else Modifier)
                    .then(
                        if (!isScrollable && customContent == null) {
                            Modifier.pointerInput(expanded, items) {
                                if (!expanded) return@pointerInput
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val startPos = down.position
                                    hoveredIndex = itemIndexAt(startPos.x, startPos.y)
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        val delta = change.position - startPos
                                        hoveredIndex = itemIndexAt(change.position.x, change.position.y)
                                        updateDirectionalNudge(delta)
                                        change.consume()
                                    }
                                    releaseDirectionalNudge()
                                    val selected = hoveredIndex
                                    hoveredIndex = null
                                    if (selected != null && selected in items.indices) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onExpandedChange(false)
                                        items[selected].onClick()
                                    }
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (customContent != null) {
                    customContent()
                } else if (isScrollable) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        itemsIndexed(
                            items = items,
                            key = { index, item -> "${index}_${item.label}" },
                        ) { _, item ->
                            HonorMenuItemRow(
                                item = item,
                                itemHeight = itemHeight,
                                appearance = appearance,
                                modifier = Modifier.clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onExpandedChange(false)
                                    item.onClick()
                                },
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight)
                            .padding(horizontal = 6.dp)
                            .graphicsLayer {
                                translationY = pillYAnim.value
                                alpha = pillAlphaAnim.value
                            }
                            .clip(pillClipShape)
                            .background(appearance.ink.copy(alpha = 0.12f)),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 8.dp),
                    ) {
                        items.forEach { item ->
                            HonorMenuItemRow(
                                item = item,
                                itemHeight = itemHeight,
                                appearance = appearance,
                            )
                        }
                    }
                }
            }
        }

        // Honor mCaptureAnchorImageView (updateAnchorAndShapeRect + lambda$startAnimation$6/$7):
        // Always mounted with deferred graphicsLayer reads (0 recompositions during morph).
        Box(
            modifier = Modifier
                .align(boxAlign)
                .size(collapsedSize)
                .graphicsLayer {
                    val curWDp = lerp(startSizeDp, endWDp, bgWAnim.value).coerceAtLeast(20f)
                    val curHDp = lerp(startSizeDp, endHDp, bgHAnim.value).coerceAtLeast(20f)
                    val curCenterXDp = lerp(dirX * startSizeDp * 0.5f, dirX * endWDp * 0.5f, winXAnim.value)
                    val curCenterYDp = lerp(startSizeDp * 0.5f, endHDp * 0.5f, winYAnim.value)
                    val minBgScale = minOf(curWDp / startSizeDp, curHDp / startSizeDp).coerceIn(0.8f, 2.2f)
                    val anchorProgress = anchorAnim.value.coerceIn(0f, 1f)

                    translationX = (curCenterXDp - dirX * startSizeDp * 0.5f).dp.toPx() + dragNudgeX.value
                    translationY = (curCenterYDp - startSizeDp * 0.5f).dp.toPx() + dragNudgeY.value
                    alpha = anchorAlphaAnim.value.coerceIn(0f, 1f)
                    scaleX = minBgScale
                    scaleY = minBgScale
                    renderEffect = blurEffectFor(HN_HIGH_BLUR_PX * anchorProgress)
                },
            contentAlignment = Alignment.Center,
        ) {
            if (triggerContent != null) {
                triggerContent()
            } else {
                val dotColor = appearance.ink
                Canvas(modifier = Modifier.size(20.dp)) {
                    val r = 2.dp.toPx()
                    val cy = size.height / 2f
                    val gap = 5.5.dp.toPx()
                    val cx = size.width / 2f
                    drawCircle(color = dotColor, radius = r, center = Offset(cx - gap, cy))
                    drawCircle(color = dotColor, radius = r, center = Offset(cx, cy))
                    drawCircle(color = dotColor, radius = r, center = Offset(cx + gap, cy))
                }
            }
        }
    }
}

@Composable
private fun HonorMenuItemRow(
    item: LiquidMorphMenuItem,
    itemHeight: Dp,
    appearance: RegularGlassAppearance,
    modifier: Modifier = Modifier,
) {
    val itemColor = if (item.destructive) Color(0xFFFF3B30) else appearance.ink
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(itemHeight)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = item.label,
            color = itemColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        if (item.icon != null) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.label,
                tint = itemColor.copy(alpha = 0.85f),
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/**
 * Invokes Honor MagicOS's native system `com.hihonor.android.widget.PopupWindowEx.showAsFollowHandPopupFromAnchor`
 * (backed by `android.widget.HnPopupWindowOneShotAnimHelper` in `/system/framework/framework.jar`)
 * when running on a real Honor MagicOS device.
 */
@Composable
fun MagicOsNativeOneShotButton(
    items: List<LiquidMorphMenuItem>,
    appearance: RegularGlassAppearance,
    modifier: Modifier = Modifier,
    collapsedSize: Dp = 44.dp,
) {
    val isDark = appearance.targetDark
    val inkArgb = appearance.ink.toArgb()
    AndroidView(
        modifier = modifier.size(collapsedSize),
        factory = { ctx ->
            // Override Honor's View.getOneShotRadius() & getOneShotStartType() hooks in framework.jar
            // so PopupWindow.isUseOneShotAnim(anchorView) returns true!
            object : FrameLayout(ctx) {
                @Suppress("unused")
                fun getOneShotRadius(): Float = width * 0.5f

                @Suppress("unused")
                fun getOneShotStartType(): Int = 0
            }.apply {
                val bgColor = if (isDark) AndroidColor.argb(175, 42, 42, 46) else AndroidColor.argb(210, 245, 245, 250)
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(bgColor)
                    setStroke(1, if (isDark) AndroidColor.argb(80, 255, 255, 255) else AndroidColor.argb(180, 255, 255, 255))
                }
                background = bg
                configureHonorOneShotAnchorTags(this, bgColor)

                val label = TextView(ctx).apply {
                    text = "•••"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(inkArgb)
                    gravity = Gravity.CENTER
                }
                addView(
                    label,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                setOnClickListener { anchorView ->
                    val curBgColor = if (appearance.targetDark) {
                        AndroidColor.argb(175, 42, 42, 46)
                    } else {
                        AndroidColor.argb(210, 245, 245, 250)
                    }
                    configureHonorOneShotAnchorTags(anchorView, curBgColor)
                    showMagicOsNativeOneShotPopup(anchorView, items, appearance.targetDark, curBgColor)
                }
            }
        },
        update = { frame ->
            val bgColor = if (isDark) AndroidColor.argb(175, 42, 42, 46) else AndroidColor.argb(210, 245, 245, 250)
            val bg = frame.background as? GradientDrawable
            bg?.setColor(bgColor)
            configureHonorOneShotAnchorTags(frame, bgColor)
            (frame.getChildAt(0) as? TextView)?.setTextColor(inkArgb)
        },
    )
}

private fun configureHonorOneShotAnchorTags(anchorView: View, bgColor: Int) {
    val res = anchorView.resources
    // 1. hnmenu_oneshot_color_bg -> satisfies HnPopupWindowOneShotAnimHelper.isColorBg(anchor)
    val colorBgId = res.getIdentifier("hnmenu_oneshot_color_bg", "id", "androidhnext")
    if (colorBgId > 0) {
        runCatching { anchorView.setTag(colorBgId, bgColor) }
    }
    // 2. Keep hnmenu_oneshot_dismiss_no_reserve unset (or 0) so needVisibility() returns true
    //    and Honor's HnPopupWindowOneShotAnimHelper automatically hides the 3-dot button during morph.
    val noReserveId = res.getIdentifier("hnmenu_oneshot_dismiss_no_reserve", "id", "androidhnext").takeIf { it > 0 } ?: 0x02100159
    runCatching { anchorView.setTag(noReserveId, null) }
    // 3. ONE_SHOT_START_TYPE (0x0210015a = 0 -> Follow/OneShot from anchor)
    runCatching { anchorView.setTag(0x0210015a, 0) }
}

private fun showMagicOsNativeOneShotPopup(
    anchorView: View,
    items: List<LiquidMorphMenuItem>,
    isDark: Boolean,
    bgColor: Int,
) {
    val ctx = anchorView.context
    val dm = ctx.resources.displayMetrics
    val widthPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 224f, dm).roundToInt()
    val itemHPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 44f, dm).roundToInt()
    val padVPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, dm).roundToInt()
    val padHPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16f, dm).roundToInt()
    val radiusPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24f, dm)

    var popupRef: PopupWindow? = null
    // Leave container background null on HwPopupWindow so MagicOS's single native
    // LIQUID_GLASS_TRANSPARENT surface renders cleanly with zero double-layer overlap.
    val container = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, padVPx, 0, padVPx)
    }

    items.forEach { item ->
        val row = TextView(ctx).apply {
            text = item.label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(
                if (item.destructive) {
                    AndroidColor.rgb(255, 59, 48)
                } else if (isDark) {
                    AndroidColor.WHITE
                } else {
                    AndroidColor.BLACK
                },
            )
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padHPx, 0, padHPx, 0)
            setOnClickListener {
                popupRef?.dismiss()
                item.onClick()
            }
        }
        container.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, itemHPx))
    }

    val heightPx = itemHPx * items.size + padVPx * 2

    // Match HwPopupWindow's UI_MODE_NIGHT to the app's Light/Dark glass theme so MagicOS
    // picks ALPHA_LIGHT (bright frosted glass) in Light mode and ALPHA_DARK in Dark mode.
    val themedCtx = run {
        val cfg = android.content.res.Configuration(ctx.resources.configuration)
        cfg.uiMode = (cfg.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (isDark) {
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            } else {
                android.content.res.Configuration.UI_MODE_NIGHT_NO
            }
        ctx.createConfigurationContext(cfg)
    }

    // Instantiate Honor's real com.hihonor.android.widget.HwPopupWindow(Context) so mContext,
    // blur, and LIQUID_GLASS_TRANSPARENT material initialize cleanly with the matched light/dark theme.
    val popup: PopupWindow = runCatching {
        val hwClass = Class.forName("com.hihonor.android.widget.HwPopupWindow")
        val ctor = hwClass.getConstructor(android.content.Context::class.java)
        (ctor.newInstance(themedCtx) as PopupWindow).apply {
            contentView = container
            width = widthPx
            height = heightPx
            isFocusable = true
        }
    }.getOrElse {
        PopupWindow(container, widthPx, heightPx, true).apply {
            setBackgroundDrawable(
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = radiusPx
                    setColor(if (isDark) AndroidColor.argb(230, 42, 42, 46) else AndroidColor.argb(235, 248, 248, 252))
                },
            )
        }
    }.apply {
        isOutsideTouchable = true
        elevation = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12f, dm)
        // Enable Honor system blur + LIQUID_GLASS_TRANSPARENT (fallback FROSTED_GLASS_TRANSPARENCY)
        runCatching {
            this::class.java.getMethod("setBlurEnabled", Boolean::class.javaPrimitiveType).invoke(this, true)
        }
        runCatching {
            this::class.java.getMethod("setCornerRadius", Float::class.javaPrimitiveType).invoke(this, radiusPx)
        }
        runCatching {
            val styleTypeClass = Class.forName("com.hihonor.android.widget.transparency.style.StyleType")
            val valueOf = styleTypeClass.getMethod("valueOf", String::class.java)
            val style = runCatching { valueOf.invoke(null, "LIQUID_GLASS_TRANSPARENT") }
                .getOrElse { valueOf.invoke(null, "FROSTED_GLASS_TRANSPARENCY") }
            this::class.java.getMethod("setViewStyleType", styleTypeClass).invoke(this, style)
        }
        setOnDismissListener {
            anchorView.animate().cancel()
            anchorView.visibility = View.VISIBLE
            anchorView.alpha = 1f
        }
    }
    popupRef = popup

    // Hook Honor's MenuOneShotAnimationListener so the 3-dot button hides at show-start
    // and reappears immediately when the close animation finishes (zero extra delay).
    runCatching {
        val exClass = Class.forName("com.hihonor.android.widget.PopupWindowEx")
        val listenerClass = Class.forName("com.hihonor.android.widget.PopupWindowEx\$MenuOneShotAnimationListener")
        val proxy = java.lang.reflect.Proxy.newProxyInstance(
            listenerClass.classLoader,
            arrayOf(listenerClass),
        ) { _, method, args ->
            val isShow = (args?.firstOrNull() as? Boolean) ?: false
            when (method.name) {
                "onAnimationStart" -> {
                    if (isShow) {
                        // Post 1 frame so MagicOS's captureAnchor() snapshots the button at full alpha=1f first.
                        anchorView.post {
                            if (popup.isShowing) anchorView.alpha = 0f
                        }
                    } else {
                        // Start restoring the 3-dot button mid-collapse (~100ms in) instead of waiting
                        // for the spring tail / onAnimationEnd (~400ms+), so it merges seamlessly.
                        anchorView.postDelayed(
                            {
                                anchorView.visibility = View.VISIBLE
                                anchorView.animate().cancel()
                                anchorView.animate().alpha(1f).setDuration(90L).start()
                            },
                            100L,
                        )
                    }
                }
                "onAnimationEnd" -> {
                    if (!isShow) {
                        anchorView.animate().cancel()
                        anchorView.visibility = View.VISIBLE
                        anchorView.alpha = 1f
                    }
                }
            }
            null
        }
        exClass.getDeclaredMethod(
            "setMenuOneShotAnimationListener",
            PopupWindow::class.java,
            listenerClass,
        ).invoke(null, popup, proxy)
    }

    // Use Gravity.TOP | Gravity.START with exact xOff = anchorView.width - widthPx so the popup's
    // top-right corner aligns pixel-for-pixel with the 3-dot button's top-right corner.
    val xOff = anchorView.width - widthPx
    val yOff = -anchorView.height
    val anchorCornerPx = (anchorView.width * 0.5f).roundToInt()
    val invoked = runCatching {
        val exClass = Class.forName("com.hihonor.android.widget.PopupWindowEx")
        val method = exClass.getDeclaredMethod(
            "showAsMenu",
            PopupWindow::class.java,
            View::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
        )
        method.invoke(null, popup, anchorView, xOff, yOff, Gravity.TOP or Gravity.START, anchorCornerPx, 1.0f)
        true
    }.getOrDefault(false)

    if (!invoked) {
        popup.showAsDropDown(anchorView, xOff, yOff, Gravity.TOP or Gravity.START)
        anchorView.post {
            if (popup.isShowing) anchorView.alpha = 0f
        }
    }
}
