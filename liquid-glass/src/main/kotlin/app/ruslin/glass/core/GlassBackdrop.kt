package app.ruslin.glass.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.DefaultCameraDistance
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Inverse transform scope so scaled/rotated Liquid Glass elements sample their underlying
 * backdrop at 1:1 screen coordinates.
 */
internal class InverseLayerScope : GraphicsLayerScope {
    override var size: Size = Size.Unspecified
    override var density: Float = 1f
    override var fontScale: Float = 1f

    override var scaleX: Float = 1f
    override var scaleY: Float = 1f
    override var alpha: Float = 1f
    override var translationX: Float = 0f
    override var translationY: Float = 0f
    override var shadowElevation: Float = 0f
    override var ambientShadowColor: Color = DefaultShadowColor
    override var spotShadowColor: Color = DefaultShadowColor
    override var rotationX: Float = 0f
    override var rotationY: Float = 0f
    override var rotationZ: Float = 0f
    override var cameraDistance: Float = DefaultCameraDistance
    override var transformOrigin: TransformOrigin = TransformOrigin.Center
    override var shape: Shape = RectangleShape
    override var clip: Boolean = false
    override var renderEffect: RenderEffect? = null
    override var blendMode: BlendMode = BlendMode.SrcOver
    override var colorFilter: ColorFilter? = null
    override var compositingStrategy: CompositingStrategy = CompositingStrategy.Auto

    private var matrix: Matrix? = null

    fun DrawTransform.inverseTransform(
        density: Density,
        targetSize: Size,
        layerBlock: GraphicsLayerScope.() -> Unit,
    ) {
        this@InverseLayerScope.size = targetSize
        this@InverseLayerScope.density = density.density
        fontScale = density.fontScale

        layerBlock()

        if (rotationZ == 0f) {
            if (scaleX != 0f && scaleY != 0f && (scaleX != 1f || scaleY != 1f)) {
                scale(1f / scaleX, 1f / scaleY, Offset.Zero)
            }
            return
        }

        val m = matrix ?: Matrix().also { matrix = it }
        if (m.values.size < 16) return
        val rz = rotationZ * (PI / 180.0)
        val rsz = sin(rz).toFloat()
        val rcz = cos(rz).toFloat()

        val a00 = rcz * scaleX
        val a01 = rsz * scaleY
        val a10 = -rsz * scaleX
        val a11 = rcz * scaleY

        val det = a00 * a11 - a01 * a10
        if (det == 0f) return
        val invDet = 1f / det
        m[0, 0] = a11 * invDet
        m[0, 1] = -a01 * invDet
        m[1, 0] = -a10 * invDet
        m[1, 1] = a00 * invDet

        transform(m)
    }

    fun reset() {
        size = Size.Unspecified
        density = 1f
        fontScale = 1f
        scaleX = 1f
        scaleY = 1f
        alpha = 1f
        translationX = 0f
        translationY = 0f
        shadowElevation = 0f
        ambientShadowColor = DefaultShadowColor
        spotShadowColor = DefaultShadowColor
        rotationX = 0f
        rotationY = 0f
        rotationZ = 0f
        cameraDistance = DefaultCameraDistance
        transformOrigin = TransformOrigin.Center
        shape = RectangleShape
        clip = false
        renderEffect = null
        blendMode = BlendMode.SrcOver
        colorFilter = null
        compositingStrategy = CompositingStrategy.Auto
        matrix = null
    }
}

/**
 * Captures a root Compose layer so descendant Liquid Glass surfaces can refract and blur
 * the live content behind them without external backdrop dependencies.
 */
@Stable
class GlassBackdrop internal constructor(
    internal val layers: List<LayerEntry>,
    val backgroundColor: Color = Color.Transparent,
    internal val canvasDraw: (DrawScope.() -> Unit)? = null,
    private val isEmpty: Boolean = false,
) {
    @Stable
    internal class LayerEntry(
        val layer: GraphicsLayer,
        val source: LayerEntry? = null,
        val customDraw: (DrawScope.(targetSize: Size, drawEntry: DrawScope.() -> Unit) -> Unit)? = null,
    ) {
        var coordinates: LayoutCoordinates? by mutableStateOf(null)
        // Tracks window coordinates via Snapshot state because Compose reuses the same
        // LayoutCoordinates instance across scrolls/offsets, so structural equality alone skips invalidation.
        var windowPosition: Offset by mutableStateOf(Offset.Unspecified)
        internal var hasRecorded: Boolean by mutableStateOf(false)
        internal var isRecording: Boolean = false
        internal var capturesSubtree: Boolean = false

        fun updateCoordinates(coords: LayoutCoordinates?) {
            val attached = coords?.takeIf { it.isAttached }
            coordinates = attached
            val nextPos =
                if (attached != null) {
                    try {
                        attached.positionInWindow()
                    } catch (_: Exception) {
                        Offset.Unspecified
                    }
                } else {
                    Offset.Unspecified
                }
            if (windowPosition != nextPos) {
                windowPosition = nextPos
            }
        }
    }

    private var inverseLayerScope: InverseLayerScope? = null

    internal val primaryEntry: LayerEntry
        get() = layers.first()

    internal val isReady: Boolean
        get() = !isEmpty && (canvasDraw != null || layers.any { (it.source ?: it).coordinates?.isAttached == true })

    internal val isStaticCanvas: Boolean
        get() = !isEmpty && layers.isEmpty() && canvasDraw != null

    internal fun drawInto(
        drawScope: DrawScope,
        density: Density,
        targetCoordinates: LayoutCoordinates,
        targetSize: Size,
        paddingPx: Float,
        transformBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        if (isEmpty) return
        val canvasBlock = canvasDraw
        if (canvasBlock != null) {
            drawScope.translate(paddingPx, paddingPx) {
                drawScope.canvasBlock()
            }
            if (layers.isEmpty()) return
        }
        val scope = if (transformBlock != null) {
            (inverseLayerScope?.apply { reset() } ?: InverseLayerScope().also { inverseLayerScope = it })
        } else {
            null
        }

        var drewAny = canvasBlock != null

        drawScope.translate(paddingPx, paddingPx) {
            for (entry in layers) {
                val coordEntry = entry.source ?: entry
                if (entry.isRecording || coordEntry.isRecording) continue
                if (!coordEntry.hasRecorded) continue
                // Read windowPosition in draw scope so moving backdrop sources invalidate sampling layers.
                @Suppress("UNUSED_VARIABLE")
                val entryWindowPos = coordEntry.windowPosition
                val layerCoords = coordEntry.coordinates ?: continue
                if (!layerCoords.isAttached) continue
                // Prevent self-referential RenderNode cycles when a descendant samples a subtree-capturing backdropSource.
                if (coordEntry.capturesSubtree && isAncestorOrSelf(layerCoords, targetCoordinates)) continue
                drewAny = true
                val drawEntry: DrawScope.() -> Unit = {
                    withTransform({
                        if (scope != null && transformBlock != null) {
                            with(scope) {
                                inverseTransform(density, targetSize, transformBlock)
                            }
                        }
                        val offset =
                            try {
                                layerCoords.localPositionOf(targetCoordinates, Offset.Zero)
                            } catch (_: Exception) {
                                targetCoordinates.positionInWindow() - layerCoords.positionInWindow()
                            }
                        translate(-offset.x, -offset.y)
                    }) {
                        drawLayer(entry.layer)
                    }
                }
                val customDraw = entry.customDraw
                if (customDraw != null) {
                    drawScope.customDraw(targetSize, drawEntry)
                } else {
                    drawScope.drawEntry()
                }
            }
        }

        // Prevent HWUI from eliding the RenderEffect when the backdrop source has not recorded a frame yet.
        if (!drewAny) {
            drawScope.drawRect(
                if (backgroundColor != Color.Transparent) backgroundColor else Color(0x01000000),
            )
        }
    }
}

/**
 * Creates and remembers a [GlassBackdrop] tied to the current composition.
 */
@Composable
fun rememberGlassBackdrop(
    backgroundColor: Color = Color.Transparent,
): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer, backgroundColor) {
        GlassBackdrop(
            layers = listOf(GlassBackdrop.LayerEntry(layer)),
            backgroundColor = backgroundColor,
        )
    }
}

/**
 * Creates a [GlassBackdrop] that draws directly via [onDraw] without allocating a source [GraphicsLayer].
 */
@Composable
fun rememberCanvasBackdrop(
    backgroundColor: Color = Color.Transparent,
    onDraw: DrawScope.() -> Unit,
): GlassBackdrop =
    remember(backgroundColor, onDraw) {
        GlassBackdrop(
            layers = emptyList(),
            backgroundColor = backgroundColor,
            canvasDraw = onDraw,
        )
    }

/**
 * Creates an empty [GlassBackdrop] for surfaces that only render highlights, tints, and shadows.
 */
@Composable
fun rememberEmptyBackdrop(): GlassBackdrop =
    remember {
        GlassBackdrop(
            layers = emptyList(),
            backgroundColor = Color.Transparent,
            isEmpty = true,
        )
    }

/**
 * Wraps an existing [GlassBackdrop] with a custom [DrawScope] transform (e.g. scaling an internal
 * track layer around the refracting thumb center during press/drag).
 */
@Composable
fun rememberTransformedGlassBackdrop(
    backdrop: GlassBackdrop,
    onDraw: DrawScope.(targetSize: Size, drawBackdrop: DrawScope.() -> Unit) -> Unit,
): GlassBackdrop {
    val transformedEntries = remember(backdrop, onDraw) {
        backdrop.layers.map { entry ->
            GlassBackdrop.LayerEntry(
                layer = entry.layer,
                source = entry.source ?: entry,
                customDraw = onDraw,
            )
        }
    }
    return remember(transformedEntries) {
        GlassBackdrop(
            layers = transformedEntries,
            backgroundColor = Color.Transparent,
        )
    }
}

/**
 * Combines multiple [GlassBackdrop] sources in draw order (e.g. screen backdrop + tab icons backdrop)
 * so a foreground Liquid Glass lens refracts all underlying layers together.
 */
@Composable
fun rememberCombinedGlassBackdrop(
    vararg backdrops: GlassBackdrop?,
): GlassBackdrop? {
    val nonNull = backdrops.filterNotNull()
    if (nonNull.isEmpty()) return null
    val entries = nonNull.flatMap { it.layers }
    val canvasDraws = nonNull.mapNotNull { it.canvasDraw }
    val mergedCanvasDraw: (DrawScope.() -> Unit)? =
        if (canvasDraws.isEmpty()) {
            null
        } else {
            {
                for (block in canvasDraws) {
                    block()
                }
            }
        }
    return remember(*nonNull.toTypedArray()) {
        GlassBackdrop(
            layers = entries,
            backgroundColor = Color.Transparent,
            canvasDraw = mergedCanvasDraw,
        )
    }
}

/**
 * Marks a composable subtree as the live backdrop source for descendant [liquidGlass] modifiers.
 */
fun Modifier.backdropSource(
    backdrop: GlassBackdrop,
    enabled: () -> Boolean = { true },
): Modifier =
    this
        .onGloballyPositioned { coordinates ->
            backdrop.primaryEntry.capturesSubtree = true
            backdrop.primaryEntry.updateCoordinates(coordinates)
        }
        .drawWithContent {
            if (!enabled()) {
                drawContent()
                return@drawWithContent
            }
            val primary = backdrop.primaryEntry
            primary.capturesSubtree = true
            primary.isRecording = true
            try {
                primary.layer.record {
                    if (backdrop.backgroundColor != Color.Transparent) {
                        drawRect(backdrop.backgroundColor)
                    }
                    this@drawWithContent.drawContent()
                }
                if (!primary.hasRecorded) {
                    primary.hasRecorded = true
                }
            } finally {
                primary.isRecording = false
            }
            drawLayer(primary.layer)
        }

private fun isAncestorOrSelf(ancestor: LayoutCoordinates, node: LayoutCoordinates): Boolean {
    var cur: LayoutCoordinates? = node
    while (cur != null) {
        if (cur === ancestor) return true
        cur = cur.parentLayoutCoordinates
    }
    return false
}
