package mihon.translation

/** A page waiting for translation, placed by its chapter and index in the reading order. */
data class QueuedPage<T>(
    val chapterNumber: Double,
    val pageIndex: Int,
    val payload: T,
)

/**
 * The page to translate next: the first one from where the reader is onwards, so the page on screen
 * and the ones after it come first, and otherwise the nearest one before it.
 */
fun <T> nextInReadingOrder(
    pending: Collection<QueuedPage<T>>,
    currentChapter: Double,
    currentIndex: Int,
): QueuedPage<T>? {
    val readingOrder = compareBy<QueuedPage<T>>({ it.chapterNumber }, { it.pageIndex })
    val (ahead, behind) = pending.partition { page ->
        page.chapterNumber > currentChapter ||
            (page.chapterNumber == currentChapter && page.pageIndex >= currentIndex)
    }
    return ahead.minWithOrNull(readingOrder) ?: behind.maxWithOrNull(readingOrder)
}
