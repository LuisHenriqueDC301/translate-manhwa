package mihon.translation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.InputStream

// Webtoon pages come up to tens of thousands of pixels tall, and Android refuses to draw bitmaps
// much over 100 MB, so large pages are decoded at a lower resolution.
private const val MAX_PAGE_WIDTH = 1600
private const val MAX_PAGE_PIXELS = 20_000_000

/** Decodes a page image, halving its size until it's small enough to analyze and draw. */
fun decodePage(open: () -> InputStream): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }

    var sampleSize = 1
    while (
        bounds.outWidth / sampleSize > MAX_PAGE_WIDTH ||
        bounds.outWidth.toLong() * bounds.outHeight / (sampleSize * sampleSize) > MAX_PAGE_PIXELS
    ) {
        sampleSize *= 2
    }

    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return open().use { BitmapFactory.decodeStream(it, null, options) } ?: error("The image couldn't be decoded")
}
