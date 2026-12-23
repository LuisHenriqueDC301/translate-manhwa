package mihon.translation

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.network.NetworkHelper
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import kotlin.time.Duration.Companion.minutes

data class PageTranslationResult(
    val translations: Map<String, String>,
    val provider: TranslationProvider,
    /** The model that answered, which differs from the one asked when a refusal fell back. */
    val modelId: String,
    val usage: TokenUsage,
    /** Null when the price is unknown, and zero on Gemini's free tier. */
    val costUsd: Double?,
)

/** A failure to show the user as it is, already in words they can act on. */
class TranslationException(message: String) : Exception(message)

/** A translation service that takes one page per request. */
interface PageTranslator : AutoCloseable {

    /** Checks that the key works and can use [model], without paying for a request. */
    suspend fun checkKey(model: TranslationModel)

    suspend fun translatePage(
        request: PageTranslationRequest,
        model: TranslationModel,
        effort: TranslationEffort,
    ): PageTranslationResult
}

@Inject
class PageTranslatorFactory(
    private val networkHelper: NetworkHelper,
    private val apiKeyStore: ApiKeyStore,
) {
    /** A translator for [provider] on its saved key. */
    suspend fun create(provider: TranslationProvider): PageTranslator {
        val apiKey = apiKeyStore.get(provider)
            ?: throw TranslationException("Salve uma chave de API do ${provider.label} primeiro.")
        return when (provider) {
            TranslationProvider.Gemini -> GeminiTranslator(apiKey, translationClient())
            TranslationProvider.Claude -> ClaudeTranslator(apiKey)
        }
    }

    // Verbose logging writes request headers, which hold the key, to logcat. A page with thinking
    // can also take longer than the app's two-minute call limit.
    private fun translationClient(): OkHttpClient = networkHelper.client.newBuilder()
        .apply { networkInterceptors().removeAll { it is HttpLoggingInterceptor } }
        .readTimeout(5.minutes)
        .callTimeout(5.minutes)
        .build()
}
