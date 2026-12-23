// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val TEXT_PAD_X = 14f
private const val TEXT_PAD_Y = 10f
private const val MAX_FONT_SIZE = 36f
private const val MIN_FONT_SIZE = 8f
private const val LIGHT_SURFACE = 0.65

/** Lines of text at the size that fits them in a box. */
data class FittedText(
    val fontSize: Float,
    val lines: List<String>,
    /** Whether lines were cut, ending in "...", because none of the sizes fit. */
    val ellipsized: Boolean,
)

/** How wide [text] is drawn at a font size, and how tall a line of that size is. */
interface TextMeasurer {
    fun width(text: String, fontSize: Float): Float
    fun lineHeight(fontSize: Float): Float
}

/** The gap between lines, about a fifth of the font size. */
fun lineSpacing(fontSize: Float): Float = max(4f, (fontSize / 5).toInt().toFloat())

/**
 * The largest font size, from a size proportional to the box down to the smallest readable one, at
 * which [text] wraps within [width] and [height]. When none fits, the smallest size is used and the
 * lines that don't fit are cut.
 */
fun fitText(text: String, width: Float, height: Float, measurer: TextMeasurer): FittedText {
    val startSize = (height * 0.7f).toInt().toFloat().coerceIn(10f, MAX_FONT_SIZE)
    var size = startSize
    while (size >= MIN_FONT_SIZE) {
        val lines = wrapText(text, width) { measurer.width(it, size) }
        val fits = blockHeight(lines.size, size, measurer) <= height &&
            lines.all { measurer.width(it, size) <= width }
        if (fits && lines.isNotEmpty()) return FittedText(size, lines, ellipsized = false)
        size -= 1f
    }

    val lines = wrapText(text, width) { measurer.width(it, MIN_FONT_SIZE) }
    val lineStep = measurer.lineHeight(MIN_FONT_SIZE) + lineSpacing(MIN_FONT_SIZE)
    val maxLines = max(1, ((height + lineSpacing(MIN_FONT_SIZE)) / lineStep).toInt())
    if (lines.size <= maxLines) return FittedText(MIN_FONT_SIZE, lines, ellipsized = false)
    val kept = lines.take(maxLines).toMutableList()
    kept[kept.lastIndex] = kept.last().trimEnd() + "..."
    return FittedText(MIN_FONT_SIZE, kept, ellipsized = true)
}

/** Breaks [text] at spaces into lines no wider than [maxWidth], where a single word allows. */
fun wrapText(text: String, maxWidth: Float, width: (String) -> Float): List<String> {
    val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()

    val lines = mutableListOf<String>()
    var current = words.first()
    for (word in words.drop(1)) {
        val candidate = "$current $word"
        if (width(candidate) <= maxWidth) {
            current = candidate
        } else {
            lines += current
            current = word
        }
    }
    lines += current
    return lines
}

fun blockHeight(lineCount: Int, fontSize: Float, measurer: TextMeasurer): Float {
    if (lineCount == 0) return 0f
    return lineCount * measurer.lineHeight(fontSize) + (lineCount - 1) * lineSpacing(fontSize)
}

/**
 * Where a translation is drawn: around the lines it replaces, padded since glyphs reach past their OCR
 * boxes, and widened towards the bubble when the bubble is much wider. Portuguese runs longer than
 * Korean, so the box also grows towards the bubble's height, which FrankYomik's English didn't need.
 */
fun renderBox(textBox: BoundingBox, regionBox: BoundingBox, pageWidth: Int, pageHeight: Int): BoundingBox {
    val padded = BoundingBox(
        left = max(0f, textBox.left - TEXT_PAD_X),
        top = max(0f, textBox.top - TEXT_PAD_Y),
        right = min(pageWidth.toFloat(), textBox.right + TEXT_PAD_X),
        bottom = min(pageHeight.toFloat(), textBox.bottom + TEXT_PAD_Y),
    )
    val (left, right) = expandAxis(padded.left, padded.right, regionBox.left, regionBox.right, maxGrowth = 1.3f)
    val (top, bottom) = expandAxis(padded.top, padded.bottom, regionBox.top, regionBox.bottom, maxGrowth = 1.5f)
    return BoundingBox(left, top, right, bottom)
}

private fun expandAxis(start: Float, end: Float, refStart: Float, refEnd: Float, maxGrowth: Float): Pair<Float, Float> {
    val size = end - start
    val refSize = refEnd - refStart
    if (refSize < size * 1.2f) return start to end
    val target = min(refSize * 0.85f, size * maxGrowth)
    val center = (start + end) / 2
    return max(refStart, center - target / 2) to min(refEnd, center + target / 2)
}

/** Each channel's median, which ignores the text strokes inside a background sample. */
fun medianColor(pixels: IntArray, fallback: Int = WHITE): Int {
    if (pixels.isEmpty()) return fallback
    fun median(shift: Int): Int {
        val values = IntArray(pixels.size) { pixels[it] shr shift and 0xFF }
        values.sort()
        return values[values.size / 2]
    }
    return argb(red = median(16), green = median(8), blue = median(0))
}

/** Perceived brightness from 0 for black to 1 for white. */
fun luminance(color: Int): Double {
    return (0.299 * color.red + 0.587 * color.green + 0.114 * color.blue) / 255.0
}

/** Black on light surfaces and white on dark ones. */
fun contrastingTextColor(surface: Int): Int = if (luminance(surface) < LIGHT_SURFACE) WHITE else BLACK

/**
 * The colour of the original text when it has a distinct hue, such as gold or pink lettering, so the
 * translation keeps it. Null for plain black, white or grey text, and for colours too close to the
 * surface to read.
 */
fun distinctTextColor(textPixels: IntArray, surface: Int): Int? {
    val strokes = textPixels.filter { colorDistance(it, surface) > 60.0 }
    if (strokes.size < 10) return null

    val colored = strokes.filter { pixel ->
        val (_, saturation, value) = hsv(pixel)
        saturation > 40 && value > 100
    }
    if (colored.size < strokes.size * 0.15) return null

    val color = medianColor(colored.toIntArray())
    if (luminance(color) < 0.3) return null

    val (hue, saturation, _) = hsv(color)
    val (surfaceHue, surfaceSaturation, surfaceValue) = hsv(surface)
    if (surfaceSaturation > 30 && surfaceValue > 50) {
        val hueDistance = kotlin.math.abs(hue - surfaceHue).let { min(it, 180 - it) }
        if (hueDistance < 25) return null
    }
    if (saturation < 50) return null
    if (contrastRatio(color, surface) < 3.0) return null
    return color
}

private fun colorDistance(a: Int, b: Int): Double {
    val red = (a.red - b.red).toDouble()
    val green = (a.green - b.green).toDouble()
    val blue = (a.blue - b.blue).toDouble()
    return kotlin.math.sqrt(red * red + green * green + blue * blue)
}

/** Hue from 0 to 180, saturation and value from 0 to 255, as OpenCV counts them. */
private fun hsv(color: Int): Triple<Int, Int, Int> {
    val red = color.red / 255.0
    val green = color.green / 255.0
    val blue = color.blue / 255.0
    val maxChannel = maxOf(red, green, blue)
    val minChannel = minOf(red, green, blue)
    val delta = maxChannel - minChannel
    val hueDegrees = when {
        delta == 0.0 -> 0.0
        maxChannel == red -> 60 * (((green - blue) / delta).mod(6.0))
        maxChannel == green -> 60 * ((blue - red) / delta + 2)
        else -> 60 * ((red - green) / delta + 4)
    }
    val saturation = if (maxChannel == 0.0) 0.0 else delta / maxChannel
    return Triple((hueDegrees / 2).toInt(), (saturation * 255).toInt(), (maxChannel * 255).toInt())
}

/** The WCAG contrast ratio of two colours, 3 being the minimum for large text. */
fun contrastRatio(a: Int, b: Int): Double {
    fun channel(value: Int): Double {
        val normalized = value / 255.0
        return if (normalized <= 0.04045) normalized / 12.92 else ((normalized + 0.055) / 1.055).pow(2.4)
    }
    fun relative(color: Int) =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    val lighter = max(relative(a), relative(b))
    val darker = min(relative(a), relative(b))
    return (lighter + 0.05) / (darker + 0.05)
}

const val WHITE = 0xFFFFFFFF.toInt()
const val BLACK = 0xFF000000.toInt()

fun argb(red: Int, green: Int, blue: Int, alpha: Int = 255): Int {
    return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}

private val Int.red: Int get() = this shr 16 and 0xFF
private val Int.green: Int get() = this shr 8 and 0xFF
private val Int.blue: Int get() = this and 0xFF
