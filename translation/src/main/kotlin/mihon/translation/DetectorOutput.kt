package mihon.translation

/** Side of the square image the detector takes. */
const val DETECTOR_INPUT_SIZE = 640

// Thresholds from FrankYomik, which runs the same model revision
private const val MIN_SCORE = 0.35f
private const val MIN_FREE_TEXT_SCORE = 0.6f

/**
 * Turns the detector's outputs into regions in page pixels.
 *
 * The exported model already scales [boxes] to the size passed as `orig_target_sizes`, as
 * `x1, y1, x2, y2` for each query, so they only need moving down by the strip's [offsetY].
 */
fun parseDetections(
    labels: LongArray,
    boxes: FloatArray,
    scores: FloatArray,
    offsetY: Float,
): List<DetectedRegion> {
    require(boxes.size == labels.size * 4 && scores.size == labels.size)
    return labels.indices.mapNotNull { index ->
        val kind = RegionKind.entries.getOrNull(labels[index].toInt())
            ?.takeIf { it != RegionKind.TextCluster }
            ?: return@mapNotNull null
        val score = scores[index]
        val minScore = if (kind == RegionKind.FreeText) MIN_FREE_TEXT_SCORE else MIN_SCORE
        if (score < minScore) return@mapNotNull null

        val box = BoundingBox(
            left = boxes[index * 4],
            top = boxes[index * 4 + 1] + offsetY,
            right = boxes[index * 4 + 2],
            bottom = boxes[index * 4 + 3] + offsetY,
        )
        if (box.area <= 0f) return@mapNotNull null
        DetectedRegion(box = box, kind = kind, score = score)
    }
}

/**
 * Lays out ARGB [pixels] of a [DETECTOR_INPUT_SIZE] square image as the detector's input: planar
 * RGB scaled to 0..1, without mean and deviation normalisation, as the model's preprocessor config
 * asks.
 */
fun pixelsToDetectorInput(pixels: IntArray): FloatArray {
    val planeSize = DETECTOR_INPUT_SIZE * DETECTOR_INPUT_SIZE
    require(pixels.size == planeSize)
    val input = FloatArray(planeSize * 3)
    pixels.forEachIndexed { index, pixel ->
        input[index] = (pixel shr 16 and 0xFF) / 255f
        input[planeSize + index] = (pixel shr 8 and 0xFF) / 255f
        input[planeSize * 2 + index] = (pixel and 0xFF) / 255f
    }
    return input
}
