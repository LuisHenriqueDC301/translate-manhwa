package mihon.translation

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * Reads Korean and English text with ML Kit. ML Kit doesn't say whether its Korean model reads
 * Latin script, so the Latin model runs too and [mergeRecognizedLines] keeps the better read.
 */
class PageTextRecognizer : AutoCloseable {

    val isAvailable = true

    private val korean = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    private val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** Reads the lines of [strip], a band of the page starting [offsetY] pixels from its top. */
    suspend fun recognize(strip: Bitmap, offsetY: Int): List<TextLine> {
        val image = InputImage.fromBitmap(strip, 0)
        val koreanLines = korean.process(image).await().toLines(offsetY)
        val latinLines = latin.process(image).await().toLines(offsetY)
        return mergeRecognizedLines(koreanLines, latinLines)
    }

    override fun close() {
        korean.close()
        latin.close()
    }
}

private fun Text.toLines(offsetY: Int): List<TextLine> {
    return textBlocks.flatMap { block ->
        block.lines.mapNotNull { line ->
            val rect = line.boundingBox ?: return@mapNotNull null
            TextLine(
                box = BoundingBox(
                    left = rect.left.toFloat(),
                    top = (rect.top + offsetY).toFloat(),
                    right = rect.right.toFloat(),
                    bottom = (rect.bottom + offsetY).toFloat(),
                ),
                text = line.text,
                confidence = line.confidence,
            )
        }
    }
}
