package mihon.translation

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.floats.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldEndWith
import org.junit.jupiter.api.Test

class BubbleLayoutTest {

    /** Every character half as wide as the font size, every line as tall as it. */
    private val measurer = object : TextMeasurer {
        override fun width(text: String, fontSize: Float) = text.length * fontSize * 0.5f
        override fun lineHeight(fontSize: Float) = fontSize
    }

    @Test
    fun `wraps at spaces within the width`() {
        wrapText("Aonde você vai agora?", maxWidth = 10f) { it.length.toFloat() } shouldContainExactly
            listOf("Aonde você", "vai agora?")
        wrapText("   ", maxWidth = 10f) { it.length.toFloat() } shouldBe emptyList()
    }

    @Test
    fun `keeps a word longer than the width on its own line`() {
        wrapText("Inacreditável sim", maxWidth = 5f) { it.length.toFloat() } shouldContainExactly
            listOf("Inacreditável", "sim")
    }

    @Test
    fun `picks the largest size that fits, starting near the box height`() {
        val fitted = fitText("Oi", width = 200f, height = 40f, measurer = measurer)

        // 70% of the height is where the search starts
        fitted.fontSize shouldBe 28f
        fitted.lines shouldContainExactly listOf("Oi")
        fitted.ellipsized shouldBe false
    }

    @Test
    fun `shrinks and wraps long text until it fits`() {
        val text = "Você não pode sair andando assim ainda, está machucado!"
        val fitted = fitText(text, width = 120f, height = 100f, measurer = measurer)

        fitted.lines.size shouldNotBe 1
        blockHeight(fitted.lines.size, fitted.fontSize, measurer) shouldBeLessThanOrEqual 100f
        fitted.lines.forEach { measurer.width(it, fitted.fontSize) shouldBeLessThanOrEqual 120f }
        fitted.lines.joinToString(" ") shouldBe text
    }

    @Test
    fun `never starts above 36 or below 10`() {
        fitText("A", width = 500f, height = 500f, measurer = measurer).fontSize shouldBe 36f
        fitText("A", width = 500f, height = 12f, measurer = measurer).fontSize shouldBe 10f
    }

    @Test
    fun `cuts what doesn't fit at the smallest size`() {
        val text = List(40) { "palavra" }.joinToString(" ")
        val fitted = fitText(text, width = 60f, height = 30f, measurer = measurer)

        fitted.fontSize shouldBe 8f
        fitted.ellipsized shouldBe true
        fitted.lines.last() shouldEndWith "..."
        blockHeight(fitted.lines.size, fitted.fontSize, measurer) shouldBeLessThanOrEqual 30f
    }

    @Test
    fun `pads the text box and grows it towards a much larger bubble`() {
        val text = BoundingBox(100f, 100f, 200f, 140f)
        val bubble = BoundingBox(50f, 60f, 300f, 260f)

        val box = renderBox(text, bubble, pageWidth = 800, pageHeight = 1000)

        // Padded to 128 x 60, then grown to 1.3x the width and 1.5x the height around the centre
        box shouldBe BoundingBox(66.8f, 75f, 233.2f, 165f)
    }

    @Test
    fun `keeps the padded box when the bubble isn't much larger`() {
        val text = BoundingBox(5f, 5f, 100f, 40f)
        val bubble = BoundingBox(0f, 0f, 120f, 60f)

        renderBox(text, bubble, pageWidth = 110, pageHeight = 1000) shouldBe BoundingBox(0f, 0f, 110f, 50f)
    }

    @Test
    fun `takes each channel's median as the background`() {
        val white = argb(255, 255, 255)
        val black = argb(0, 0, 0)

        medianColor(intArrayOf(white, white, black, white, black)) shouldBe white
        medianColor(intArrayOf(), fallback = black) shouldBe black
    }

    @Test
    fun `writes dark text on light surfaces and light text on dark ones`() {
        contrastingTextColor(argb(250, 250, 240)) shouldBe BLACK
        contrastingTextColor(argb(20, 30, 60)) shouldBe WHITE
    }

    @Test
    fun `keeps a distinct text colour only when it reads on the surface`() {
        val navy = argb(20, 30, 80)
        val gold = argb(240, 190, 40)
        val goldStrokes = IntArray(100) { if (it < 40) gold else navy }

        distinctTextColor(goldStrokes, navy) shouldBe gold
        distinctTextColor(IntArray(100) { if (it < 40) WHITE else navy }, navy) shouldBe null
        distinctTextColor(IntArray(100) { if (it < 40) argb(60, 70, 160) else navy }, navy) shouldBe null
        distinctTextColor(IntArray(5) { gold }, navy) shouldBe null
    }

    @Test
    fun `measures contrast as WCAG does`() {
        contrastRatio(WHITE, BLACK) shouldBe 21.0
        contrastRatio(WHITE, WHITE) shouldBe 1.0
    }
}
