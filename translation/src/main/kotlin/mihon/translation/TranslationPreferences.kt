package mihon.translation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

@Inject
@SingleIn(AppScope::class)
class TranslationPreferences(private val preferenceStore: PreferenceStore) {

    val model: Preference<TranslationModel> = preferenceStore.getEnum(
        "translation_model",
        TranslationModel.Gemini35FlashLite,
    )

    val effort: Preference<TranslationEffort> = preferenceStore.getEnum("translation_effort", TranslationEffort.Low)

    /** Whether the reader translates the pages of a series, which each series turns on by itself. */
    fun seriesEnabled(mangaId: Long): Preference<Boolean> {
        return preferenceStore.getBoolean("translate_series_$mangaId", false)
    }

    /** Words whose text is never translated in a series, such as the name of the group that scans it. */
    fun ignoredTerms(mangaId: Long): Preference<Set<String>> {
        return preferenceStore.getStringSet("translation_ignored_terms_$mangaId", emptySet())
    }
}
