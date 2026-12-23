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

/** Claude through the Anthropic SDK, on the user's own API key. */
class ClaudeClient(apiKey: String) : TranslationClient {

    override val provider = TranslationProvider.Claude

    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .build()

    /** Checks that the key works and can use [model], without paying for a request. */
    override suspend fun checkKey(model: TranslationModel) {
        withContext(Dispatchers.IO) {
            callApi { client.models().retrieve(model.id) }
        }
    }

    override suspend fun generateJson(
        prompt: JsonPrompt,
        model: TranslationModel,
        effort: TranslationEffort,
    ): ModelAnswer = withContext(Dispatchers.IO) {
        val params = buildParams(prompt, model, effort)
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
        ModelAnswer(text = text, modelId = response.model().asString(), usage = usage)
    }

    private fun buildParams(
        prompt: JsonPrompt,
        model: TranslationModel,
        effort: TranslationEffort,
    ): MessageCreateParams {
        val schema = BetaJsonOutputFormat.Schema.builder()
            .putAllAdditionalProperties(prompt.schema.toPlainMap().mapValues { JsonValue.from(it.value) })
            .build()
        val outputConfig = BetaOutputConfig.builder()
            .effort(effort.toSdk())
            .format(BetaJsonOutputFormat.builder().schema(schema).build())
            .build()
        val systemPrompt = BetaTextBlockParam.builder()
            .text(prompt.system)
            .cacheControl(BetaCacheControlEphemeral.builder().build())
            .build()

        return MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(MAX_TOKENS)
            .systemOfBetaTextBlockParams(listOf(systemPrompt))
            .outputConfig(outputConfig)
            .addUserMessage(prompt.user)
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
                throw TranslationException("O Claude recusou o pedido ($category). $explanation".trim())
            }
            BetaStopReason.SCHEMA_ENFORCEMENT_FAILED ->
                throw TranslationException("O Claude não conseguiu responder no formato esperado, duas vezes.")
            BetaStopReason.MAX_TOKENS ->
                throw TranslationException("A resposta passou de $MAX_TOKENS tokens e foi cortada.")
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
            val quota = if (e.statusCode() == 429) QuotaLimit.PerMinute else null
            throw TranslationException("Não deu certo: $reason. (${e.message})", quota)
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
