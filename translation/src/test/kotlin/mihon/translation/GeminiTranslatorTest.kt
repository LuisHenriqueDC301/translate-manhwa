package mihon.translation

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test

class GeminiTranslatorTest {

    private val request = PageTranslationRequest(
        items = listOf(
            TranslationItem("r1g1", 0, TranslationItemKind.Dialogue, "어디 가?", SourceLanguage.Korean),
            TranslationItem("r2g1", 1, TranslationItemKind.FreeText, "BOOM", SourceLanguage.English),
        ),
    )
    private val ids = request.ids

    private fun response(text: String, finishReason: String = "STOP") = """
        {
          "candidates": [{
            "content": {"role": "model", "parts": [{"text": ${JsonPrimitive(text)}}]},
            "finishReason": "$finishReason"
          }],
          "usageMetadata": {
            "promptTokenCount": 900,
            "cachedContentTokenCount": 300,
            "candidatesTokenCount": 40,
            "thoughtsTokenCount": 120,
            "totalTokenCount": 1060
          }
        }
    """.trimIndent()

    @Test
    fun `sends the system prompt, the page and the answer schema`() {
        val body = buildGeminiRequest(request)

        body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray.single().jsonObject["text"]?.jsonPrimitive
            ?.content shouldBe PAGE_TRANSLATION_SYSTEM_PROMPT
        val content = body["contents"]!!.jsonArray.single().jsonObject
        content["role"]?.jsonPrimitive?.content shouldBe "user"
        content["parts"]!!.jsonArray.single().jsonObject["text"]?.jsonPrimitive?.content shouldBe
            buildPagePrompt(request)
        val config = body["generationConfig"]!!.jsonObject
        config["responseMimeType"]?.jsonPrimitive?.content shouldBe "application/json"
        config["responseJsonSchema"] shouldBe translationResponseSchema(ids)
    }

    @Test
    fun `reads the translations and counts thinking as output`() {
        val answer = parseGeminiAnswer(
            response("""{"translations":{"r1g1":"Aonde você vai?","r2g1":"BUM"}}"""),
            ids,
        )

        answer.translations shouldBe mapOf("r1g1" to "Aonde você vai?", "r2g1" to "BUM")
        answer.usage shouldBe TokenUsage(
            inputTokens = 600,
            outputTokens = 160,
            cacheWriteTokens = 0,
            cacheReadTokens = 300,
        )
    }

    @Test
    fun `skips thought parts`() {
        val raw = """
            {"candidates":[{"content":{"parts":[
              {"text":"thinking about it","thought":true},
              {"text":"{\"translations\":{\"r1g1\":\"Oi\",\"r2g1\":\"BUM\"}}"}
            ]},"finishReason":"STOP"}]}
        """.trimIndent()

        parseGeminiAnswer(raw, ids).translations shouldBe mapOf("r1g1" to "Oi", "r2g1" to "BUM")
    }

    @Test
    fun `rejects answers with missing or extra ids`() {
        shouldThrow<TranslationContractException> {
            parseGeminiAnswer(response("""{"translations":{"r1g1":"Oi"}}"""), ids)
        }
        shouldThrow<TranslationContractException> {
            parseGeminiAnswer(response("""{"translations":{"r1g1":"Oi","r2g1":"BUM","r3g1":"?"}}"""), ids)
        }
    }

    @Test
    fun `explains cut-off, blocked and empty answers`() {
        shouldThrow<TranslationException> {
            parseGeminiAnswer(response("{", finishReason = "MAX_TOKENS"), ids)
        }.message shouldContain "cortada"
        shouldThrow<TranslationException> {
            parseGeminiAnswer(response("", finishReason = "SAFETY"), ids)
        }.message shouldContain "SAFETY"
        shouldThrow<TranslationException> {
            parseGeminiAnswer("""{"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"}}""", ids)
        }.message shouldContain "PROHIBITED_CONTENT"
        shouldThrow<TranslationException> { parseGeminiAnswer("""{"candidates":[]}""", ids) }
        shouldThrow<TranslationException> { parseGeminiAnswer("not json", ids) }
    }

    @Test
    fun `tells the daily quota from the per-minute limit`() {
        val daily = geminiError(
            429,
            """{"error":{"code":429,"message":"Quota exceeded for requests per day.","status":"RESOURCE_EXHAUSTED"}}""",
        )
        daily.message shouldContain "cota diária"
        daily.message shouldContain "RESOURCE_EXHAUSTED"

        val perMinute = geminiError(429, """{"error":{"code":"rate_limit_exceeded","message":"Slow down."}}""")
        perMinute.message shouldContain "por minuto"
    }

    @Test
    fun `explains a bad key and other errors`() {
        geminiError(401, """{"error":{"code":"authentication","message":"The API key is invalid."}}""")
            .message shouldContain "aistudio.google.com"
        geminiError(400, """{"error":{"code":400,"message":"API key not valid.","status":"INVALID_ARGUMENT"}}""")
            .message shouldContain "chave do Gemini é inválida"
        geminiError(503, "<html>down</html>").message shouldContain "HTTP 503"
    }
}
