// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val CLUSTER_GAP = 40f
private const val CLUSTER_PAD_X = 15f
private const val CLUSTER_PAD_Y = 10f

private const val SUBGROUP_GAP = 20f
private const val SUBGROUP_X_OFFSET = 50f
private const val SUBGROUP_LARGE_X_OFFSET = 100f

private const val TITLE_MIN_HEIGHT = 60f
private const val TITLE_MAX_CHARS = 2f

/** Share of a text box that has to lie in a bubble for the bubble to stand for it. */
private const val COVERED_BY_BUBBLE = 0.5f

/**
 * Puts the OCR [lines] of a page into the [detected] regions and reads each region as one or
 * more groups of text, in reading order from the top. Lines outside every region are clustered
 * into bubbles of their own, apart from sound effects, which aren't dialogue.
 */
fun groupPage(
    detected: List<DetectedRegion>,
    lines: List<TextLine>,
    width: Int,
    height: Int,
): List<AnalyzedRegion> {
    val bubbles = detected.filter { it.kind == RegionKind.Bubble }
    val regions = detected.filter { region ->
        region.kind != RegionKind.TextInBubble || bubbles.none { it.covers(region) }
    }

    val linesByRegion = regions.associateWith { mutableListOf<TextLine>() }
    val looseLines = mutableListOf<TextLine>()
    for (line in lines) {
        val region = regions
            .filter { it.box.contains(line.box.centerX, line.box.centerY) }
            .minByOrNull { it.box.area }
        if (region != null) {
            linesByRegion.getValue(region) += line
        } else {
            looseLines += line
        }
    }

    val clusters = clusterLines(looseLines.filterNot(::isSoundEffect)).map { cluster ->
        val textBox = BoundingBox.around(cluster.map(TextLine::box))
        val region = DetectedRegion(
            box = textBox.padded(width, height),
            kind = RegionKind.TextCluster,
            score = cluster.map(TextLine::confidence).average().toFloat(),
        )
        region to cluster
    }

    return (linesByRegion.toList() + clusters)
        .map { (region, regionLines) -> analyzeRegion(region, regionLines) }
        .sortedWith(compareBy({ it.region.box.top }, { it.region.box.left }))
}

private fun DetectedRegion.covers(other: DetectedRegion): Boolean {
    return box.intersectionArea(other.box) >= other.box.area * COVERED_BY_BUBBLE
}

private fun BoundingBox.padded(width: Int, height: Int) = BoundingBox(
    left = max(0f, left - CLUSTER_PAD_X),
    top = max(0f, top - CLUSTER_PAD_Y),
    right = min(width.toFloat(), right + CLUSTER_PAD_X),
    bottom = min(height.toFloat(), bottom + CLUSTER_PAD_Y),
)

private fun analyzeRegion(region: DetectedRegion, lines: List<TextLine>): AnalyzedRegion {
    val groups = splitIntoGroups(lines).map { groupLines ->
        val text = groupLines.joinToString(" ") { it.text.trim() }
        TextGroup(
            box = BoundingBox.around(groupLines.map(TextLine::box)),
            lines = groupLines,
            text = text,
            language = detectSourceLanguage(text),
        )
    }
    return AnalyzedRegion(region = region, groups = groups, isTitle = isTitleText(lines))
}

/**
 * Artistic sound effects are drawn huge, and joining them to clusters would pull nearby dialogue
 * into one bubble. One tall character, or two very tall ones, is a sound effect; short dialogue
 * such as "뭐?" is not.
 */
fun isSoundEffect(line: TextLine): Boolean {
    val chars = line.text.trim().length
    val lineHeight = line.box.height
    return (chars == 1 && lineHeight > 100f) || (chars <= 2 && lineHeight > 200f)
}

/** Groups lines that sit close above each other and overlap sideways, as lines of one bubble do. */
fun clusterLines(lines: List<TextLine>, gap: Float = CLUSTER_GAP): List<List<TextLine>> {
    val clusters = mutableListOf<MutableList<TextLine>>()
    for (line in lines.sortedBy { it.box.centerY }) {
        val cluster = clusters.firstOrNull { shouldJoin(it, line, gap) }
        if (cluster != null) {
            cluster += line
        } else {
            clusters += mutableListOf(line)
        }
    }
    return clusters
}

private fun shouldJoin(cluster: List<TextLine>, line: TextLine, gap: Float): Boolean {
    val clusterBox = BoundingBox.around(cluster.map(TextLine::box))
    val lineBox = line.box

    val verticalGap = maxOf(0f, lineBox.top - clusterBox.bottom, clusterBox.top - lineBox.bottom)
    if (verticalGap > gap) return false

    val horizontalOverlap = min(clusterBox.right, lineBox.right) - max(clusterBox.left, lineBox.left)
    val narrowerWidth = min(clusterBox.width, lineBox.width)
    return !(narrowerWidth > 0f && horizontalOverlap / narrowerWidth < -0.5f)
}

/**
 * Splits the lines of one region into speech boxes. A new box starts after a vertical gap with a
 * sideways shift, which tells two boxes apart from two lines of one message, or after a large
 * sideways shift alone, which catches overlapping bubbles whose lines nearly touch.
 */
fun splitIntoGroups(lines: List<TextLine>): List<List<TextLine>> {
    if (lines.isEmpty()) return emptyList()

    val groups = mutableListOf<MutableList<TextLine>>()
    for (line in lines.sortedBy { it.box.top }) {
        val group = groups.lastOrNull()
        if (group == null) {
            groups += mutableListOf(line)
            continue
        }
        val gap = line.box.top - group.maxOf { it.box.bottom }
        val groupCenterX = group.map { it.box.centerX }.average().toFloat()
        val offsetX = abs(line.box.centerX - groupCenterX)

        val startsNewGroup = (gap > SUBGROUP_GAP && offsetX > SUBGROUP_X_OFFSET) ||
            offsetX > SUBGROUP_LARGE_X_OFFSET
        if (startsNewGroup) {
            groups += mutableListOf(line)
        } else {
            group += line
        }
    }
    return groups
}

/** Decorative titles are tall lettering read one or two characters at a time. */
fun isTitleText(lines: List<TextLine>): Boolean {
    if (lines.isEmpty()) return false
    val averageHeight = lines.map { it.box.height }.average()
    val averageChars = lines.map { it.text.trim().length }.average()
    return averageHeight > TITLE_MIN_HEIGHT && averageChars <= TITLE_MAX_CHARS
}
