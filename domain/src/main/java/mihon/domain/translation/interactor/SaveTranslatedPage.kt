package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.TranslatedText
import mihon.domain.translation.repository.TranslationMemoryRepository

/** Keeps a translated page, replacing what was kept for the same page before. */
@Inject
class SaveTranslatedPage(
    private val repository: TranslationMemoryRepository,
) {

    suspend fun await(mangaId: Long, position: PagePosition, texts: List<TranslatedText>) {
        repository.savePage(mangaId, position, texts)
    }
}
