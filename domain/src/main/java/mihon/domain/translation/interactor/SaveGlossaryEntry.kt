package mihon.domain.translation.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.repository.TranslationMemoryRepository

/** Saves an entry the user added or edited, which automatic updates then leave alone. */
@Inject
class SaveGlossaryEntry(
    private val repository: TranslationMemoryRepository,
) {

    suspend fun await(entry: GlossaryEntry) {
        repository.saveGlossaryEntry(
            entry.copy(
                sourceTerm = entry.sourceTerm.trim(),
                translation = entry.translation.trim(),
                note = entry.note.trim(),
                origin = GlossaryOrigin.User,
            ),
        )
    }
}
