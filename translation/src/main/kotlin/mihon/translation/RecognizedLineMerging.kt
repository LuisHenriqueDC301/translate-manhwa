package mihon.translation

private const val SAME_LINE_IOU = 0.5f
private const val COVERED_BY_KOREAN = 0.3f

/**
 * Joins what the Korean and Latin OCR models read on the same image. Where both read a line, the
 * Korean read wins if it holds Hangul, and the Latin one otherwise, since that model reads English
 * best. Lines only one model found are kept, except Latin reads lying over Hangul, which are that
 * model guessing at a script it doesn't know.
 */
fun mergeRecognizedLines(koreanLines: List<TextLine>, latinLines: List<TextLine>): List<TextLine> {
    val unmatchedLatin = latinLines.toMutableList()
    val merged = mutableListOf<TextLine>()
    for (koreanLine in koreanLines) {
        val latinLine = unmatchedLatin.maxByOrNull { it.box.iou(koreanLine.box) }
            ?.takeIf { it.box.iou(koreanLine.box) > SAME_LINE_IOU }
        if (latinLine == null) {
            merged += koreanLine
            continue
        }
        unmatchedLatin -= latinLine
        merged += if (detectSourceLanguage(koreanLine.text) == SourceLanguage.Korean) koreanLine else latinLine
    }
    val hangulLines = merged.filter { detectSourceLanguage(it.text) == SourceLanguage.Korean }
    return merged + unmatchedLatin.filterNot { latinLine ->
        hangulLines.any { it.box.intersectionArea(latinLine.box) >= latinLine.box.area * COVERED_BY_KOREAN }
    }
}
