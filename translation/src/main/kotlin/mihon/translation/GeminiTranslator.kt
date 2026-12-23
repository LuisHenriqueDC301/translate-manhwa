package mihon.translation

import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val GEMINI_API = "https://generativelanguage.googleapis.com/v1beta"
private const val MAX_OUTPUT_TOKENS = 16_000

/**
 * Translates pages with the Gemini API over its REST interface. Google's Java SDK brings in the
 * desktop builds of Guava and Conscrypt, which clash with the Android ones Mihon ships.
 */
class GeminiTranslator(
    private val apiKey: String,
    private val client: OkHttpClient,
) : PageTranslator {

    override suspend fun checkKey(model: TranslationModel) {
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("$GEMINI_API/models/${model.id}")
                .header("x-goog-api-key", apiKey)
                .build()
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) throw geminiError(response.code, response.body.string())
            }
        }
    }

    override suspend fun translatePage(
        request: PageTranslationRequest,
        model: TranslationModel,
        effort: TranslationEffort,
    ): PageTranslationResult = withContext(Dispatchers.IO) {
        val body = buildGeminiRequest(request).toString()
        val answer = try {
            parseGeminiAnswer(generate(model, body), request.ids)
        } catch (e: TranslationContractException) {
            // A JSON answer that breaks the schema can pass on a second try, so it gets one
            parseGeminiAnswer(generate(model, body), request.ids)
        }
        PageTranslationResult(
            translations = answer.translations,
            provider = TranslationProvider.Gemini,
            modelId = model.id,
            usage = answer.usage,
            costUsd = 0.0,
        )
    }

    private suspend fun generate(model: TranslationModel, body: String): String {
        val request = Request.Builder()
            .url("$GEMINI_API/models/${model.id}:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(request).await().use { response ->
            val responseBody = response.body.string()
            if (!response.isSuccessful) throw geminiError(response.code, responseBody)
            responseBody
        }
    }

    // The client shares the app's connection pool, which outlives this translator
    override fun close() = Unit
}

data class GeminiAnswer(
    val translations: Map<String, String>,
    val usage: TokenUsage,
)

/** The generateContent body: the shared system prompt, the page and a JSON schema for the answer. */
fun buildGeminiRequest(request: PageTranslationRequest): JsonObject = buildJsonObject {
    putJsonObject("systemInstruction") {
        putJsonArray("parts") { addJsonObject { put("text", PAGE_TRANSLATION_SYSTEM_PROMPT) } }
    }
    putJsonArray("contents") {
        addJsonObject {
            put("role", "user")
            putJsonArray("parts") { addJsonObject { put("text", buildPagePrompt(request)) } }
        }
    }
    putJsonObject("generationConfig") {
        put("responseMimeType", "application/json")
        put("responseJsonSchema", translationResponseSchema(request.ids))
        put("maxOutputTokens", MAX_OUTPUT_TOKENS)
    }
}

/** Reads a generateContent response, failing with a message for the user when it holds no translation. */
fun parseGeminiAnswer(raw: String, ids: List<String>): GeminiAnswer {
    val response = try {
        Json.parseToJsonElement(raw).jsonObject
    } catch (e: SerializationException) {
        throw TranslationException("O Gemini mandou uma resposta ilegível: ${e.message}")
    } catch (e: IllegalArgumentException) {
        throw TranslationException("O Gemini mandou uma resposta ilegível: ${e.message}")
    }

    val blockReason = response["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull
    if (blockReason != null) {
        throw TranslationException("O Gemini recusou esta página ($blockReason).")
    }

    val candidate = response["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
        ?: throw TranslationException("O Gemini não mandou nenhuma resposta.")
    when (val finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull) {
        null, "STOP" -> Unit
        "MAX_TOKENS" -> throw TranslationException("A tradução passou de $MAX_OUTPUT_TOKENS tokens e foi cortada.")
        else -> throw TranslationException("O Gemini parou sem traduzir a página ($finishReason).")
    }

    val text = candidate["content"]?.jsonObject?.get("parts")?.jsonArray
        .orEmpty()
        .map { it.jsonObject }
        .filterNot { it["thought"]?.jsonPrimitive?.contentOrNull == "true" }
        .mapNotNull { it["text"]?.jsonPrimitive?.contentOrNull }
        .joinToString("")

    val usage = response["usageMetadata"]?.jsonObject
    fun count(field: String) = usage?.get(field)?.jsonPrimitive?.longOrNull ?: 0L
    val cachedTokens = count("cachedContentTokenCount")

    return GeminiAnswer(
        translations = parsePageResponse(text, ids),
        usage = TokenUsage(
            inputTokens = count("promptTokenCount") - cachedTokens,
            outputTokens = count("candidatesTokenCount") + count("thoughtsTokenCount"),
            cacheWriteTokens = 0,
            cacheReadTokens = cachedTokens,
        ),
    )
}

/** Turns a Gemini API error into what the user can do about it. */
fun geminiError(statusCode: Int, body: String): TranslationException {
    val error = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject }.getOrNull()
    val message = error?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
    val status = (error?.get("status") ?: error?.get("code"))
        ?.let { (it as? JsonPrimitive)?.contentOrNull }
        .orEmpty()

    val reason = when {
        statusCode == 429 && message.contains("day", ignoreCase = true) ->
            "a cota diária grátis do Gemini acabou. Ela volta à meia-noite no horário do Pacífico (5h em Brasília)"
        statusCode == 429 ->
            "o limite de pedidos por minuto do Gemini foi atingido. Espere um minuto e tente de novo"
        statusCode == 401 || message.contains("API key", ignoreCase = true) ->
            "a chave do Gemini é inválida ou expirou. Crie outra em aistudio.google.com > Get API key"
        statusCode == 403 ->
            "a chave do Gemini não tem acesso a este modelo"
        statusCode == 404 ->
            "este modelo do Gemini não existe ou não está disponível para a sua chave"
        else -> "a API do Gemini respondeu HTTP $statusCode"
    }
    val details = listOf(status, message).filter { it.isNotBlank() }.joinToString(": ")
    return TranslationException("Não deu para traduzir: $reason.${if (details.isNotEmpty()) " ($details)" else ""}")
}
