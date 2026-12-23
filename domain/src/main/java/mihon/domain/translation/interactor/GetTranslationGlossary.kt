package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.repository.TranslationMemoryRepository

@Inject
class GetTranslationGlossary(
    private val repository: TranslationMemoryRepository,
) {

    suspend fun await(mangaId: Long): List<GlossaryEntry> = repository.getGlossary(mangaId)

    fun subscribe(mangaId: Long): Flow<List<GlossaryEntry>> = repository.getGlossaryAsFlow(mangaId)
}
