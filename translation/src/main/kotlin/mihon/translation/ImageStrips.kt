// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

private const val MAX_STRIP_HEIGHT = 2000
private const val STRIP_OVERLAP = 100
private const val DUPLICATE_IOU = 0.5f

/** How near a strip's edge a box has to end to count as cut off by it. */
private const val CUT_EDGE_MARGIN = 16f

/** Share of the narrower box's width two halves of one cut bubble have in common. */
private const val CUT_HALVES_OVERLAP_X = 0.8f

/** A horizontal band of a page, from [top] inclusive to [bottom] exclusive. */
data class Strip(val top: Int, val bottom: Int) {
    val height: Int get() = bottom - top
}

/**
 * Splits a tall webtoon page into overlapping strips, so that the detector, which squeezes its
 * input into a square, still sees text at a readable size. The overlap keeps text that a cut runs
 * through whole in one of the two strips. A strip stretches by up to a quarter to take in a short
 * remainder, since each strip costs a full detector run however short it is.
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
        val remainder = height - (top + maxHeight)
        val bottom = if (remainder <= maxHeight / 4) height else top + maxHeight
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

/**
 * Joins the detections of all strips into one list for the page. A bubble taller than the overlap
 * is cut in two by the strips' edge, so the half that ends on the edge of one strip and the half
 * that starts on the edge of the next become one region again before duplicates are removed.
 */
fun stitchStripRegions(regionsByStrip: List<Pair<Strip, List<DetectedRegion>>>): List<DetectedRegion> {
    val stitched = regionsByStrip.first().second.toMutableList()
    for ((previous, next) in regionsByStrip.zipWithNext()) {
        val (upperStrip, _) = previous
        val (lowerStrip, lowerRegions) = next
        for (lowerHalf in lowerRegions) {
            val upperHalf = stitched.firstOrNull { it.isUpperHalfOf(lowerHalf, upperStrip, lowerStrip) }
            if (upperHalf == null) {
                stitched += lowerHalf
                continue
            }
            stitched -= upperHalf
            stitched += DetectedRegion(
                box = upperHalf.box.union(lowerHalf.box),
                kind = upperHalf.kind,
                score = maxOf(upperHalf.score, lowerHalf.score),
            )
        }
    }
    return removeDuplicateRegions(stitched)
}

private fun DetectedRegion.isUpperHalfOf(lowerHalf: DetectedRegion, upperStrip: Strip, lowerStrip: Strip): Boolean {
    if (kind != lowerHalf.kind) return false
    val endsOnCut = box.bottom >= upperStrip.bottom - CUT_EDGE_MARGIN
    val otherStartsOnCut = lowerHalf.box.top <= lowerStrip.top + CUT_EDGE_MARGIN
    if (!endsOnCut || !otherStartsOnCut) return false

    val overlapX = minOf(box.right, lowerHalf.box.right) - maxOf(box.left, lowerHalf.box.left)
    val narrowerWidth = minOf(box.width, lowerHalf.box.width)
    return narrowerWidth > 0f && overlapX / narrowerWidth >= CUT_HALVES_OVERLAP_X
}

/** [removeDuplicates] for detections, where only regions of the same kind can be duplicates. */
fun removeDuplicateRegions(regions: List<DetectedRegion>): List<DetectedRegion> {
    return regions.groupBy { it.kind }
        .values
        .flatMap { sameKind -> removeDuplicates(sameKind, DetectedRegion::box, DetectedRegion::score) }
}
