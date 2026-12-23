package mihon.translation

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import kotlin.time.Duration.Companion.minutes

enum class QuotaLimit {
    PerMinute,
    Daily,
}

/** A failure to show the user as it is, already in words they can act on. */
class TranslationException(
    message: String,
    /** The provider's limit that ran out, when that's why the request failed. */
    val quota: QuotaLimit? = null,
) : Exception(message)

/** A request whose answer is JSON that matches [schema]. */
data class JsonPrompt(
    val system: String,
    val user: String,
    val schema: JsonObject,
)

data class ModelAnswer(
    val text: String,
    /** The model that answered, which differs from the one asked when a refusal fell back. */
    val modelId: String,
    val usage: TokenUsage,
)

/** A model provider that answers in JSON, on the user's key. */
interface TranslationClient : AutoCloseable {

    val provider: TranslationProvider

    /** Checks that the key works and can use [model], without paying for a request. */
    suspend fun checkKey(model: TranslationModel)

    suspend fun generateJson(prompt: JsonPrompt, model: TranslationModel, effort: TranslationEffort): ModelAnswer
}

@Inject
class TranslationClientFactory(
    private val networkHelper: NetworkHelper,
    private val apiKeyStore: ApiKeyStore,
) {
    /** A client for [provider] on its saved key. */
    suspend fun create(provider: TranslationProvider): TranslationClient {
        val apiKey = apiKeyStore.get(provider)
            ?: throw TranslationException("Salve uma chave de API do ${provider.label} primeiro.")
        return when (provider) {
            TranslationProvider.Gemini -> GeminiClient(apiKey, httpClient())
            TranslationProvider.Claude -> ClaudeClient(apiKey)
        }
    }

    // Verbose logging writes request headers, which hold the key, to logcat. A page with thinking
    // can also take longer than the app's two-minute call limit.
    private fun httpClient(): OkHttpClient = networkHelper.client.newBuilder()
        .apply { networkInterceptors().removeAll { it is HttpLoggingInterceptor } }
        .readTimeout(5.minutes)
        .callTimeout(5.minutes)
        .build()
}
