package mihon.translation

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SourceLanguageDetectionTest {

    @Test
    fun `detects Korean`() {
        detectSourceLanguage("어디 가는 거야?") shouldBe SourceLanguage.Korean
        detectSourceLanguage("뭐?") shouldBe null
        detectSourceLanguage("뭐야?!") shouldBe SourceLanguage.Korean
    }

    @Test
    fun `keeps English rather than discarding it as noise`() {
        detectSourceLanguage("WHERE ARE YOU GOING?") shouldBe SourceLanguage.English
        detectSourceLanguage("Huh... what?") shouldBe SourceLanguage.English
        detectSourceLanguage("OK") shouldBe SourceLanguage.English
    }

    @Test
    fun `reads Korean dialogue with English words as Korean`() {
        detectSourceLanguage("김 대리, 이 PDF 파일 봤어?") shouldBe SourceLanguage.Korean
    }

    @Test
    fun `ignores digits and punctuation`() {
        detectSourceLanguage("10,000원이야!") shouldBe SourceLanguage.Korean
        detectSourceLanguage("「진짜?」") shouldBe SourceLanguage.Korean
    }

    @Test
    fun `rejects OCR noise`() {
        detectSourceLanguage("") shouldBe null
        detectSourceLanguage("a") shouldBe null
        detectSourceLanguage("@_(07") shouldBe null
        detectSourceLanguage("123 456") shouldBe null
        detectSourceLanguage("#@%&a") shouldBe null
    }
}
