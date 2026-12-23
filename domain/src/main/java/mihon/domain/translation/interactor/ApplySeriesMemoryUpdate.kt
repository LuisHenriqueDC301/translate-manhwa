package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.model.GlossarySuggestion
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.repository.TranslationMemoryRepository

/** Takes in what the model learned from a chapter: new glossary terms and the updated summary. */
@Inject
class ApplySeriesMemoryUpdate(
    private val repository: TranslationMemoryRepository,
) {

    /** Returns how many glossary entries were added or changed. */
    suspend fun await(
        mangaId: Long,
        suggestions: List<GlossarySuggestion>,
        summary: String,
        throughChapter: Double,
    ): Int {
        val existing = repository.getGlossary(mangaId)
        val merged = mergeGlossary(mangaId, existing, suggestions)
        repository.saveGlossaryEntries(merged)
        if (summary.isNotBlank()) {
            repository.saveSummary(SeriesSummary(mangaId, summary.trim(), throughChapter))
        }
        return merged.size
    }
}

/**
 * The glossary entries to save for [suggestions]: new terms, and new readings of automatic terms.
 * Entries the user locked or wrote are never changed, and a term matches whatever its case and
 * surrounding spaces.
 */
fun mergeGlossary(
    mangaId: Long,
    existing: List<GlossaryEntry>,
    suggestions: List<GlossarySuggestion>,
): List<GlossaryEntry> {
    val existingByTerm = existing.associateBy { it.sourceTerm.normalizedTerm() }
    return suggestions
        .filter { it.sourceTerm.isNotBlank() && it.translation.isNotBlank() }
        .distinctBy { it.sourceTerm.normalizedTerm() }
        .mapNotNull { suggestion ->
            val current = existingByTerm[suggestion.sourceTerm.normalizedTerm()]
            when {
                current == null -> GlossaryEntry(
                    id = 0,
                    mangaId = mangaId,
                    sourceTerm = suggestion.sourceTerm.trim(),
                    translation = suggestion.translation.trim(),
                    kind = suggestion.kind,
                    note = suggestion.note.trim(),
                    origin = GlossaryOrigin.Automatic,
                    locked = false,
                    mainCharacter = suggestion.mainCharacter,
                )
                current.locked || current.origin == GlossaryOrigin.User -> null
                else -> current.copy(
                    translation = suggestion.translation.trim(),
                    kind = suggestion.kind,
                    note = suggestion.note.trim(),
                    mainCharacter = suggestion.mainCharacter,
                )
            }
        }
}

private fun String.normalizedTerm() = trim().lowercase()
