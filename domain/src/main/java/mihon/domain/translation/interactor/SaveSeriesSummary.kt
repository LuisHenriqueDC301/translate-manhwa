package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.repository.TranslationMemoryRepository

@Inject
class SaveSeriesSummary(
    private val repository: TranslationMemoryRepository,
) {

    suspend fun await(summary: SeriesSummary) = repository.saveSummary(summary.copy(summary = summary.summary.trim()))
}
