package mihon.translation

import kotlin.math.max
import kotlin.math.min

/** An axis-aligned box in page pixels, with [right] and [bottom] exclusive. */
data class BoundingBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val area: Float get() = max(0f, width) * max(0f, height)
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2

    fun offsetY(dy: Float) = copy(top = top + dy, bottom = bottom + dy)

    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom

    fun union(other: BoundingBox) = BoundingBox(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom),
    )

    fun intersectionArea(other: BoundingBox): Float {
        val overlapWidth = min(right, other.right) - max(left, other.left)
        val overlapHeight = min(bottom, other.bottom) - max(top, other.top)
        if (overlapWidth <= 0f || overlapHeight <= 0f) return 0f
        return overlapWidth * overlapHeight
    }

    fun iou(other: BoundingBox): Float {
        val intersection = intersectionArea(other)
        val union = area + other.area - intersection
        return if (union > 0f) intersection / union else 0f
    }

    companion object {
        fun around(boxes: List<BoundingBox>): BoundingBox = boxes.reduce(BoundingBox::union)
    }
}
