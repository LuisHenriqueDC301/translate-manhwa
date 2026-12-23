package mihon.translation

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryKind
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.model.GlossarySuggestion
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.TranslatedPage
import mihon.domain.translation.model.TranslatedText
import org.junit.jupiter.api.Test

class SeriesMemoryUpdateTest {

    private val request = SeriesMemoryRequest(
        chapterNumber = 12.0,
        pages = listOf(
            TranslatedPage(
                PagePosition(12.0, 1),
                listOf(TranslatedText("r1g1", 0, "유중혁이다.", "Korean", "É o Yoo Joonghyuk.")),
            ),
        ),
        glossary = listOf(
            GlossaryEntry(1, 7, "김독자", "Kim Dokja", GlossaryKind.Character, "leitor", GlossaryOrigin.User, true, true),
        ),
        summary = "Kim Dokja entra no cenário.",
    )

    @Test
    fun `sends the chapter, glossary and summary`() {
        val data = Json.parseToJsonElement(buildSeriesMemoryPrompt(request).substringAfter("REQUEST=")).jsonObject

        data["chapter"]?.jsonPrimitive?.content shouldBe "12.0"
        data["summary"]?.jsonPrimitive?.content shouldBe "Kim Dokja entra no cenário."
        data["glossary"]!!.jsonArray.single().jsonObject["kind"]?.jsonPrimitive?.content shouldBe "character"
        val line = data["pages"]!!.jsonArray.single().jsonObject["lines"]!!.jsonArray.single().jsonObject
        line["source"]?.jsonPrimitive?.content shouldBe "유중혁이다."
        line["translation"]?.jsonPrimitive?.content shouldBe "É o Yoo Joonghyuk."
    }

    @Test
    fun `asks for a summary and terms with fixed fields`() {
        val schema = seriesMemorySchema()

        schema["required"] shouldBe JsonArray(listOf(JsonPrimitive("summary"), JsonPrimitive("terms")))
        val term = schema["properties"]!!.jsonObject["terms"]!!.jsonObject["items"]!!.jsonObject
        term["additionalProperties"] shouldBe JsonPrimitive(false)
        term["properties"]!!.jsonObject["kind"]!!.jsonObject["enum"] shouldBe
            JsonArray(listOf("character", "place", "technique", "other").map(::JsonPrimitive))
    }

    @Test
    fun `parses the summary and the suggested terms`() {
        val raw = """
            {"summary":" Kim Dokja encontra Yoo Joonghyuk. ","terms":[
              {"source":"유중혁","translation":"Yoo Joonghyuk","kind":"character","note":"regressor","main_character":true},
              {"source":"멸살법","translation":"Três Maneiras","kind":"something","note":"o romance","main_character":false}
            ]}
        """.trimIndent()

        val update = parseSeriesMemoryUpdate(raw)

        update.summary shouldBe "Kim Dokja encontra Yoo Joonghyuk."
        update.suggestions shouldContainExactly listOf(
            GlossarySuggestion("유중혁", "Yoo Joonghyuk", GlossaryKind.Character, "regressor", true),
            GlossarySuggestion("멸살법", "Três Maneiras", GlossaryKind.Other, "o romance", false),
        )
    }

    @Test
    fun `rejects updates that break the contract`() {
        listOf(
            "nope",
            """{"terms":[]}""",
            """{"summary":"x"}""",
            """{"summary":"x","terms":[1]}""",
            """{"summary":"x","terms":[{"source":"a","translation":"b","kind":"other","note":""}]}""",
        ).forEach { raw -> shouldThrow<TranslationContractException> { parseSeriesMemoryUpdate(raw) } }
    }

    @Test
    fun `asks once more when the first answer breaks the contract`() = runTest {
        val client = FakeClient(
            listOf(
                """{"summary":"x"}""",
                """{"summary":"Resumo","terms":[]}""",
            ),
        )

        val result = client.updateSeriesMemory(request, TranslationModel.GeminiHelium, TranslationEffort.Low)

        result.update.summary shouldBe "Resumo"
        result.costUsd shouldBe 0.0
        client.prompts.map { it.system } shouldContainExactly
            listOf(SERIES_MEMORY_SYSTEM_PROMPT, SERIES_MEMORY_SYSTEM_PROMPT)
    }

    @Test
    fun `refuses a chapter without text`() {
        shouldThrow<IllegalArgumentException> {
            SeriesMemoryRequest(1.0, listOf(TranslatedPage(PagePosition(1.0, 0), emptyList())), emptyList(), "")
        }
    }
}

/** Answers with [answers] in turn, and records the prompts it was sent. */
internal class FakeClient(private val answers: List<String>) : TranslationClient {

    override val provider = TranslationProvider.Gemini

    val prompts = mutableListOf<JsonPrompt>()

    override suspend fun checkKey(model: TranslationModel) = Unit

    override suspend fun generateJson(
        prompt: JsonPrompt,
        model: TranslationModel,
        effort: TranslationEffort,
    ): ModelAnswer {
        prompts += prompt
        return ModelAnswer(answers[prompts.size - 1], model.id, TokenUsage(10, 5, 0, 0))
    }

    override fun close() = Unit
}
