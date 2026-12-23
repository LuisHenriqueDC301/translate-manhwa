package mihon.translation

enum class TranslationProvider(val label: String) {
    /** Google's Gemini API, whose free tier needs only a key from Google AI Studio. */
    Gemini("Gemini"),

    /** Anthropic's Claude API, paid for with the user's credits. */
    Claude("Claude"),
}

/**
 * The models each provider offers, its default first. Gemini's default is Flash-Lite because its free
 * tier allows far more requests a day than the larger models', which a chapter quickly uses up.
 */
enum class TranslationModel(
    val id: String,
    val label: String,
    val provider: TranslationProvider,
    /** Whether the API can retry a refused request on another model by itself. */
    val hasServerSideFallback: Boolean = false,
) {
    Gemini35FlashLite("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", TranslationProvider.Gemini),
    Gemini38Flash("gemini-3.8-flash", "Gemini 3.8 Flash", TranslationProvider.Gemini),
    Gemini4Hydrogen("gemini-4-hydrogen", "Gemini 4 Hydrogen", TranslationProvider.Gemini),
    GeminiHelium("gemini-helium", "Gemini Helium", TranslationProvider.Gemini),
    Opus("claude-opus-5-6", "Claude Opus 5.6", TranslationProvider.Claude, hasServerSideFallback = true),
    Sonnet("claude-sonnet-5-6", "Claude Sonnet 5.6", TranslationProvider.Claude, hasServerSideFallback = true),
    Haiku("claude-haiku-5-5", "Claude Haiku 5.5", TranslationProvider.Claude),
}

enum class TranslationEffort {
    Low,
    Medium,
    High,
}

/** US dollars per million tokens. */
data class ModelPrice(
    val input: Double,
    val output: Double,
    val cacheRead: Double,
) {
    // Cache writes with the default five-minute lifetime cost a quarter more than plain input
    val cacheWrite: Double get() = input * 1.25
}

// Prices of the models the requests name, and of the ones server-side fallback can answer from
private val MODEL_PRICES = mapOf(
    "claude-opus-5-6" to ModelPrice(input = 4.0, output = 20.0, cacheRead = 0.20),
    "claude-sonnet-5-6" to ModelPrice(input = 2.0, output = 10.0, cacheRead = 0.10),
    "claude-haiku-5-5" to ModelPrice(input = 0.10, output = 0.50, cacheRead = 0.01),
    "claude-opus-5-5" to ModelPrice(input = 4.0, output = 20.0, cacheRead = 0.20),
    "claude-opus-5" to ModelPrice(input = 5.0, output = 25.0, cacheRead = 0.50),
    "claude-opus-4-8" to ModelPrice(input = 5.0, output = 25.0, cacheRead = 0.50),
    "claude-sonnet-5-5" to ModelPrice(input = 2.0, output = 10.0, cacheRead = 0.10),
    "claude-sonnet-5" to ModelPrice(input = 2.0, output = 10.0, cacheRead = 0.20),
)

data class TokenUsage(
    val inputTokens: Long,
    val outputTokens: Long,
    val cacheWriteTokens: Long,
    val cacheReadTokens: Long,
)

/** The cost of [usage] on [modelId] in US dollars, or null for a model without a known price. */
fun estimateCost(modelId: String, usage: TokenUsage): Double? {
    val price = MODEL_PRICES[modelId] ?: return null
    val perToken = 1_000_000.0
    return usage.inputTokens * price.input / perToken +
        usage.cacheWriteTokens * price.cacheWrite / perToken +
        usage.cacheReadTokens * price.cacheRead / perToken +
        usage.outputTokens * price.output / perToken
}
