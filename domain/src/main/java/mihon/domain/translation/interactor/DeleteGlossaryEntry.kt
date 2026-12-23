package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.translation.repository.TranslationMemoryRepository

@Inject
class DeleteGlossaryEntry(
    private val repository: TranslationMemoryRepository,
) {

    suspend fun await(id: Long) = repository.deleteGlossaryEntry(id)
}
