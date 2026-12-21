package mihon.translation

import io.kotest.matchers.collections.shouldContainExactly
import org.junit.jupiter.api.Test

class RecognizedLineMergingTest {

    private fun line(text: String, left: Float, top: Float) =
        TextLine(BoundingBox(left, top, left + 200f, top + 30f), text, confidence = 0.9f)

    @Test
    fun `prefers the Korean read of Hangul and the Latin read of English`() {
        val koreanHangul = line("안녕하세요", 0f, 0f)
        val latinGarbage = line("OFL6t", 2f, 1f)
        val koreanOfEnglish = line("HELL0 THERE", 0f, 100f)
        val latinEnglish = line("HELLO THERE", 1f, 101f)

        mergeRecognizedLines(
            koreanLines = listOf(koreanHangul, koreanOfEnglish),
            latinLines = listOf(latinGarbage, latinEnglish),
        ) shouldContainExactly listOf(koreanHangul, latinEnglish)
    }

    @Test
    fun `keeps lines only one model found, but not Latin guesses over Hangul`() {
        val koreanOnly = line("어디 가?", 0f, 0f)
        val latinOnly = line("SIGN", 500f, 500f)
        val latinOverHangul = TextLine(BoundingBox(10f, 5f, 90f, 25f), "Ol", confidence = 0.3f)

        mergeRecognizedLines(
            koreanLines = listOf(koreanOnly),
            latinLines = listOf(latinOnly, latinOverHangul),
        ) shouldContainExactly listOf(koreanOnly, latinOnly)
    }
}
