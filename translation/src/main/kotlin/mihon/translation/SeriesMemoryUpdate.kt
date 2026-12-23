package mihon.translation

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryKind
import mihon.domain.translation.model.GlossarySuggestion
import mihon.domain.translation.model.TranslatedPage

val SERIES_MEMORY_SYSTEM_PROMPT = """
    You keep the translation notes of a manhwa or webtoon series that is translated into Brazilian
    Portuguese one page at a time.

    Each request holds one chapter: its text as read by OCR with the translation given to each line, the
    current glossary of the series and the current summary of the story. Answer with:

    - summary: the summary of the story so far, updated with this chapter, in Brazilian Portuguese and at
      most 1200 characters. Name the main characters, their relationships and the situation at the end
      of the chapter, so a translator starting the next chapter knows who is who and what is going on.
    - terms: the names and terms in this chapter that the glossary should hold, or hold differently:
      people, places, techniques and other recurring terms. Give each its source as written in the
      source text, its translation as the translations use it, its kind, a short note in Portuguese
      such as who a character is or how others address them, and whether it is a main character.
      Leave out common words and terms the glossary already holds the same way.

    Only use what the chapter, glossary and summary say. Don't guess at what happens next.
""".trimIndent()

/** One chapter of translated pages, with the series memory it updates. */
data class SeriesMemoryRequest(
    val chapterNumber: Double,
    val pages: List<TranslatedPage>,
    val glossary: List<GlossaryEntry>,
    val summary: String,
) {
    init {
        require(pages.any { it.texts.isNotEmpty() }) { "The chapter has no translated text" }
    }
}

data class SeriesMemoryUpdate(
    val summary: String,
    val suggestions: List<GlossarySuggestion>,
)

data class SeriesMemoryResult(
    val update: SeriesMemoryUpdate,
    val modelId: String,
    val usage: TokenUsage,
    val costUsd: Double?,
)

/** Reads a whole chapter in one request and answers with new glossary terms and the updated summary. */
suspend fun TranslationClient.updateSeriesMemory(
    request: SeriesMemoryRequest,
    model: TranslationModel,
    effort: TranslationEffort,
): SeriesMemoryResult {
    val prompt = JsonPrompt(
        system = SERIES_MEMORY_SYSTEM_PROMPT,
        user = buildSeriesMemoryPrompt(request),
        schema = seriesMemorySchema(),
    )
    val (answer, update) = generateChecked(prompt, model, effort, ::parseSeriesMemoryUpdate)
    return SeriesMemoryResult(
        update = update,
        modelId = answer.modelId,
        usage = answer.usage,
        costUsd = answer.costUsd(provider),
    )
}

fun buildSeriesMemoryPrompt(request: SeriesMemoryRequest): String {
    val data = buildJsonObject {
        put("chapter", request.chapterNumber)
        put("summary", request.summary)
        putJsonArray("glossary") {
            request.glossary.forEach { entry ->
                addJsonObject {
                    put("source", entry.sourceTerm)
                    put("translation", entry.translation)
                    put("kind", entry.kind.wireName)
                    put("note", entry.note)
                    put("main_character", entry.mainCharacter)
                }
            }
        }
        putJsonArray("pages") {
            request.pages.forEach { page ->
                addJsonObject {
                    put("page", page.position.pageIndex + 1)
                    putJsonArray("lines") {
                        page.texts.sortedBy { it.readingOrder }.forEach { text ->
                            addJsonObject {
                                put("source", text.sourceText)
                                put("translation", text.translation)
                            }
                        }
                    }
                }
            }
        }
    }
    return "Series memory update.\nREQUEST=$data"
}

fun seriesMemorySchema(): JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {
        putJsonObject("summary") { put("type", "string") }
        putJsonObject("terms") {
            put("type", "array")
            putJsonObject("items") {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("source") { put("type", "string") }
                    putJsonObject("translation") { put("type", "string") }
                    putJsonObject("kind") {
                        put("type", "string")
                        putJsonArray("enum") { GlossaryKind.entries.forEach { add(JsonPrimitive(it.wireName)) } }
                    }
                    putJsonObject("note") { put("type", "string") }
                    putJsonObject("main_character") { put("type", "boolean") }
                }
                putJsonArray("required") {
                    listOf("source", "translation", "kind", "note", "main_character").forEach { add(JsonPrimitive(it)) }
                }
                put("additionalProperties", false)
            }
        }
    }
    putJsonArray("required") {
        add(JsonPrimitive("summary"))
        add(JsonPrimitive("terms"))
    }
    put("additionalProperties", false)
}

fun parseSeriesMemoryUpdate(raw: String): SeriesMemoryUpdate {
    val payload = try {
        Json.parseToJsonElement(raw) as? JsonObject
    } catch (e: SerializationException) {
        throw TranslationContractException("The update isn't valid JSON: ${e.message}")
    } ?: throw TranslationContractException("The update isn't a JSON object")

    val summary = (payload["summary"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: throw TranslationContractException("The update has no summary")
    val terms = payload["terms"] as? JsonArray
        ?: throw TranslationContractException("The update has no terms list")

    val suggestions = terms.map { element ->
        val term = element as? JsonObject ?: throw TranslationContractException("A term isn't an object")
        fun text(field: String) = (term[field] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?: throw TranslationContractException("A term has no $field")
        val kindName = text("kind")
        GlossarySuggestion(
            sourceTerm = text("source"),
            translation = text("translation"),
            kind = GlossaryKind.entries.firstOrNull { it.wireName == kindName } ?: GlossaryKind.Other,
            note = text("note"),
            mainCharacter = term["main_character"]?.jsonPrimitive?.booleanOrNull
                ?: throw TranslationContractException("A term has no main_character"),
        )
    }
    return SeriesMemoryUpdate(summary = summary.trim(), suggestions = suggestions)
}

private val GlossaryKind.wireName: String get() = name.lowercase()
