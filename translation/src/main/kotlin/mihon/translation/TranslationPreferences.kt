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
    fun seriesEnabled(
        mangaId: Long,
    ): Preference<Boolean> = preferenceStore.getBoolean("translate_series_$mangaId", false)
}
