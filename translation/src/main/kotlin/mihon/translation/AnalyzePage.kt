package mihon.translation

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.measureTimedValue

/** Finds the text regions of a page and reads the Korean or English text in each of them. */
suspend fun analyzePage(
    page: Bitmap,
    detector: BubbleDetector,
    recognizer: PageTextRecognizer,
): PageAnalysis = withContext(Dispatchers.Default) {
    var detectionTime = Duration.ZERO
    var ocrTime = Duration.ZERO
    val regions = mutableListOf<DetectedRegion>()
    val lines = mutableListOf<TextLine>()

    for (strip in splitIntoStrips(page.height)) {
        val stripBitmap = Bitmap.createBitmap(page, 0, strip.top, page.width, strip.height)
        try {
            val (stripRegions, stripDetectionTime) = measureTimedValue {
                detector.detect(stripBitmap, strip.top)
            }
            regions += stripRegions
            detectionTime += stripDetectionTime

            if (recognizer.isAvailable) {
                val (stripLines, stripOcrTime) = measureTimedValue {
                    recognizer.recognize(stripBitmap, strip.top)
                }
                lines += stripLines
                ocrTime += stripOcrTime
            }
        } finally {
            if (stripBitmap !== page) stripBitmap.recycle()
        }
    }

    val (analyzed, groupingTime) = measureTimedValue {
        groupPage(
            detected = removeDuplicateRegions(regions),
            lines = removeDuplicates(lines, TextLine::box, TextLine::confidence),
            width = page.width,
            height = page.height,
        )
    }

    PageAnalysis(
        width = page.width,
        height = page.height,
        regions = analyzed,
        ocrAvailable = recognizer.isAvailable,
        timings = PageTimings(detection = detectionTime, ocr = ocrTime, grouping = groupingTime),
    )
}
