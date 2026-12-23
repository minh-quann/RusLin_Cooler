package app.ruslin.glass.core

import android.graphics.BlurMaskFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.ceil

/**
 * Visual configuration for a pure Kotlin Liquid Glass surface.
 */
@Immutable
data class LiquidGlassStyle(
    val blurRadius: Dp = 1.dp,
    val refractionHeight: Dp = 20.dp,
    val refractionAmount: Dp = 40.dp,
    val depthEffect: Boolean = false,
    val chromaticAberration: Boolean = false,
    val chromaticAberrationStrength: Float = 1f,
    val vibrancy: Float = 1.5f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val opacity: Float = 1f,
    val progressiveBlur: Boolean = false,
    val progressiveBlurTint: Color = Color.White,
    val progressiveBlurTintIntensity: Float = 0.8f,
    val progressiveBlurFadeStart: Float = 0.5f,
    val progressiveBlurFadeEnd: Float = 1.0f,
    val customEffect: ((previous: AndroidRenderEffect?, size: Size) -> AndroidRenderEffect?)? = null,
    val surfaceColor: Color = Color.White.copy(alpha = 0.16f),
    val hueTint: Color = Color.Unspecified,
    val tintColor: Color = Color.Unspecified,
    val highlightColor: Color = Color.White.copy(alpha = 0.50f),
    val highlightWidth: Dp = 0.5.dp,
    val highlightBlurRadius: Dp = 0.25.dp,
    val highlightAngleRad: Float = (45f * (PI / 180f)).toFloat(),
    val highlightFalloff: Float = 1f,
    val highlightBlendMode: BlendMode = BlendMode.Plus,
    val useAmbientHighlight: Boolean = false,
    val innerShadowRadius: Dp = 0.dp,
    val innerShadowOffsetY: Dp = 0.dp,
    val innerShadowColor: Color = Color.Black.copy(alpha = 0.15f),
    val shadowRadius: Dp = 24.dp,
    val shadowOffsetY: Dp = 4.dp,
    val shadowColor: Color = Color.Black.copy(alpha = 0.10f),
    val bypassBackdrop: Boolean = false,
)

private val ShadowClearPaint = Paint().apply {
    blendMode = BlendMode.Clear
}

/**
 * Lazily instantiates only the AGSL RuntimeShaders actually used by a given LiquidGlass node.
 * Avoids eagerly compiling all 5 shaders on the main thread during cold composition (e.g.,
 * progressive-blur strips only need PROGRESSIVE_BLUR_MASK, not LENS/DISPERSION/HIGHLIGHT).
 */
private class LazyGlassShaders {
    private var lens: RuntimeShader? = null
    private var dispersion: RuntimeShader? = null
    private var highlight: RuntimeShader? = null
    private var ambientHighlight: RuntimeShader? = null
    private var progressiveMask: RuntimeShader? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun lens(): RuntimeShader = lens ?: RuntimeShader(GlassShaders.LENS).also { lens = it }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun dispersion(): RuntimeShader = dispersion ?: RuntimeShader(GlassShaders.DISPERSION).also { dispersion = it }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun highlight(): RuntimeShader = highlight ?: RuntimeShader(GlassShaders.HIGHLIGHT).also { highlight = it }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun ambientHighlight(): RuntimeShader =
        ambientHighlight ?: RuntimeShader(GlassShaders.AMBIENT_HIGHLIGHT).also { ambientHighlight = it }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun progressiveMask(): RuntimeShader =
        progressiveMask ?: RuntimeShader(GlassShaders.PROGRESSIVE_BLUR_MASK).also { progressiveMask = it }
}

private class ShadowLayerCache {
    var isValid: Boolean = false
    var size: Size = Size.Unspecified
    var shape: Shape? = null
    var radiusPx: Float = -1f
    var offsetY: Float = Float.NaN
    var color: Color = Color.Unspecified
    var pad: Float = 0f
}

private class HighlightLayerCache {
    var isValid: Boolean = false
    var size: Size = Size.Unspecified
    var shape: Shape? = null
    var strokePx: Float = -1f
    var blurPx: Float = -1f
    var color: Color = Color.Unspecified
    var useAmbient: Boolean = false
    var angleRad: Float = Float.NaN
    var falloff: Float = Float.NaN
    var blendMode: BlendMode = BlendMode.Plus
}

private class RenderEffectCache {
    var isInitialized: Boolean = false
    var size: Size = Size.Unspecified
    var shape: Shape? = null
    var padInt: Int = -1
    var blurPx: Float = -1f
    var refractionHeightPx: Float = -1f
    var refractionAmountPx: Float = -1f
    var style: LiquidGlassStyle? = null
    var cachedEffect: ComposeRenderEffect? = null
}

private class StaticBackdropRecordCache {
    var isValid: Boolean = false
    var backdrop: GlassBackdrop? = null
    var size: Size = Size.Unspecified
    var padInt: Int = -1
}

/**
 * Renders live backdrop refraction, chromatic dispersion, blur, vibrancy, surface tint,
 * inner depth shadow, blurred additive specular highlight, and soft diffused shadow
 * using pure Kotlin + Compose + AGSL.
 */
fun Modifier.liquidGlass(
    backdrop: GlassBackdrop?,
    shape: () -> Shape = { CapsuleShape },
    style: () -> LiquidGlassStyle = { LiquidGlassStyle() },
    exportedBackdrop: GlassBackdrop? = null,
    luminanceLayer: GraphicsLayer? = null,
    transformBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier = composed {
    val refractedLayer = rememberGraphicsLayer()
    val shadowLayer = rememberGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen
    }
    val innerShadowLayer = rememberGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen
    }
    val highlightLayer = rememberGraphicsLayer()

    val shadowPaint = remember { Paint() }
    val innerShadowPaint = remember { Paint() }
    val highlightPaint = remember {
        Paint().apply {
            this.style = PaintingStyle.Stroke
        }
    }
    var selfCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var selfWindowPosition by remember { mutableStateOf(Offset.Unspecified) }
    val bypassTracker = remember { BooleanArray(1) }

    val shaders = remember { LazyGlassShaders() }
    val shadowCache = remember { ShadowLayerCache() }
    val highlightCache = remember { HighlightLayerCache() }
    val renderEffectCache = remember { RenderEffectCache() }
    val staticRecordCache = remember { StaticBackdropRecordCache() }

    val transformed = if (transformBlock != null) this.graphicsLayer(transformBlock) else this

    // Layered rendering pipeline:
    // 1. Outer drop shadow (unclipped)
    // 2. Highlight overlay (drawn after content with BlurMaskFilter + BlendMode.Plus)
    // 3. Clipped surface container (clip + Offscreen compositing so Hue/Plus stay isolated)
    // 4. Inner shadow overlay (drawn after content)
    // 5. Live backdrop refraction + tint (drawn behind content without re-entrant record)
    transformed
        .drawBehind {
            val currentStyle = style()
            val shadowRadiusPx = currentStyle.shadowRadius.toPx()
            if (shadowRadiusPx > 0.5f && currentStyle.shadowColor.alpha > 0f) {
                val currentShape = shape()
                val offsetY = currentStyle.shadowOffsetY.toPx()
                val pad = shadowRadiusPx * 2f
                val cacheHit =
                    shadowCache.isValid &&
                        shadowCache.size == size &&
                        shadowCache.shape == currentShape &&
                        shadowCache.radiusPx == shadowRadiusPx &&
                        shadowCache.offsetY == offsetY &&
                        shadowCache.color == currentStyle.shadowColor
                if (!cacheHit) {
                    val outline = currentShape.createOutline(size, layoutDirection, this)
                    val shadowSize = IntSize(
                        ceil(size.width + pad * 2f).toInt().coerceAtLeast(1),
                        ceil(size.height + pad * 2f + offsetY).toInt().coerceAtLeast(1),
                    )
                    shadowPaint.color = currentStyle.shadowColor
                    shadowPaint.asFrameworkPaint().maskFilter =
                        BlurMaskFilter(shadowRadiusPx, BlurMaskFilter.Blur.NORMAL)

                    shadowLayer.record(shadowSize) {
                        translate(pad, pad + offsetY) {
                            val canvas = drawContext.canvas
                            canvas.drawOutline(outline, shadowPaint)
                            canvas.translate(0f, -offsetY)
                            canvas.drawOutline(outline, ShadowClearPaint)
                            canvas.translate(0f, offsetY)
                        }
                    }
                    shadowCache.isValid = true
                    shadowCache.size = size
                    shadowCache.shape = currentShape
                    shadowCache.radiusPx = shadowRadiusPx
                    shadowCache.offsetY = offsetY
                    shadowCache.color = currentStyle.shadowColor
                    shadowCache.pad = pad
                }
                translate(-shadowCache.pad, -shadowCache.pad) {
                    drawLayer(shadowLayer)
                }
            }
        }
        .drawWithContent {
            drawContent()

            val currentStyle = style()
            val strokePx = currentStyle.highlightWidth.toPx()
            if (strokePx > 0f && currentStyle.highlightColor.alpha > 0f) {
                val currentShape = shape()
                val highlightBlurPx = currentStyle.highlightBlurRadius.toPx().coerceAtLeast(0f)
                val cacheHit =
                    highlightCache.isValid &&
                        highlightCache.size == size &&
                        highlightCache.shape == currentShape &&
                        highlightCache.strokePx == strokePx &&
                        highlightCache.blurPx == highlightBlurPx &&
                        highlightCache.color == currentStyle.highlightColor &&
                        highlightCache.useAmbient == currentStyle.useAmbientHighlight &&
                        highlightCache.angleRad == currentStyle.highlightAngleRad &&
                        highlightCache.falloff == currentStyle.highlightFalloff &&
                        highlightCache.blendMode == currentStyle.highlightBlendMode
                if (!cacheHit) {
                    val outline = currentShape.createOutline(size, layoutDirection, this)
                    val clipPath = outline.toPath()
                    val safeSize = IntSize(
                        ceil(size.width).toInt().coerceAtLeast(1) + 2,
                        ceil(size.height).toInt().coerceAtLeast(1) + 2,
                    )
                    highlightPaint.color = currentStyle.highlightColor.copy(alpha = 1f)
                    highlightPaint.strokeWidth = strokePx.coerceAtMost(size.minDimension / 2f) * 2f
                    highlightPaint.asFrameworkPaint().maskFilter =
                        if (highlightBlurPx > 0.25f) {
                            BlurMaskFilter(highlightBlurPx, BlurMaskFilter.Blur.NORMAL)
                        } else {
                            null
                        }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val activeHighlightShader =
                            if (currentStyle.useAmbientHighlight) shaders.ambientHighlight() else shaders.highlight()
                        val radii = extractCornerRadii(currentShape, outline, size, this)
                        activeHighlightShader.setFloatUniform("size", size.width, size.height)
                        activeHighlightShader.setFloatUniform("cornerRadii", radii[0], radii[1], radii[2], radii[3])
                        if (!currentStyle.useAmbientHighlight) {
                            activeHighlightShader.setColorUniform("color", currentStyle.highlightColor.copy(alpha = 1f).toArgb())
                        }
                        activeHighlightShader.setFloatUniform("angle", currentStyle.highlightAngleRad)
                        activeHighlightShader.setFloatUniform("falloff", currentStyle.highlightFalloff)
                        highlightPaint.shader = activeHighlightShader
                    } else {
                        highlightPaint.shader = null
                    }

                    highlightLayer.alpha = currentStyle.highlightColor.alpha
                    highlightLayer.blendMode = currentStyle.highlightBlendMode
                    highlightLayer.record(safeSize) {
                        translate(1f, 1f) {
                            val canvas = drawContext.canvas
                            canvas.save()
                            canvas.clipPath(clipPath)
                            canvas.drawOutline(outline, highlightPaint)
                            canvas.restore()
                        }
                    }
                    highlightCache.isValid = true
                    highlightCache.size = size
                    highlightCache.shape = currentShape
                    highlightCache.strokePx = strokePx
                    highlightCache.blurPx = highlightBlurPx
                    highlightCache.color = currentStyle.highlightColor
                    highlightCache.useAmbient = currentStyle.useAmbientHighlight
                    highlightCache.angleRad = currentStyle.highlightAngleRad
                    highlightCache.falloff = currentStyle.highlightFalloff
                    highlightCache.blendMode = currentStyle.highlightBlendMode
                }
                translate(-1f, -1f) {
                    drawLayer(highlightLayer)
                }
            }
        }
        .graphicsLayer {
            clip = true
            this.shape = shape()
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
        }
        .drawWithContent {
            drawContent()

            val currentStyle = style()
            val innerRadiusPx = currentStyle.innerShadowRadius.toPx()
            if (innerRadiusPx > 0.5f && currentStyle.innerShadowColor.alpha > 0f) {
                val outline = shape().createOutline(size, layoutDirection, this)
                val clipPath = outline.toPath()
                val innerOffsetY =
                    if (currentStyle.innerShadowOffsetY > 0.dp) currentStyle.innerShadowOffsetY.toPx()
                    else innerRadiusPx
                innerShadowPaint.color = currentStyle.innerShadowColor
                innerShadowLayer.alpha = 1f
                innerShadowLayer.renderEffect =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        androidx.compose.ui.graphics.BlurEffect(innerRadiusPx, innerRadiusPx, TileMode.Decal)
                    } else {
                        null
                    }
                innerShadowLayer.record(
                    IntSize(
                        ceil(size.width).toInt().coerceAtLeast(1),
                        ceil(size.height).toInt().coerceAtLeast(1),
                    ),
                ) {
                    val canvas = drawContext.canvas
                    canvas.save()
                    canvas.clipPath(clipPath)
                    canvas.drawOutline(outline, innerShadowPaint)
                    canvas.translate(0f, innerOffsetY)
                    canvas.drawOutline(outline, ShadowClearPaint)
                    canvas.translate(0f, -innerOffsetY)
                    canvas.restore()
                }
                drawLayer(innerShadowLayer)
            }
        }
        .onGloballyPositioned { coordinates ->
            selfCoordinates = coordinates
            // Static canvas backdrops and currently bypassed glass nodes do not sample window position on scroll.
            if (backdrop != null && !backdrop.isStaticCanvas && !bypassTracker[0]) {
                val nextPos =
                    if (coordinates.isAttached) {
                        try {
                            coordinates.positionInWindow()
                        } catch (_: Exception) {
                            Offset.Unspecified
                        }
                    } else {
                        Offset.Unspecified
                    }
                if (selfWindowPosition != nextPos) {
                    selfWindowPosition = nextPos
                }
            }
            exportedBackdrop?.primaryEntry?.updateCoordinates(coordinates)
        }
        .drawBehind {
            val currentStyle = style()
            bypassTracker[0] = currentStyle.bypassBackdrop
            // Read window position only for dynamic backdrops so scrolling items don't invalidate static ones.
            if (!currentStyle.bypassBackdrop && backdrop != null && !backdrop.isStaticCanvas) {
                @Suppress("UNUSED_VARIABLE")
                val currentWindowPos = selfWindowPosition
            }
            val currentShape = shape()
            val myCoords = selfCoordinates
            val canSampleBackdrop =
                !currentStyle.bypassBackdrop &&
                    backdrop != null &&
                    backdrop.isReady &&
                    myCoords != null &&
                    myCoords.isAttached

            var padInt = 0
            if (canSampleBackdrop) {
                val blurPx = currentStyle.blurRadius.toPx().coerceAtLeast(0f)
                val refractionHeightPx = currentStyle.refractionHeight.toPx().coerceAtLeast(0f)
                val refractionAmountPx = currentStyle.refractionAmount.toPx().coerceAtLeast(0f)

                val hasPriorEffect =
                    currentStyle.vibrancy != 1f ||
                        currentStyle.brightness != 0f ||
                        currentStyle.contrast != 1f ||
                        currentStyle.opacity != 1f
                // Keep paddingPx = 0 for progressiveBlur so coord.y = 0 aligns pixel-exact with
                // the top edge of the screen (status bar) without empty top padding bleed.
                var paddingPx = if (blurPx > 0.5f && hasPriorEffect && !currentStyle.progressiveBlur) blurPx else 0f
                if (paddingPx > 0f && refractionHeightPx > 0f && refractionAmountPx > 0f) {
                    paddingPx = (paddingPx - refractionHeightPx).coerceAtLeast(0f)
                }

                padInt = paddingPx.toInt()
                val snapshotDensity = Density(this.density, this.fontScale)
                val recordSize = IntSize(
                    (size.width.toInt() + padInt * 2).coerceAtLeast(1),
                    (size.height.toInt() + padInt * 2).coerceAtLeast(1),
                )

                if (backdrop!!.isStaticCanvas) {
                    val staticHit =
                        staticRecordCache.isValid &&
                            staticRecordCache.backdrop === backdrop &&
                            staticRecordCache.size == size &&
                            staticRecordCache.padInt == padInt
                    if (!staticHit) {
                        refractedLayer.record(recordSize) {
                            backdrop.drawInto(
                                drawScope = this,
                                density = snapshotDensity,
                                targetCoordinates = myCoords!!,
                                targetSize = size,
                                paddingPx = padInt.toFloat(),
                                transformBlock = transformBlock,
                            )
                        }
                        staticRecordCache.isValid = true
                        staticRecordCache.backdrop = backdrop
                        staticRecordCache.size = size
                        staticRecordCache.padInt = padInt
                    }
                } else {
                    staticRecordCache.isValid = false
                    refractedLayer.record(recordSize) {
                        backdrop!!.drawInto(
                            drawScope = this,
                            density = snapshotDensity,
                            targetCoordinates = myCoords!!,
                            targetSize = size,
                            paddingPx = padInt.toFloat(),
                            transformBlock = transformBlock,
                        )
                    }
                }

                // Luminance sampling temporarily disabled across Liquid Glass to avoid extra backdrop
                // recording passes and GPU->CPU readback stalls.
                @Suppress("UNUSED_EXPRESSION")
                luminanceLayer

                // Skip rebuilding RenderEffect chain when only window position changes during scroll.
                val canUseEffectCache = currentStyle.customEffect == null
                val effectCacheHit =
                    canUseEffectCache &&
                        renderEffectCache.isInitialized &&
                        renderEffectCache.size == size &&
                        renderEffectCache.shape == currentShape &&
                        renderEffectCache.padInt == padInt &&
                        renderEffectCache.blurPx == blurPx &&
                        renderEffectCache.refractionHeightPx == refractionHeightPx &&
                        renderEffectCache.refractionAmountPx == refractionAmountPx &&
                        renderEffectCache.style == currentStyle

                if (!effectCacheHit) {
                    val computedEffect: ComposeRenderEffect? =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val outline = currentShape.createOutline(size, layoutDirection, this)
                            val activeShader =
                                if (refractionHeightPx > 0f && refractionAmountPx > 0f) {
                                    if (currentStyle.chromaticAberration) shaders.dispersion() else shaders.lens()
                                } else {
                                    null
                                }
                            val activeProgressiveMask =
                                if (currentStyle.progressiveBlur) shaders.progressiveMask() else null
                            buildApi33GlassEffect(
                                size = size,
                                shape = currentShape,
                                outline = outline,
                                density = snapshotDensity,
                                paddingPx = padInt.toFloat(),
                                blurPx = blurPx,
                                style = currentStyle,
                                shader = activeShader,
                                progressiveMaskShader = activeProgressiveMask,
                                refractionHeightPx = refractionHeightPx,
                                refractionAmountPx = refractionAmountPx,
                            )?.asComposeRenderEffect()
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
                            AndroidRenderEffect
                                .createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                                .asComposeRenderEffect()
                        } else {
                            null
                        }
                    refractedLayer.renderEffect = computedEffect
                    if (canUseEffectCache) {
                        renderEffectCache.isInitialized = true
                        renderEffectCache.size = size
                        renderEffectCache.shape = currentShape
                        renderEffectCache.padInt = padInt
                        renderEffectCache.blurPx = blurPx
                        renderEffectCache.refractionHeightPx = refractionHeightPx
                        renderEffectCache.refractionAmountPx = refractionAmountPx
                        renderEffectCache.style = currentStyle
                        renderEffectCache.cachedEffect = computedEffect
                    } else {
                        renderEffectCache.isInitialized = false
                    }
                }

                refractedLayer.topLeft = if (padInt != 0) IntOffset(-padInt, -padInt) else IntOffset.Zero
                drawLayer(refractedLayer)
            }

            if (currentStyle.hueTint != Color.Unspecified && currentStyle.hueTint.alpha > 0f) {
                drawRect(currentStyle.hueTint, blendMode = BlendMode.Hue)
            }
            if (currentStyle.tintColor != Color.Unspecified && currentStyle.tintColor.alpha > 0f) {
                drawRect(currentStyle.tintColor)
            }
            if (currentStyle.surfaceColor.alpha > 0f) {
                drawRect(currentStyle.surfaceColor)
            }

            exportedBackdrop?.primaryEntry?.let { entry ->
                val exported = entry.layer
                val exportSize = IntSize(
                    ceil(size.width).toInt().coerceAtLeast(1),
                    ceil(size.height).toInt().coerceAtLeast(1),
                )
                exported.record(exportSize) {
                    if (canSampleBackdrop) {
                        drawLayer(refractedLayer)
                    }
                    if (currentStyle.hueTint != Color.Unspecified && currentStyle.hueTint.alpha > 0f) {
                        drawRect(currentStyle.hueTint, blendMode = BlendMode.Hue)
                    }
                    if (currentStyle.tintColor != Color.Unspecified && currentStyle.tintColor.alpha > 0f) {
                        drawRect(currentStyle.tintColor)
                    }
                    if (currentStyle.surfaceColor.alpha > 0f) {
                        drawRect(currentStyle.surfaceColor)
                    }
                }
                if (!entry.hasRecorded) {
                    entry.hasRecorded = true
                }
            }
        }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildApi33GlassEffect(
    size: Size,
    shape: Shape,
    outline: Outline,
    density: Density,
    paddingPx: Float,
    blurPx: Float,
    style: LiquidGlassStyle,
    shader: RuntimeShader?,
    progressiveMaskShader: RuntimeShader?,
    refractionHeightPx: Float,
    refractionAmountPx: Float,
): AndroidRenderEffect? {
    val colorControlsEffect =
        if (style.vibrancy != 1f || style.brightness != 0f || style.contrast != 1f || style.opacity != 1f) {
            val s = style.vibrancy
            val invSat = 1f - s
            val r = 0.213f * invSat
            val g = 0.715f * invSat
            val b = 0.072f * invSat
            val c = style.contrast
            val t = (0.5f - c * 0.5f + style.brightness) * 255f
            val cr = c * r
            val cg = c * g
            val cb = c * b
            val cs = c * s
            val matrix = ColorMatrix(
                floatArrayOf(
                    cr + cs, cg, cb, 0f, t,
                    cr, cg + cs, cb, 0f, t,
                    cr, cg, cb + cs, 0f, t,
                    0f, 0f, 0f, style.opacity, 0f,
                ),
            )
            AndroidRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
        } else {
            null
        }

    val blurEffect =
        if (blurPx > 0.5f) {
            if (colorControlsEffect != null) {
                AndroidRenderEffect.createBlurEffect(blurPx, blurPx, colorControlsEffect, Shader.TileMode.CLAMP)
            } else {
                AndroidRenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
            }
        } else {
            colorControlsEffect
        }

    val maskedOrBlurredEffect =
        if (style.progressiveBlur && progressiveMaskShader != null && size.width > 0f && size.height > 0f) {
            progressiveMaskShader.setFloatUniform("size", size.width, size.height)
            progressiveMaskShader.setColorUniform("tint", style.progressiveBlurTint.toArgb())
            progressiveMaskShader.setFloatUniform("tintIntensity", style.progressiveBlurTintIntensity)
            progressiveMaskShader.setFloatUniform("fadeStart", style.progressiveBlurFadeStart)
            progressiveMaskShader.setFloatUniform("fadeEnd", style.progressiveBlurFadeEnd)
            val maskEffect = AndroidRenderEffect.createRuntimeShaderEffect(progressiveMaskShader, "content")
            if (blurEffect != null) {
                AndroidRenderEffect.createChainEffect(maskEffect, blurEffect)
            } else {
                maskEffect
            }
        } else {
            blurEffect
        }

    val customOrMaskedEffect = style.customEffect?.invoke(maskedOrBlurredEffect, size) ?: maskedOrBlurredEffect

    if (shader == null || size.width <= 0f || size.height <= 0f ||
        refractionHeightPx <= 0f || refractionAmountPx <= 0f
    ) {
        return customOrMaskedEffect
    }

    val radii = extractCornerRadii(shape, outline, size, density)
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("offset", -paddingPx, -paddingPx)
    shader.setFloatUniform("cornerRadii", radii[0], radii[1], radii[2], radii[3])
    shader.setFloatUniform("refractionHeight", refractionHeightPx)
    shader.setFloatUniform("refractionAmount", -refractionAmountPx)
    shader.setFloatUniform("depthEffect", if (style.depthEffect) 1f else 0f)
    if (style.chromaticAberration) {
        shader.setFloatUniform("chromaticAberration", style.chromaticAberrationStrength)
    }

    return if (customOrMaskedEffect != null) {
        AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").let { lens ->
            AndroidRenderEffect.createChainEffect(lens, customOrMaskedEffect)
        }
    } else {
        AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
    }
}

private fun Outline.toPath(): Path =
    when (this) {
        is Outline.Generic -> path
        is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(rect) }
    }

private fun extractCornerRadii(shape: Shape, outline: Outline, size: Size, density: Density): FloatArray {
    val maxR = minOf(size.width, size.height) * 0.5f
    if (shape is ContinuousRoundedRectangle) {
        val r = with(density) { shape.cornerRadius.toPx() }.coerceIn(0f, maxR)
        return floatArrayOf(r, r, r, r)
    }
    return when (outline) {
        is Outline.Rounded -> floatArrayOf(
            outline.roundRect.topLeftCornerRadius.x.coerceAtMost(maxR),
            outline.roundRect.topRightCornerRadius.x.coerceAtMost(maxR),
            outline.roundRect.bottomRightCornerRadius.x.coerceAtMost(maxR),
            outline.roundRect.bottomLeftCornerRadius.x.coerceAtMost(maxR),
        )
        is Outline.Generic -> floatArrayOf(maxR, maxR, maxR, maxR)
        is Outline.Rectangle -> floatArrayOf(0f, 0f, 0f, 0f)
    }
}
