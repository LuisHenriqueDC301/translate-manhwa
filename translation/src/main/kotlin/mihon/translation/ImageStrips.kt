// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

import kotlin.math.min

private const val MAX_STRIP_HEIGHT = 2000
private const val STRIP_OVERLAP = 100
private const val DUPLICATE_IOU = 0.5f

/** A horizontal band of a page, from [top] inclusive to [bottom] exclusive. */
data class Strip(val top: Int, val bottom: Int) {
    val height: Int get() = bottom - top
}

/**
 * Splits a tall webtoon page into overlapping strips, so that the detector, which squeezes its
 * input into a square, still sees text at a readable size. The overlap keeps text that a cut runs
 * through whole in one of the two strips.
 */
fun splitIntoStrips(
    height: Int,
    maxHeight: Int = MAX_STRIP_HEIGHT,
    overlap: Int = STRIP_OVERLAP,
): List<Strip> {
    require(height > 0 && overlap < maxHeight)
    if (height <= maxHeight) return listOf(Strip(0, height))

    val strips = mutableListOf<Strip>()
    var top = 0
    while (true) {
        val bottom = min(top + maxHeight, height)
        strips += Strip(top, bottom)
        if (bottom >= height) break
        top = bottom - overlap
    }
    return strips
}

/** Keeps the best scored of the items that two overlapping strips both found. */
fun <T> removeDuplicates(
    items: List<T>,
    box: (T) -> BoundingBox,
    score: (T) -> Float,
): List<T> {
    val kept = mutableListOf<T>()
    for (item in items.sortedByDescending(score)) {
        val isDuplicate = kept.any { keptItem -> box(keptItem).iou(box(item)) > DUPLICATE_IOU }
        if (!isDuplicate) kept += item
    }
    return kept
}

/** [removeDuplicates] for detections, where only regions of the same kind can be duplicates. */
fun removeDuplicateRegions(regions: List<DetectedRegion>): List<DetectedRegion> {
    return regions.groupBy { it.kind }
        .values
        .flatMap { sameKind -> removeDuplicates(sameKind, DetectedRegion::box, DetectedRegion::score) }
}
