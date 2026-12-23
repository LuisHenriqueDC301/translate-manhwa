package mihon.translation

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.time.Duration

class PageTranslationTest {

    private val box = BoundingBox(0f, 0f, 100f, 50f)

    private fun group(text: String, language: SourceLanguage?) =
        TextGroup(box = box, lines = emptyList(), text = text, language = language)

    private fun region(kind: RegionKind, vararg groups: TextGroup, isTitle: Boolean = false) =
        AnalyzedRegion(DetectedRegion(box, kind, 0.9f), groups.toList(), isTitle)

    private fun item(id: String, order: Int, text: String = "안녕", language: SourceLanguage = SourceLanguage.Korean) =
        TranslationItem(id, order, TranslationItemKind.Dialogue, text, language)

    @Test
    fun `makes items of readable groups, numbered like the test screen`() {
        val analysis = PageAnalysis(
            width = 800,
            height = 1200,
            regions = listOf(
                region(RegionKind.FreeText, group("THREE DAYS LATER", SourceLanguage.English)),
                region(RegionKind.Bubble, group("제목", SourceLanguage.Korean), isTitle = true),
                region(
                    RegionKind.Bubble,
                    group("@#", null),
                    group("어디 가?", SourceLanguage.Korean),
                ),
            ),
            ocrAvailable = true,
            timings = PageTimings(Duration.ZERO, Duration.ZERO, Duration.ZERO),
        )

        translationItems(analysis) shouldContainExactly listOf(
            TranslationItem("r1g1", 0, TranslationItemKind.FreeText, "THREE DAYS LATER", SourceLanguage.English),
            TranslationItem("r3g2", 1, TranslationItemKind.Dialogue, "어디 가?", SourceLanguage.Korean),
        )
    }

    @Test
    fun `puts the page, context and glossary into the prompt as JSON`() {
        val request = PageTranslationRequest(
            items = listOf(item("r1g1", 0, "김 대리, 어디 가?"), item("r2g1", 1, "HELLO", SourceLanguage.English)),
            context = listOf("Previous page: 김 대리 is late."),
            glossary = listOf(GlossaryTerm("김 대리", "Assistente Kim")),
        )

        val prompt = buildPagePrompt(request)

        prompt shouldStartWith "Page translation protocol page-translation-v2.\nREQUEST="
        val data = Json.parseToJsonElement(prompt.substringAfter("REQUEST=")).jsonObject
        data["target_language"]?.jsonPrimitive?.content shouldBe "Brazilian Portuguese"
        data["context"] shouldBe JsonArray(listOf(JsonPrimitive("Previous page: 김 대리 is late.")))
        data["glossary"]!!.jsonArray.single().jsonObject["target"]?.jsonPrimitive?.content shouldBe "Assistente Kim"
        val items = data["items"]!!.jsonArray.map { it.jsonObject }
        items.map { it["id"]?.jsonPrimitive?.content } shouldContainExactly listOf("r1g1", "r2g1")
        items[0]["source"]?.jsonPrimitive?.content shouldBe "김 대리, 어디 가?"
        items[0]["kind"]?.jsonPrimitive?.content shouldBe "dialogue"
        items[1]["source_language"]?.jsonPrimitive?.content shouldBe "English"
        items[1]["reading_order"]?.jsonPrimitive?.content shouldBe "1"
    }

    @Test
    fun `leaves context and glossary empty when there are none`() {
        val prompt = buildPagePrompt(PageTranslationRequest(items = listOf(item("r1g1", 0))))
        val data = Json.parseToJsonElement(prompt.substringAfter("REQUEST=")).jsonObject

        data["context"] shouldBe JsonArray(emptyList())
        data["glossary"] shouldBe JsonArray(emptyList())
    }

    @Test
    fun `rejects requests the protocol can't carry`() {
        shouldThrow<IllegalArgumentException> { PageTranslationRequest(items = emptyList()) }
        shouldThrow<IllegalArgumentException> {
            PageTranslationRequest(items = listOf(item("r1g1", 0), item("r1g1", 1)))
        }
        shouldThrow<IllegalArgumentException> {
            PageTranslationRequest(items = listOf(item("r1g1", 1), item("r2g1", 0)))
        }
    }

    @Test
    fun `asks for exactly one string per id`() {
        val schema = translationResponseSchema(listOf("r1g1", "r2g1"))

        schema["additionalProperties"] shouldBe JsonPrimitive(false)
        val translations = schema["properties"]!!.jsonObject["translations"]!!.jsonObject
        translations["additionalProperties"] shouldBe JsonPrimitive(false)
        translations["required"] shouldBe JsonArray(listOf(JsonPrimitive("r1g1"), JsonPrimitive("r2g1")))
        translations["properties"]!!.jsonObject.keys shouldContainExactly setOf("r1g1", "r2g1")
        schema.toPlainMap()["required"] shouldBe listOf("translations", "not_story")
        val notStory = schema["properties"]!!.jsonObject["not_story"]!!.jsonObject
        notStory["items"]!!.jsonObject["enum"] shouldBe JsonArray(listOf(JsonPrimitive("r1g1"), JsonPrimitive("r2g1")))
    }

    @Test
    fun `parses translations in id order, trimmed`() {
        val raw = """{"translations":{"r2g1":" OLÁ ","r1g1":"Senhor Kim, aonde vai?"}}"""

        parsePageResponse(raw, listOf("r1g1", "r2g1")).translations shouldBe mapOf(
            "r1g1" to "Senhor Kim, aonde vai?",
            "r2g1" to "OLÁ",
        )
    }

    @Test
    fun `reads which items aren't part of the story`() {
        val ids = listOf("r1g1", "r2g1")
        val raw = """{"translations":{"r1g1":"Oi","r2g1":"Entre no Discord"},"not_story":["r2g1","r9g9"]}"""

        val page = parsePageResponse(raw, ids)

        page.notStory shouldBe setOf("r2g1")
        parsePageResponse("""{"translations":{"r1g1":"Oi","r2g1":"Tchau"}}""", ids).notStory shouldBe emptySet()
    }

    @Test
    fun `rejects answers that break the contract`() {
        val ids = listOf("r1g1", "r2g1")
        listOf(
            "not json",
            "[]",
            """{"r1g1":"a","r2g1":"b"}""",
            """{"translations":{"r1g1":"a"}}""",
            """{"translations":{"r1g1":"a","r2g1":"b","r9g9":"c"}}""",
            """{"translations":{"r1g1":"a","r2g1":"  "}}""",
            """{"translations":{"r1g1":"a","r2g1":5}}""",
        ).forEach { raw ->
            shouldThrow<TranslationContractException> { parsePageResponse(raw, ids) }
        }
    }

    @Test
    fun `estimates the cost from the answering model's prices`() {
        val usage = TokenUsage(
            inputTokens = 1_000,
            outputTokens = 2_000,
            cacheWriteTokens = 800,
            cacheReadTokens = 0,
        )

        estimateCost("claude-opus-5-6", usage)!! shouldBe (0.004 + 0.004 + 0.04 plusOrMinus 1e-9)
        estimateCost("claude-haiku-5-5", usage.copy(cacheWriteTokens = 0, cacheReadTokens = 800))!! shouldBe
            (0.0001 + 0.000008 + 0.001 plusOrMinus 1e-9)
        estimateCost("claude-unknown", usage) shouldBe null
    }

    @Test
    fun `turns the schema into plain values for the SDK`() {
        val plain = JsonObject(mapOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(true))).toPlainMap()

        plain shouldBe mapOf("a" to 1L, "b" to true)
    }
}
