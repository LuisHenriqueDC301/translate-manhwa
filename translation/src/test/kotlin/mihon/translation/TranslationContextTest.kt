package mihon.translation

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryKind
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.model.TranslatedPage
import mihon.domain.translation.model.TranslatedText
import org.junit.jupiter.api.Test

class TranslationContextTest {

    private fun page(chapter: Double, index: Int, vararg lines: Pair<String, String>) = TranslatedPage(
        position = PagePosition(chapter, index),
        texts = lines.mapIndexed { order, (source, translation) ->
            TranslatedText("r${order + 1}g1", order, source, "Korean", translation)
        },
    )

    private fun entry(id: Long, term: String, main: Boolean = false) = GlossaryEntry(
        id = id,
        mangaId = 1,
        sourceTerm = term,
        translation = "$term-pt",
        kind = GlossaryKind.Character,
        note = "note $id",
        origin = GlossaryOrigin.Automatic,
        locked = false,
        mainCharacter = main,
    )

    private val items = listOf(
        TranslationItem("r1g1", 0, TranslationItemKind.Dialogue, "김독자 씨, 어디 가요?", SourceLanguage.Korean),
    )

    @Test
    fun `keeps the last four pages in reading order`() {
        val pages = (1..6).map { page(3.0, it, "줄 $it" to "linha $it") }

        val context = contextPages(pages)

        context shouldHaveSize 4
        context.first() shouldStartWith "Chapter 3, page 4:"
        context.last() shouldBe "Chapter 3, page 7:\n줄 6 => linha 6"
    }

    @Test
    fun `drops older pages first to stay within the character limit`() {
        val long = "가".repeat(1_500)
        val pages = listOf(
            page(1.0, 0, long to "a"),
            page(1.0, 1, long to "b"),
            page(1.5, 0, long to "c"),
        )

        val context = contextPages(pages)

        context.map { it.substringBefore(":") } shouldContainExactly listOf("Chapter 1, page 2", "Chapter 1.5, page 1")
    }

    @Test
    fun `orders each page's lines by reading order`() {
        val shuffled = TranslatedPage(
            PagePosition(2.0, 0),
            listOf(
                TranslatedText("b", 1, "둘", "Korean", "dois"),
                TranslatedText("a", 0, "하나", "Korean", "um"),
            ),
        )

        contextPages(listOf(shuffled)).single() shouldBe "Chapter 2, page 1:\n하나 => um\n둘 => dois"
    }

    @Test
    fun `picks terms the page mentions, then main characters, up to 64`() {
        val mentioned = entry(1, "김독자")
        val main = entry(2, "유중혁", main = true)
        val unrelated = entry(3, "한수영")
        val manyMain = (10L..80L).map { entry(it, "인물$it", main = true) }

        val terms = relevantTerms(items, listOf(unrelated, main, mentioned) + manyMain)

        terms shouldHaveSize 64
        terms.take(2).map { it.source } shouldContainExactly listOf("김독자", "유중혁")
        terms.none { it.source == "한수영" } shouldBe true
        terms.first() shouldBe GlossaryTerm("김독자", "김독자-pt", "character", "note 1")
    }

    @Test
    fun `matches terms whatever their case`() {
        val englishItems = listOf(
            TranslationItem("r1g1", 0, TranslationItemKind.Dialogue, "THE SWORD SAINT IS HERE", SourceLanguage.English),
        )

        relevantTerms(englishItems, listOf(entry(1, "Sword Saint"))).map { it.source } shouldContainExactly
            listOf("Sword Saint")
    }

    @Test
    fun `fills the request with context, terms and summary`() {
        val request = buildContextualRequest(
            items = items,
            previousPages = listOf(page(1.0, 0, "안녕" to "Oi")),
            glossary = listOf(entry(1, "김독자")),
            summary = SeriesSummary(1, "Kim Dokja lê um romance.", 1.0),
        )

        request.context shouldContainExactly listOf("Chapter 1, page 1:\n안녕 => Oi")
        request.glossary.map { it.source } shouldContainExactly listOf("김독자")
        request.summary shouldBe "Kim Dokja lê um romance."

        buildContextualRequest(items, emptyList(), emptyList(), null).summary shouldBe ""
    }
}
