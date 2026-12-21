package mihon.translation

import android.graphics.Bitmap

/** Builds without ML Kit, such as FOSS ones, have no OCR engine. */
class PageTextRecognizer : AutoCloseable {

    val isAvailable = false

    suspend fun recognize(strip: Bitmap, offsetY: Int): List<TextLine> = emptyList()

    override fun close() = Unit
}
