package app.ruslin.glass.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.ruslin.glass.core.ContinuousRoundedRectangle
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.core.LiquidGlassStyle
import app.ruslin.glass.core.liquidGlass
import app.ruslin.glass.physics.InteractiveHighlight
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

@Immutable
data class LiquidMorphMenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

private const val MORPH_DROPLET_AGSL = """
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

    // Tint surface
    bg.rgb = mix(bg.rgb, surfaceColor.rgb, surfaceColor.a);

    // Specular meniscus rim along the curved metaball boundary
    float rim = smoothstep(-2.4, -0.2, sd);
    float topLeftBias = clamp(dot(normal, float2(-0.6, -0.8)) * 0.5 + 0.5, 0.25, 1.0);
    bg.rgb += highlightColor.rgb * (highlightColor.a * rim * topLeftBias * 0.85);

    return bg * aa;
}
"""

// Exact millisecond & acceleration fit to the iPhone (iOS 26) 30fps reference video:
// - Open launches with explosive initial velocity (v0 = 8.2 / 9.0), peaks at ~260ms, settles at ~355ms, stops at ~470ms.
// - Close accelerates into the button via -0.35 overshoot target, merging at ~265ms + jelly pulse to ~315ms.
private const val OPEN_WIDTH_DAMPING = 0.71f
private const val OPEN_WIDTH_STIFFNESS = 265f
private const val OPEN_WIDTH_INITIAL_VELOCITY = 8.2f
private const val OPEN_HEIGHT_DAMPING = 0.73f
private const val OPEN_HEIGHT_STIFFNESS = 300f
private const val OPEN_HEIGHT_INITIAL_VELOCITY = 9.0f
// Detach impulse: critically damped spring (wn = 13.5 rad/s) kicked so its peak equals dropMax at ~74ms.
private const val DROP_STIFFNESS = 182f
private const val DROP_KICK = 13.5f * 2.71828f
// Close: accelerates into the button, width narrowing ahead of height to stretch the teardrop neck.
private const val CLOSE_WIDTH_STIFFNESS = 165f
private const val CLOSE_HEIGHT_STIFFNESS = 135f
private const val CLOSE_OVERSHOOT_TARGET = -0.35f
private const val ATTACHED_RADIUS = 26f

/**
 * iOS 26 Liquid Glass "more" menu morph reverse-engineered from a real device capture:
 * - Independent width / height springs give the organic lag between both axes.
 * - A downward detach impulse makes the button fall as a round droplet, then rise back
 *   into the anchor while flattening into the card (radius follows the detach amount).
 * - Closing accelerates into the button, re-grows the head from a dot, bridges both with an
 *   SDF smooth-union neck and transfers the impact velocity into a head wobble.
 * - The trigger icon rides with the falling droplet instead of being locked in place.
 */
@Composable
fun LiquidMorphMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    items: List<LiquidMorphMenuItem>,
    backdrop: GlassBackdrop?,
    modifier: Modifier = Modifier,
    collapsedSize: Dp = 44.dp,
    expandedWidth: Dp = 224.dp,
    itemHeight: Dp = 44.dp,
    anchorOrigin: TransformOrigin = TransformOrigin(1f, 0f),
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val initialProgress = if (expanded) 1f else 0f
    // Lower bound 0 = the absorption point when the droplet merges back into the button.
    val widthAnim = remember { Animatable(initialProgress).apply { updateBounds(lowerBound = 0f) } }
    val heightAnim = remember { Animatable(initialProgress).apply { updateBounds(lowerBound = 0f) } }
    val dropAnim = remember { Animatable(0f) }
    val headPulse = remember { Animatable(0f) }
    var firstRun by remember { mutableStateOf(true) }

    // Interactive drag-selection & directional lean state.
    var hoveredIndex by remember { mutableStateOf<Int?>(null) }
    val pillYAnim = remember { Animatable(0f) }
    val pillAlphaAnim = remember { Animatable(0f) }
    val dragNudgeX = remember { Animatable(0f) }
    val dragNudgeY = remember { Animatable(0f) }

    val interactiveHighlight = remember(scope) {
        InteractiveHighlight(animationScope = scope)
    }

    val expandedHeight = (itemHeight * items.size) + 16.dp
    val dropMax = (expandedHeight.value * 0.18f).coerceIn(28f, 72f)

    LaunchedEffect(hoveredIndex) {
        val idx = hoveredIndex
        if (idx != null) {
            val targetY = with(density) { (8.dp + itemHeight * idx).toPx() }
            if (pillAlphaAnim.value < 0.05f) {
                pillYAnim.snapTo(targetY)
            } else {
                launch {
                    pillYAnim.animateTo(
                        targetY,
                        spring(dampingRatio = 0.74f, stiffness = 460f),
                    )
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
        appearance.setTouching(true, SystemClock.uptimeMillis())
        coroutineScope {
            if (expanded) {
                launch {
                    widthAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(OPEN_WIDTH_DAMPING, OPEN_WIDTH_STIFFNESS, visibilityThreshold = 0.0005f),
                        initialVelocity = widthAnim.velocity + OPEN_WIDTH_INITIAL_VELOCITY,
                    )
                }
                launch {
                    heightAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(OPEN_HEIGHT_DAMPING, OPEN_HEIGHT_STIFFNESS, visibilityThreshold = 0.0005f),
                        initialVelocity = heightAnim.velocity + OPEN_HEIGHT_INITIAL_VELOCITY,
                    )
                }
                launch {
                    // Velocity carries over if the menu is re-opened mid-close.
                    dropAnim.animateTo(
                        0f,
                        spring(1f, DROP_STIFFNESS, visibilityThreshold = 0.05f),
                        initialVelocity = dropAnim.velocity + dropMax * DROP_KICK,
                    )
                }
            } else {
                launch { dropAnim.animateTo(0f, spring(1f, 480f, visibilityThreshold = 0.05f)) }
                launch {
                    widthAnim.animateTo(
                        CLOSE_OVERSHOOT_TARGET,
                        spring(1f, CLOSE_WIDTH_STIFFNESS, visibilityThreshold = 0.0005f),
                    )
                }
                val result = heightAnim.animateTo(
                    CLOSE_OVERSHOOT_TARGET,
                    spring(1f, CLOSE_HEIGHT_STIFFNESS, visibilityThreshold = 0.0005f),
                )
                // Absorption: hand the remaining merge velocity to the button as a jelly wobble.
                val impact = (-result.endState.velocity).coerceIn(0f, 12f)
                headPulse.snapTo(0f)
                headPulse.animateTo(0f, spring(0.35f, 620f), initialVelocity = impact)
            }
        }
        appearance.setTouching(false, SystemClock.uptimeMillis())
    }

    // ---- Geometry (all in dp floats) ----
    val pW = widthAnim.value
    val pH = heightAnim.value
    val p = ((pW + pH) * 0.5f).coerceIn(0f, 1f)
    val c = collapsedSize.value
    val headScale = 1f + headPulse.value * 0.12f
    val bodyScale = if (expanded) 1f else headScale
    val wDp = (c + (expandedWidth.value - c) * pW) * bodyScale
    val hDp = (c + (expandedHeight.value - c) * pH) * bodyScale

    // Close: blob sags while shrinking, reaching 0 exactly when it merges into the button.
    val closeDrop = if (!expanded) dropMax * (4f * p * (1f - p)).coerceAtLeast(0f).pow(0.6f) else 0f
    val dropDp = dropAnim.value + closeDrop

    // Detached droplet is round (surface tension); it flattens into the card as it re-attaches.
    val pillR = minOf(wDp, hDp) / 2f
    val roundT = if (expanded) {
        (dropAnim.value / dropMax).coerceIn(0f, 1f).pow(0.7f)
    } else {
        (1f - p) * (1f - p)
    }
    val radiusDp = minOf(lerp(ATTACHED_RADIUS, pillR, roundT), pillR)

    // Head = the button itself; vanishes as the droplet leaves, regrows on close while bridged.
    val headProgress = (1f - p / 0.30f).coerceIn(0f, 1f)
    val headR = c * 0.5f * headProgress * headScale
    val headWeight = (headR / (c * 0.5f)).coerceIn(0f, 1f)
    // Neck bridges head & body seamlessly whenever separated so head never floats as a detached dot.
    val neckK = 28f * (dropDp / 10f).coerceIn(0f, 1f)

    val velocityBoost = ((abs(widthAnim.velocity) + abs(heightAnim.velocity)) / 10f).coerceIn(0f, 1f)
    val contentAlpha = if (expanded) {
        ((p - 0.28f) / 0.52f).coerceIn(0f, 1f)
    } else {
        ((p - 0.38f) / 0.45f).coerceIn(0f, 1f)
    }
    val iconAlpha = (1f - p / 0.32f).coerceIn(0f, 1f)
    val dropStretch = 0.15f * (dropAnim.velocity / 1400f).coerceIn(-1f, 1f)

    val expandedWPx = with(density) { expandedWidth.toPx() }
    val expandedHPx = with(density) { expandedHeight.toPx() }
    val collapsedPx = with(density) { collapsedSize.toPx() }
    val itemHPx = with(density) { itemHeight.toPx() }
    val verticalPadPx = with(density) { 8.dp.toPx() }
    val maxNudgeXPx = with(density) { 8.dp.toPx() }
    val maxNudgeYPx = with(density) { 10.dp.toPx() }

    fun itemIndexAt(menuX: Float, menuY: Float): Int? {
        if (menuX < -24f || menuX > expandedWPx + 24f) return null
        val relY = menuY - verticalPadPx
        if (relY < 0f || relY > itemHPx * items.size) return null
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

    // Outer box stays fixed at collapsedSize so parent layout never shifts.
    // Handles both tap and press-and-hold + continuous drag selection without lifting finger.
    Box(
        modifier = modifier
            .size(collapsedSize)
            .pointerInput(collapsedSize, expandedWidth, itemHeight) {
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
                        onExpandedChange(true)
                        hoveredIndex = itemIndexAt(lastPos.x + (expandedWPx - collapsedPx), lastPos.y)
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
                            onExpandedChange(true)
                        }
                        if (openedByHold) {
                            wasDragged = wasDragged || delta.getDistance() > viewConfiguration.touchSlop
                            val menuX = lastPos.x + (expandedWPx - collapsedPx)
                            val menuY = lastPos.y
                            hoveredIndex = itemIndexAt(menuX, menuY)
                            updateDirectionalNudge(delta)
                        }
                        change.consume()
                    }
                    holdJob.cancel()
                    releaseDirectionalNudge()
                    if (!openedByHold) {
                        // Quick tap: open and stay open.
                        onExpandedChange(true)
                    } else if (wasDragged) {
                        val selected = hoveredIndex
                        hoveredIndex = null
                        if (selected != null && selected in latestItems.indices) {
                            onExpandedChange(false)
                            latestItems[selected].onClick()
                        }
                    } else {
                        hoveredIndex = null
                    }
                }
            },
    ) {
        val nudgeX = dragNudgeX.value
        val nudgeY = dragNudgeY.value
        val leanScaleX = 1f + (abs(nudgeX) / maxNudgeXPx.coerceAtLeast(1f)) * 0.028f
        val leanScaleY = 1f + (abs(nudgeY) / maxNudgeYPx.coerceAtLeast(1f)) * 0.028f
        val leanBoost = ((abs(nudgeX) + abs(nudgeY)) / (maxNudgeXPx + maxNudgeYPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val activeW = (wDp * leanScaleX).dp
        val activeH = (hDp * leanScaleY).dp

        val morphShader = remember {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { RuntimeShader(MORPH_DROPLET_AGSL) }.getOrNull()
            } else {
                null
            }
        }
        val morphLayer = rememberGraphicsLayer()
        var morphCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        // One renderer for every state (closed button, droplet, card) so there is no pop when settling.
        val useShader = morphShader != null && backdrop != null

        if (useShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val morphPad = 24.dp
            val morphBoxW = maxOf(collapsedSize, activeW) + morphPad * 2
            val morphBoxH = maxOf(collapsedSize, dropDp.dp + activeH) + morphPad * 2

            Box(
                modifier = Modifier
                    .wrapContentSize(align = Alignment.TopEnd, unbounded = true)
                    .offset(x = morphPad, y = -morphPad)
                    .size(morphBoxW, morphBoxH)
                    .onGloballyPositioned { morphCoords = it }
                    .drawWithContent {
                        val coords = morphCoords ?: return@drawWithContent
                        if (!coords.isAttached || size.width <= 0f || size.height <= 0f) return@drawWithContent

                        val padPx = morphPad.toPx()
                        val originX = size.width - padPx
                        val originY = padPx
                        val wPx = activeW.toPx()
                        val hPx = activeH.toPx()
                        val dropPx = dropDp.dp.toPx()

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
                        val headPull = (1f - headProgress) * (dropPx * 0.35f)
                        shader.setFloatUniform("centerA", originX - collapsedPx * 0.5f, originY + collapsedPx * 0.5f + headPull)
                        shader.setFloatUniform("radiusA", headR.dp.toPx())
                        shader.setFloatUniform(
                            "centerB",
                            originX - wPx * 0.5f + nudgeX,
                            originY + dropPx + hPx * 0.5f + nudgeY,
                        )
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

                        val blurPx = 1.dp.toPx()
                        val shaderEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
                        morphLayer.renderEffect = AndroidRenderEffect.createChainEffect(
                            shaderEffect,
                            AndroidRenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP),
                        ).asComposeRenderEffect()

                        drawLayer(morphLayer)
                    },
            )
        }

        // Fallback (API < 33): classic lens on the body only.
        val glassModifier = if (useShader) {
            Modifier
        } else {
            Modifier.liquidGlass(
                backdrop = backdrop,
                shape = { ContinuousRoundedRectangle(radiusDp.dp) },
                style = {
                    LiquidGlassStyle(
                        blurRadius = 1.dp,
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
            )
        }

        // Body: anchored to the trigger's right edge, displaced down by the detach drop.
        Box(
            modifier = Modifier
                .wrapContentSize(align = Alignment.TopEnd, unbounded = true)
                .offset {
                    IntOffset(
                        x = nudgeX.roundToInt(),
                        y = (dropDp.dp.toPx() + nudgeY).roundToInt(),
                    )
                }
                .size(activeW, activeH)
                .then(glassModifier)
                .then(interactiveHighlight.modifier)
                .clip(ContinuousRoundedRectangle(radiusDp.dp))
                .pointerInput(expanded, items) {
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
                        if (selected != null) {
                            onExpandedChange(false)
                            items[selected].onClick()
                        }
                    }
                },
        ) {
            if (contentAlpha > 0.01f) {
                // Content scales organically with the capsule body so items are never harshly clipped.
                val contentScaleX = (activeW / expandedWidth).coerceIn(0.32f, 1.06f)
                val contentScaleY = (activeH / expandedHeight).coerceIn(0.32f, 1.06f)
                val contentBlur = (6f * (1f - contentAlpha)).dp
                Box(
                    modifier = Modifier
                        .requiredWidth(expandedWidth)
                        .height(expandedHeight)
                        .align(Alignment.Center)
                        .then(if (contentBlur > 0.2.dp) Modifier.blur(contentBlur) else Modifier)
                        .graphicsLayer {
                            alpha = contentAlpha
                            scaleX = contentScaleX
                            scaleY = contentScaleY
                            transformOrigin = TransformOrigin.Center
                        },
                ) {
                    // Gliding rounded selection pill that follows the finger smoothly.
                    if (pillAlphaAnim.value > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(itemHeight)
                                .padding(horizontal = 6.dp)
                                .graphicsLayer {
                                    translationY = pillYAnim.value
                                    alpha = pillAlphaAnim.value
                                }
                                .clip(ContinuousRoundedRectangle(18.dp))
                                .background(appearance.ink.copy(alpha = 0.12f)),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 8.dp),
                    ) {
                        items.forEachIndexed { index, item ->
                            val stagger = (index * 0.035f)
                            val itemAlpha = ((contentAlpha - stagger) / (1f - stagger)).coerceIn(0f, 1f)
                            val itemColor = if (item.destructive) Color(0xFFFF3B30) else appearance.ink
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(itemHeight)
                                    .padding(horizontal = 16.dp)
                                    .graphicsLayer { alpha = itemAlpha },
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
                            if (index < items.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier
                                        .padding(horizontal = 14.dp)
                                        .graphicsLayer { alpha = itemAlpha },
                                    thickness = 0.5.dp,
                                    color = appearance.ink.copy(alpha = 0.12f),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Trigger icon travels between the head (button) and the falling droplet, stretching with its velocity.
        if (iconAlpha > 0.01f) {
            val iconBlur = (3f * (1f - iconAlpha)).dp
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(collapsedSize)
                    .graphicsLayer {
                        translationX = nudgeX * (1f - headWeight)
                        translationY = (dropDp * (1f - headWeight)).dp.toPx() + nudgeY * (1f - headWeight)
                        alpha = iconAlpha
                        val s = lerp(0.7f, 1f, iconAlpha) * headScale
                        scaleX = s * (1f - dropStretch * 0.5f)
                        scaleY = s * (1f + dropStretch)
                    }
                    .then(if (iconBlur > 0.2.dp) Modifier.blur(iconBlur) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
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
