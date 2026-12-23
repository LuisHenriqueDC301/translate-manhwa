package mihon.domain.translation.repository

import kotlinx.coroutines.flow.Flow
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.model.TranslatedPage
import mihon.domain.translation.model.TranslatedText

interface TranslationMemoryRepository {

    suspend fun savePage(mangaId: Long, position: PagePosition, texts: List<TranslatedText>)

    /** Up to [limit] translated pages read before [position], in reading order. */
    suspend fun getPagesBefore(mangaId: Long, position: PagePosition, limit: Int): List<TranslatedPage>

    suspend fun getChapter(mangaId: Long, chapterNumber: Double): List<TranslatedPage>

    suspend fun getGlossary(mangaId: Long): List<GlossaryEntry>

    fun getGlossaryAsFlow(mangaId: Long): Flow<List<GlossaryEntry>>

    /** Inserts [entry] when its id is 0, and updates the entry with its id otherwise. */
    suspend fun saveGlossaryEntry(entry: GlossaryEntry)

    suspend fun saveGlossaryEntries(entries: List<GlossaryEntry>)

    suspend fun deleteGlossaryEntry(id: Long)

    suspend fun getSummary(mangaId: Long): SeriesSummary?

    fun getSummaryAsFlow(mangaId: Long): Flow<SeriesSummary?>

    suspend fun saveSummary(summary: SeriesSummary)
}
