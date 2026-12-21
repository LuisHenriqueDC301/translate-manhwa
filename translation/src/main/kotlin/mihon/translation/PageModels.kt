package mihon.translation

import kotlin.time.Duration

/** The classes of ogkalu/comic-text-and-bubble-detector, in the model's label order. */
enum class RegionKind {
    Bubble,
    TextInBubble,
    FreeText,

    /** Text lines the detector missed, grouped into a bubble by their layout. */
    TextCluster,
}

data class DetectedRegion(
    val box: BoundingBox,
    val kind: RegionKind,
    val score: Float,
)

/** One line of text as the OCR engine read it. */
data class TextLine(
    val box: BoundingBox,
    val text: String,
    val confidence: Float,
)

enum class SourceLanguage {
    Korean,
    English,
}

/** Lines of one region that are read together, such as one speech box inside a bubble. */
data class TextGroup(
    val box: BoundingBox,
    val lines: List<TextLine>,
    val text: String,
    /** Null when the text is OCR noise rather than Korean or English. */
    val language: SourceLanguage?,
)

data class AnalyzedRegion(
    val region: DetectedRegion,
    val groups: List<TextGroup>,
    /** Decorative title or logo lettering, which isn't translated. */
    val isTitle: Boolean,
)

data class PageAnalysis(
    val width: Int,
    val height: Int,
    val regions: List<AnalyzedRegion>,
    val ocrAvailable: Boolean,
    val timings: PageTimings,
)

data class PageTimings(
    val detection: Duration,
    val ocr: Duration,
    val grouping: Duration,
)
