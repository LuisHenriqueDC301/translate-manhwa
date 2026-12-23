package mihon.translation

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class PageCacheAndQueueTest {

    private val key = PageCacheKey(
        mangaId = 1,
        chapterNumber = 2.0,
        pageIndex = 3,
        imageSha256 = sha256("image".toByteArray()),
        modelId = "gemini-3.5-flash-lite",
    )

    @Test
    fun `names the same page the same way`() {
        key.fileName shouldBe key.copy().fileName
        key.fileName.length shouldBe 64
    }

    @Test
    fun `names a page differently when anything that made it changes`() {
        listOf(
            key.copy(mangaId = 9),
            key.copy(chapterNumber = 2.5),
            key.copy(pageIndex = 4),
            key.copy(imageSha256 = sha256("other image".toByteArray())),
            key.copy(modelId = "claude-opus-5-6"),
            key.copy(ignoredTerms = setOf("Asura")),
            key.copy(promptRevision = "older prompt"),
        ).forEach { changed -> changed.fileName shouldNotBe key.fileName }
    }

    @Test
    fun `ignores the case, spaces and order of ignored terms`() {
        key.copy(ignoredTerms = setOf("Asura", " reaper ")).fileName shouldBe
            key.copy(ignoredTerms = setOf("REAPER", "asura")).fileName
    }

    @Test
    fun `follows the prompt in use`() {
        key.promptRevision shouldBe sha256(PAGE_TRANSLATION_SYSTEM_PROMPT.toByteArray())
    }

    private fun queued(chapter: Double, index: Int) = QueuedPage(chapter, index, "$chapter:$index")

    @Test
    fun `translates from the page on screen onwards first`() {
        val pending = listOf(queued(1.0, 9), queued(2.0, 0), queued(1.0, 3), queued(1.0, 5))

        nextInReadingOrder(pending, currentChapter = 1.0, currentIndex = 4)?.payload shouldBe "1.0:5"
        nextInReadingOrder(pending, currentChapter = 1.0, currentIndex = 5)?.payload shouldBe "1.0:5"
        nextInReadingOrder(pending, currentChapter = 1.5, currentIndex = 0)?.payload shouldBe "2.0:0"
    }

    @Test
    fun `goes back to the nearest earlier page once nothing is ahead`() {
        val pending = listOf(queued(1.0, 1), queued(1.0, 6), queued(0.5, 20))

        nextInReadingOrder(pending, currentChapter = 1.0, currentIndex = 8)?.payload shouldBe "1.0:6"
        nextInReadingOrder(emptyList<QueuedPage<String>>(), 1.0, 0) shouldBe null
    }
}
