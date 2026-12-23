package mihon.data.translation

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryKind
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.model.TranslatedPage
import mihon.domain.translation.model.TranslatedText
import mihon.domain.translation.repository.TranslationMemoryRepository
import tachiyomi.data.Database
import tachiyomi.data.subscribeToList
import tachiyomi.data.subscribeToOneOrNull
import kotlin.time.Clock

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class TranslationMemoryRepositoryImpl(
    private val database: Database,
) : TranslationMemoryRepository {

    private val pageQueries get() = database.translation_page_textQueries
    private val glossaryQueries get() = database.translation_glossaryQueries
    private val summaryQueries get() = database.translation_summaryQueries

    override suspend fun savePage(mangaId: Long, position: PagePosition, texts: List<TranslatedText>) {
        val translatedAt = Clock.System.now().toEpochMilliseconds()
        database.transaction {
            pageQueries.deletePage(mangaId, position.chapterNumber, position.pageIndex.toLong())
            texts.forEach { text ->
                pageQueries.upsert(
                    mangaId = mangaId,
                    chapterNumber = position.chapterNumber,
                    pageIndex = position.pageIndex.toLong(),
                    itemId = text.itemId,
                    readingOrder = text.readingOrder.toLong(),
                    sourceText = text.sourceText,
                    sourceLanguage = text.sourceLanguage,
                    translation = text.translation,
                    translatedAt = translatedAt,
                )
            }
        }
    }

    override suspend fun getPagesBefore(mangaId: Long, position: PagePosition, limit: Int): List<TranslatedPage> {
        val positions = pageQueries.getPagesBefore(
            mangaId = mangaId,
            chapterNumber = position.chapterNumber,
            pageIndex = position.pageIndex.toLong(),
            limit = limit.toLong(),
        ) { chapterNumber, pageIndex -> PagePosition(chapterNumber, pageIndex.toInt()) }
            .awaitAsList()
        return positions.reversed().map { pagePosition ->
            val texts = pageQueries.getPage(
                mangaId,
                pagePosition.chapterNumber,
                pagePosition.pageIndex.toLong(),
            ) { _, _, _, itemId, readingOrder, sourceText, sourceLanguage, translation, _ ->
                TranslatedText(itemId, readingOrder.toInt(), sourceText, sourceLanguage, translation)
            }.awaitAsList()
            TranslatedPage(pagePosition, texts)
        }
    }

    override suspend fun getChapter(mangaId: Long, chapterNumber: Double): List<TranslatedPage> {
        return pageQueries.getChapter(mangaId, chapterNumber) {
                _,
                _,
                pageIndex,
                itemId,
                readingOrder,
                sourceText,
                sourceLanguage,
                translation,
                _,
            ->
            pageIndex.toInt() to TranslatedText(itemId, readingOrder.toInt(), sourceText, sourceLanguage, translation)
        }
            .awaitAsList()
            .groupBy({ it.first }, { it.second })
            .map { (pageIndex, texts) -> TranslatedPage(PagePosition(chapterNumber, pageIndex), texts) }
    }

    override suspend fun getGlossary(mangaId: Long): List<GlossaryEntry> {
        return glossaryQueries.getByMangaId(mangaId, ::glossaryEntryMapper).awaitAsList()
    }

    override fun getGlossaryAsFlow(mangaId: Long): Flow<List<GlossaryEntry>> {
        return glossaryQueries.getByMangaId(mangaId, ::glossaryEntryMapper).subscribeToList()
    }

    override suspend fun saveGlossaryEntry(entry: GlossaryEntry) {
        if (entry.id == 0L) {
            upsertGlossaryEntry(entry)
        } else {
            glossaryQueries.update(
                id = entry.id,
                sourceTerm = entry.sourceTerm,
                translation = entry.translation,
                kind = entry.kind.name,
                note = entry.note,
                origin = entry.origin.name,
                locked = entry.locked,
                mainCharacter = entry.mainCharacter,
            )
        }
    }

    override suspend fun saveGlossaryEntries(entries: List<GlossaryEntry>) {
        database.transaction {
            entries.forEach { saveGlossaryEntry(it) }
        }
    }

    private suspend fun upsertGlossaryEntry(entry: GlossaryEntry) {
        glossaryQueries.upsert(
            mangaId = entry.mangaId,
            sourceTerm = entry.sourceTerm,
            translation = entry.translation,
            kind = entry.kind.name,
            note = entry.note,
            origin = entry.origin.name,
            locked = entry.locked,
            mainCharacter = entry.mainCharacter,
        )
    }

    override suspend fun deleteGlossaryEntry(id: Long) {
        glossaryQueries.delete(id)
    }

    override suspend fun getSummary(mangaId: Long): SeriesSummary? {
        return summaryQueries.getByMangaId(mangaId, ::seriesSummaryMapper).awaitAsOneOrNull()
    }

    override fun getSummaryAsFlow(mangaId: Long): Flow<SeriesSummary?> {
        return summaryQueries.getByMangaId(mangaId, ::seriesSummaryMapper).subscribeToOneOrNull()
    }

    override suspend fun saveSummary(summary: SeriesSummary) {
        summaryQueries.upsert(summary.mangaId, summary.summary, summary.throughChapter)
    }
}

private fun glossaryEntryMapper(
    id: Long,
    mangaId: Long,
    sourceTerm: String,
    translation: String,
    kind: String,
    note: String,
    origin: String,
    locked: Boolean,
    mainCharacter: Boolean,
) = GlossaryEntry(
    id = id,
    mangaId = mangaId,
    sourceTerm = sourceTerm,
    translation = translation,
    kind = GlossaryKind.entries.firstOrNull { it.name == kind } ?: GlossaryKind.Other,
    note = note,
    origin = GlossaryOrigin.entries.firstOrNull { it.name == origin } ?: GlossaryOrigin.Automatic,
    locked = locked,
    mainCharacter = mainCharacter,
)

private fun seriesSummaryMapper(mangaId: Long, summary: String, throughChapter: Double?) =
    SeriesSummary(mangaId, summary, throughChapter)
