package mihon.translation

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ScanCreditsTest {

    private fun page(vararg texts: String) = texts.mapIndexed { index, text ->
        TranslationItem("r${index + 1}g1", index, TranslationItemKind.Dialogue, text, SourceLanguage.English)
    }

    @Test
    fun `skips a credits page with a link and a credit word anywhere`() {
        val credits = page("TL: Ryu  PR: Kai", "Join our discord.gg/asura for early chapters!")

        isScanCreditPage(credits, isChapterEdge = false) shouldBe true
    }

    @Test
    fun `skips a recruitment page with three credit words`() {
        val recruiting = page("WE ARE RECRUITING", "Translators, proofreaders and cleaners wanted", "Typesetter needed")

        isScanCreditPage(recruiting, isChapterEdge = false) shouldBe true
    }

    @Test
    fun `needs less on a chapter's first and last pages`() {
        isScanCreditPage(page("Read on our website"), isChapterEdge = true) shouldBe true
        isScanCreditPage(page("asurascans.com"), isChapterEdge = true) shouldBe true
        isScanCreditPage(page("Read on our website"), isChapterEdge = false) shouldBe false
        isScanCreditPage(page("asurascans.com"), isChapterEdge = false) shouldBe false
    }

    @Test
    fun `keeps story dialogue that happens to name these things`() {
        listOf(
            page("Did you see the message on Discord?", "Yeah, he wants to meet tonight."),
            page("I'm a translator at the embassy.", "Then read this letter for me."),
            page("The credits rolled and nobody moved.", "That movie was terrifying."),
            page("Don't scan the barcode yet!"),
            page("디스코드에서 연락했어?", "응, 오늘 밤에 보재."),
        ).forEach { story ->
            isScanCreditPage(story, isChapterEdge = false) shouldBe false
        }
        isScanCreditPage(page("Did you see the message on Discord?"), isChapterEdge = true) shouldBe false
    }

    @Test
    fun `doesn't take an email-like mention in dialogue for a link on its own`() {
        isScanCreditPage(page("Text me at @midnight if he shows up."), isChapterEdge = false) shouldBe false
        isScanCreditPage(page("Text me at @midnight if he shows up."), isChapterEdge = true) shouldBe true
    }

    @Test
    fun `takes credit pages in Korean`() {
        isScanCreditPage(page("번역: 하늘", "식자: 별", "디스코드 후원 모집 중"), isChapterEdge = false) shouldBe true
    }

    @Test
    fun `drops the items that name an ignored term`() {
        val items = page("ASURA SCANS", "Where are you going?", "asura scans presents")

        withoutIgnoredTerms(items, listOf(" Asura ", "")).map { it.sourceText } shouldContainExactly
            listOf("Where are you going?")
        withoutIgnoredTerms(items, emptyList()) shouldBe items
    }

    @Test
    fun `finds nothing to skip on an empty page`() {
        isScanCreditPage(emptyList(), isChapterEdge = true) shouldBe false
    }
}
