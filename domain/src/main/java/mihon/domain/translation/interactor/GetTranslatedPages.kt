package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.TranslatedPage
import mihon.domain.translation.repository.TranslationMemoryRepository

@Inject
class GetTranslatedPages(
    private val repository: TranslationMemoryRepository,
) {

    /** Up to [limit] pages read before [position], in reading order, as context for translating it. */
    suspend fun before(mangaId: Long, position: PagePosition, limit: Int): List<TranslatedPage> {
        return repository.getPagesBefore(mangaId, position, limit)
    }

    suspend fun chapter(mangaId: Long, chapterNumber: Double): List<TranslatedPage> {
        return repository.getChapter(mangaId, chapterNumber)
    }
}
