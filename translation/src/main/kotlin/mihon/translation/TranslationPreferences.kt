package mihon.translation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

@Inject
@SingleIn(AppScope::class)
class TranslationPreferences(preferenceStore: PreferenceStore) {

    val model: Preference<TranslationModel> = preferenceStore.getEnum(
        "translation_model",
        TranslationModel.Gemini35FlashLite,
    )

    val effort: Preference<TranslationEffort> = preferenceStore.getEnum("translation_effort", TranslationEffort.Low)
}
