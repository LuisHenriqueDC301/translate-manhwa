package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.repository.TranslationMemoryRepository

@Inject
class GetSeriesSummary(
    private val repository: TranslationMemoryRepository,
) {

    suspend fun await(mangaId: Long): SeriesSummary? = repository.getSummary(mangaId)

    fun subscribe(mangaId: Long): Flow<SeriesSummary?> = repository.getSummaryAsFlow(mangaId)
}
