// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val CLEAR_PAD = 8f
private const val BACKGROUND_BAND = 8

/**
 * Draws translations over a page: it paints over the original text with the background around it,
 * and writes each translation in Comic Neue at the largest size that fits where the text was.
 */
class PageRenderer(context: Context) {

    private val typeface = Typeface.createFromAsset(context.assets, "fonts/ComicNeue-Bold.otf")

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = this@PageRenderer.typeface }

    private val measurer = object : TextMeasurer {
        override fun width(text: String, fontSize: Float): Float {
            textPaint.textSize = fontSize
            return textPaint.measureText(text)
        }

        override fun lineHeight(fontSize: Float): Float {
            textPaint.textSize = fontSize
            val metrics = textPaint.fontMetrics
            return metrics.descent - metrics.ascent
        }
    }

    /** A copy of [page] with [translations], keyed by [translationItemId], drawn over its text. */
    fun render(page: Bitmap, analysis: PageAnalysis, translations: Map<String, String>): Bitmap {
        val output = page.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val fill = Paint()

        analysis.regions.forEachIndexed { regionIndex, region ->
            if (region.isTitle) return@forEachIndexed
            region.groups.forEachIndexed groups@{ groupIndex, group ->
                val translation = translations[translationItemId(regionIndex, groupIndex)] ?: return@groups
                val isOverArt = region.region.kind == RegionKind.FreeText
                val clearBounds = if (isOverArt) pageBox(page) else region.region.box

                for (line in group.lines) {
                    fill.color = medianColor(bandAround(page, line.box))
                    canvas.drawRect(line.box.padded(CLEAR_PAD).clampedTo(clearBounds).toRectF(), fill)
                }

                val box = renderBox(group.box, region.region.box, page.width, page.height)
                val surface = medianColor(pixelsIn(page, box))
                val textColor = distinctTextColor(pixelsIn(page, group.box), surface)
                    ?: contrastingTextColor(surface)
                drawText(canvas, translation, box, textColor, surface, isOverArt)
            }
        }
        return output
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        box: BoundingBox,
        textColor: Int,
        surface: Int,
        isOverArt: Boolean,
    ) {
        val marginX = max(10f, box.width * 0.05f)
        val marginY = max(10f, box.height * 0.05f)
        val fitWidth = box.width - marginX * 2
        val fitHeight = box.height - marginY * 2
        if (fitWidth < 10f || fitHeight < 10f) return

        val fitted = fitText(text, fitWidth, fitHeight, measurer)
        textPaint.textSize = fitted.fontSize
        val metrics = textPaint.fontMetrics
        val lineHeight = metrics.descent - metrics.ascent
        val gap = lineSpacing(fitted.fontSize)
        val totalHeight = blockHeight(fitted.lines.size, fitted.fontSize, measurer)
        val top = box.top + max(0f, (box.height - totalHeight) / 2)

        if (isOverArt) {
            // Text over artwork gets a soft-edged backing in the colour around it, so it reads like a caption
            val widest = fitted.lines.maxOf { textPaint.measureText(it) }
            val backing = RectF(
                box.centerX - widest / 2 - marginX / 2,
                top - gap,
                box.centerX + widest / 2 + marginX / 2,
                top + totalHeight + gap,
            )
            val backingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = surface
                alpha = 230
            }
            canvas.drawRoundRect(backing, fitted.fontSize / 2, fitted.fontSize / 2, backingPaint)
        }

        textPaint.style = Paint.Style.FILL
        textPaint.color = textColor
        fitted.lines.forEachIndexed { index, line ->
            val baseline = top + index * (lineHeight + gap) - metrics.ascent
            val x = box.centerX - textPaint.measureText(line) / 2
            canvas.drawText(line, x, baseline, textPaint)
        }
    }

    private fun pageBox(page: Bitmap) = BoundingBox(0f, 0f, page.width.toFloat(), page.height.toFloat())

    /** The pixels of a band just outside [box], where the background around text shows. */
    private fun bandAround(page: Bitmap, box: BoundingBox): IntArray {
        val left = box.left.roundToInt().coerceIn(0, page.width)
        val top = box.top.roundToInt().coerceIn(0, page.height)
        val right = box.right.roundToInt().coerceIn(0, page.width)
        val bottom = box.bottom.roundToInt().coerceIn(0, page.height)
        val bands = listOf(
            BoundingBox(left.toFloat(), (top - BACKGROUND_BAND).toFloat(), right.toFloat(), top.toFloat()),
            BoundingBox(left.toFloat(), bottom.toFloat(), right.toFloat(), (bottom + BACKGROUND_BAND).toFloat()),
            BoundingBox((left - BACKGROUND_BAND).toFloat(), top.toFloat(), left.toFloat(), bottom.toFloat()),
            BoundingBox(right.toFloat(), top.toFloat(), (right + BACKGROUND_BAND).toFloat(), bottom.toFloat()),
        )
        return bands.map { pixelsIn(page, it) }.reduce(IntArray::plus)
    }

    private fun pixelsIn(page: Bitmap, box: BoundingBox): IntArray {
        val left = box.left.roundToInt().coerceIn(0, page.width)
        val top = box.top.roundToInt().coerceIn(0, page.height)
        val right = box.right.roundToInt().coerceIn(0, page.width)
        val bottom = box.bottom.roundToInt().coerceIn(0, page.height)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return IntArray(0)
        val pixels = IntArray(width * height)
        page.getPixels(pixels, 0, width, left, top, width, height)
        return pixels
    }
}

private fun BoundingBox.padded(pad: Float) = BoundingBox(left - pad, top - pad, right + pad, bottom + pad)

private fun BoundingBox.clampedTo(bounds: BoundingBox) = BoundingBox(
    left = max(left, bounds.left),
    top = max(top, bounds.top),
    right = min(right, bounds.right),
    bottom = min(bottom, bounds.bottom),
)

private fun BoundingBox.toRectF() = RectF(left, top, right, bottom)
