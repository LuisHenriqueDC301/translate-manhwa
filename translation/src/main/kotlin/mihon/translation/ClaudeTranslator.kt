package mihon.translation

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_TOKENS = 16_000L

/** Translates pages with Claude, on the user's own API key. */
class ClaudeTranslator(apiKey: String) : PageTranslator {

    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .build()

    /** Checks that the key works and can use [model], without paying for a request. */
    override suspend fun checkKey(model: TranslationModel) {
        withContext(Dispatchers.IO) {
            callApi { client.models().retrieve(model.id) }
        }
    }

    override suspend fun translatePage(
        request: PageTranslationRequest,
        model: TranslationModel,
        effort: TranslationEffort,
    ): PageTranslationResult = withContext(Dispatchers.IO) {
        val params = buildParams(request, model, effort)
        var response = callApi { client.beta().messages().create(params) }
        // A schema check that fails can pass on a second try, so it gets one
        if (response.stopReason().orElse(null) == BetaStopReason.SCHEMA_ENFORCEMENT_FAILED) {
            response = callApi { client.beta().messages().create(params) }
        }

        checkStopReason(response)
        val text = response.content()
            .mapNotNull { block -> block.text().orElse(null)?.text() }
            .joinToString("")

        val usage = response.usage().let {
            TokenUsage(
                inputTokens = it.inputTokens(),
                outputTokens = it.outputTokens(),
                cacheWriteTokens = it.cacheCreationInputTokens().orElse(0L),
                cacheReadTokens = it.cacheReadInputTokens().orElse(0L),
            )
        }
        val modelId = response.model().asString()
        PageTranslationResult(
            translations = parsePageResponse(text, request.ids),
            provider = TranslationProvider.Claude,
            modelId = modelId,
            usage = usage,
            costUsd = estimateCost(modelId, usage),
        )
    }

    private fun buildParams(
        request: PageTranslationRequest,
        model: TranslationModel,
        effort: TranslationEffort,
    ): MessageCreateParams {
        val schema = BetaJsonOutputFormat.Schema.builder()
            .putAllAdditionalProperties(
                translationResponseSchema(request.ids).toPlainMap().mapValues { JsonValue.from(it.value) },
            )
            .build()
        val outputConfig = BetaOutputConfig.builder()
            .effort(effort.toSdk())
            .format(BetaJsonOutputFormat.builder().schema(schema).build())
            .build()
        val systemPrompt = BetaTextBlockParam.builder()
            .text(PAGE_TRANSLATION_SYSTEM_PROMPT)
            .cacheControl(BetaCacheControlEphemeral.builder().build())
            .build()

        return MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(MAX_TOKENS)
            .systemOfBetaTextBlockParams(listOf(systemPrompt))
            .outputConfig(outputConfig)
            .addUserMessage(buildPagePrompt(request))
            .apply {
                if (model.hasServerSideFallback) {
                    addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                    fallbacksDefault()
                }
            }
            .build()
    }

    private fun checkStopReason(response: BetaMessage) {
        when (response.stopReason().orElse(null)) {
            BetaStopReason.REFUSAL -> {
                val details = response.stopDetails().orElse(null)
                val category = details?.category()?.orElse(null)?.toString() ?: "unknown"
                val explanation = details?.explanation()?.orElse(null).orEmpty()
                throw TranslationException("Claude declined to translate this page ($category). $explanation".trim())
            }
            BetaStopReason.SCHEMA_ENFORCEMENT_FAILED ->
                throw TranslationException("Claude couldn't answer in the expected format, twice")
            BetaStopReason.MAX_TOKENS ->
                throw TranslationException("The translation ran past $MAX_TOKENS tokens and was cut off")
            else -> Unit
        }
    }

    private inline fun <T> callApi(call: () -> T): T {
        return try {
            call()
        } catch (e: AnthropicServiceException) {
            val reason = when (e.statusCode()) {
                401 -> "a chave da Anthropic é inválida ou foi revogada"
                402, 403 -> "a conta da Anthropic não tem créditos ou acesso a este modelo"
                429 -> "o limite de pedidos da Anthropic foi atingido; tente de novo em instantes"
                else -> "a API da Anthropic respondeu HTTP ${e.statusCode()}"
            }
            throw TranslationException("Não deu para traduzir: $reason. (${e.message})")
        }
    }

    override fun close() {
        client.close()
    }
}

private fun TranslationEffort.toSdk(): BetaOutputConfig.Effort = when (this) {
    TranslationEffort.Low -> BetaOutputConfig.Effort.LOW
    TranslationEffort.Medium -> BetaOutputConfig.Effort.MEDIUM
    TranslationEffort.High -> BetaOutputConfig.Effort.HIGH
}
