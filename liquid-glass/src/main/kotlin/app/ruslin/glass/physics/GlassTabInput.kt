package app.ruslin.glass.physics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker

/**
 * Only pointer coordinates and MotionEvent uptime enter deformation velocity.
 */
class GlassFingerVelocity(
    initialValue: Float,
    downTimeMillis: Long,
    range: Float,
) {
    private val tracker = VelocityTracker()
    private val span = range.coerceAtLeast(1f)

    init {
        tracker.addPosition(downTimeMillis, Offset(initialValue, 0f))
    }

    fun sample(value: Float, uptimeMillis: Long): Float {
        tracker.addPosition(uptimeMillis, Offset(value, 0f))
        return (tracker.calculateVelocity().x / span).let { if (it.isFinite()) it else 0f }
    }
}

/**
 * A tap never enters the velocity-producing drag path. Slop is in physical pixels.
 */
class GlassTabGesture(
    private val downX: Float,
    private val downY: Float,
    private val slop: Float,
) {
    var dragging: Boolean = false
        private set
    private var lastX = downX
    private var lastY = downY

    fun move(x: Float, y: Float): Boolean {
        if (x == lastX && y == lastY) return false
        lastX = x
        lastY = y
        if (!dragging) {
            val dx = x - downX
            val dy = y - downY
            dragging = dx * dx + dy * dy > slop * slop
        }
        return dragging
    }
}
