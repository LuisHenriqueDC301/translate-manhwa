// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

private const val PROTOCOL_REVISION = "page-translation-v2"
private const val TARGET_LANGUAGE_NAME = "Brazilian Portuguese"

/**
 * Instructions sent as the system prompt. They never change between pages, so the API can cache
 * them, and the page itself goes in the user message as data.
 */
val PAGE_TRANSLATION_SYSTEM_PROMPT = """
    You translate the text of manhwa and webtoon pages into $TARGET_LANGUAGE_NAME for readers on a phone.

    Each request is one page, in protocol $PROTOCOL_REVISION: a JSON object whose items are the text regions
    of the page in reading order. Each item has an id, its reading order, its kind and its source text with
    the source language, which is Korean or English. The source text comes from OCR, so it can hold small
    misreadings; translate what the author most likely wrote.

    - Translate every item. Return an object whose translations map every submitted id to its translation,
      with no other ids.
    - context holds the last pages of the same series, oldest first, each as source lines with the
      translations already given. Keep names, forms of address, pronouns and each character's tone
      consistent with them, and carry on sentences that continue from the previous page.
    - glossary holds the series' established translations of names and terms, with their kind and a note.
      Use them exactly whenever their source appears.
    - summary is the story so far. Use it to understand who is speaking and what is happening.
    - Never add to a translation anything the source text doesn't say, whatever context, glossary and
      summary suggest.
    - "dialogue" items are speech balloons. Write natural spoken Brazilian Portuguese that fits the speaker
      and is about as short as the source, so it fits the balloon.
    - "free_text" items are text outside balloons: narration, signs or sound effects. Render sound effects as
      a short uppercase Portuguese onomatopoeia.
    - Keep names the glossary doesn't cover as the source writes them, romanized for Korean.
    - List in not_story the ids of items that aren't part of the story: scanlation credits, recruitment
      notes, links, watermarks and site names. Translate them anyway. Leave not_story empty when every
      item belongs to the story.
""".trimIndent()

enum class TranslationItemKind(val wireName: String) {
    Dialogue("dialogue"),
    FreeText("free_text"),
}

/** One text region of a page to translate, with an [id] that stays the same for the region. */
data class TranslationItem(
    val id: String,
    val readingOrder: Int,
    val kind: TranslationItemKind,
    val sourceText: String,
    val sourceLanguage: SourceLanguage,
)

data class GlossaryTerm(
    val source: String,
    val target: String,
    val kind: String = "",
    val note: String = "",
)

/**
 * A page to translate. [context], [glossary] and [summary] carry what earlier pages of the series
 * established, such as the last lines of dialogue and the names of its characters.
 */
data class PageTranslationRequest(
    val items: List<TranslationItem>,
    val context: List<String> = emptyList(),
    val glossary: List<GlossaryTerm> = emptyList(),
    val summary: String = "",
) {
    init {
        require(items.isNotEmpty()) { "A page translation needs at least one item" }
        require(items.map { it.id }.toSet().size == items.size) { "Item ids must be unique" }
        require(items.zipWithNext().all { (a, b) -> a.readingOrder < b.readingOrder }) {
            "Items must be in reading order"
        }
    }

    val ids: List<String> get() = items.map { it.id }
}

class TranslationContractException(message: String) : Exception(message)

/**
 * The items worth translating on an analyzed page: groups read as Korean or English, outside
 * decorative titles. Ids name the region and group as the test screen numbers them, such as `r2g1`.
 */
fun translationItems(analysis: PageAnalysis): List<TranslationItem> {
    var readingOrder = 0
    return analysis.regions.flatMapIndexed { regionIndex, region ->
        if (region.isTitle) return@flatMapIndexed emptyList()
        region.groups.mapIndexedNotNull { groupIndex, group ->
            val language = group.language ?: return@mapIndexedNotNull null
            TranslationItem(
                id = translationItemId(regionIndex, groupIndex),
                readingOrder = readingOrder++,
                kind = if (region.region.kind == RegionKind.FreeText) {
                    TranslationItemKind.FreeText
                } else {
                    TranslationItemKind.Dialogue
                },
                sourceText = group.text,
                sourceLanguage = language,
            )
        }
    }
}

data class PageTranslationResult(
    val translations: Map<String, String>,
    /** Items the model found aren't part of the story, which are neither drawn nor remembered. */
    val notStory: Set<String>,
    val provider: TranslationProvider,
    val modelId: String,
    val usage: TokenUsage,
    /** Null when the price is unknown, and zero on Gemini's free tier. */
    val costUsd: Double?,
)

/** Translates one page in one request. */
suspend fun TranslationClient.translatePage(
    request: PageTranslationRequest,
    model: TranslationModel,
    effort: TranslationEffort,
): PageTranslationResult {
    val prompt = JsonPrompt(
        system = PAGE_TRANSLATION_SYSTEM_PROMPT,
        user = buildPagePrompt(request),
        schema = translationResponseSchema(request.ids),
    )
    val (answer, page) = generateChecked(prompt, model, effort) { parsePageResponse(it, request.ids) }
    return PageTranslationResult(
        translations = page.translations,
        notStory = page.notStory,
        provider = provider,
        modelId = answer.modelId,
        usage = answer.usage,
        costUsd = answer.costUsd(provider),
    )
}

/** Asks for [prompt] and reads the answer with [parse], asking once more when the answer breaks the contract. */
internal suspend fun <T> TranslationClient.generateChecked(
    prompt: JsonPrompt,
    model: TranslationModel,
    effort: TranslationEffort,
    parse: (String) -> T,
): Pair<ModelAnswer, T> {
    val first = generateJson(prompt, model, effort)
    return try {
        first to parse(first.text)
    } catch (e: TranslationContractException) {
        val second = generateJson(prompt, model, effort)
        second to parse(second.text)
    }
}

internal fun ModelAnswer.costUsd(provider: TranslationProvider): Double? = when (provider) {
    TranslationProvider.Gemini -> 0.0
    TranslationProvider.Claude -> estimateCost(modelId, usage)
}

/** The id of a group of an analyzed page, such as `r2g1`, as the test screens number them. */
fun translationItemId(regionIndex: Int, groupIndex: Int) = "r${regionIndex + 1}g${groupIndex + 1}"

/** The page as the user message: the protocol line, then the request as compact JSON. */
fun buildPagePrompt(request: PageTranslationRequest): String {
    val data = buildJsonObject {
        put("target_language", TARGET_LANGUAGE_NAME)
        putJsonArray("context") { request.context.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("glossary") {
            request.glossary.forEach { term ->
                addJsonObject {
                    put("source", term.source)
                    put("target", term.target)
                    if (term.kind.isNotEmpty()) put("kind", term.kind)
                    if (term.note.isNotEmpty()) put("note", term.note)
                }
            }
        }
        put("summary", request.summary)
        putJsonArray("items") {
            request.items.forEach { item ->
                addJsonObject {
                    put("id", item.id)
                    put("reading_order", item.readingOrder)
                    put("kind", item.kind.wireName)
                    put("source_language", item.sourceLanguage.name)
                    put("source", item.sourceText)
                }
            }
        }
    }
    return "Page translation protocol $PROTOCOL_REVISION.\nREQUEST=$data"
}

/** The structured output schema for [ids]: a translations object with exactly one string per id. */
fun translationResponseSchema(ids: List<String>): JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {
        putJsonObject("translations") {
            put("type", "object")
            putJsonObject("properties") {
                ids.forEach { id -> putJsonObject(id) { put("type", "string") } }
            }
            putJsonArray("required") { ids.forEach { add(JsonPrimitive(it)) } }
            put("additionalProperties", false)
        }
        putJsonObject("not_story") {
            put("type", "array")
            putJsonObject("items") {
                put("type", "string")
                putJsonArray("enum") { ids.forEach { add(JsonPrimitive(it)) } }
            }
        }
    }
    putJsonArray("required") {
        add(JsonPrimitive("translations"))
        add(JsonPrimitive("not_story"))
    }
    put("additionalProperties", false)
}

/** A page as the model translated it. */
data class TranslatedPageText(
    val translations: Map<String, String>,
    val notStory: Set<String>,
)

/** Reads the model's answer, which must translate every id in [ids] and no other. */
fun parsePageResponse(raw: String, ids: List<String>): TranslatedPageText {
    val payload = try {
        Json.parseToJsonElement(raw) as? JsonObject
    } catch (e: SerializationException) {
        throw TranslationContractException("The translation isn't valid JSON: ${e.message}")
    } ?: throw TranslationContractException("The translation isn't a JSON object")

    val translations = payload["translations"] as? JsonObject
        ?: throw TranslationContractException("The translation has no translations object")

    val unknown = translations.keys - ids.toSet()
    if (unknown.isNotEmpty()) {
        throw TranslationContractException("The translation has unknown ids: ${unknown.sorted()}")
    }
    val missing = ids.filterNot { it in translations }
    if (missing.isNotEmpty()) {
        throw TranslationContractException("The translation is missing ids: $missing")
    }

    val translated = ids.associateWith { id ->
        val text = (translations.getValue(id) as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?.trim()
        if (text.isNullOrEmpty()) throw TranslationContractException("The translation of $id is empty")
        text
    }

    // Older answers and models that leave it out mean every item is part of the story
    val notStory = (payload["not_story"] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content }
        .filter { it in translated }
        .toSet()
    return TranslatedPageText(translated, notStory)
}

/** For callers that need the schema as plain values, such as an SDK that serializes it itself. */
fun JsonObject.toPlainMap(): Map<String, Any> = mapValues { (_, value) -> value.toPlainValue() }

private fun kotlinx.serialization.json.JsonElement.toPlainValue(): Any = when (this) {
    is JsonObject -> toPlainMap()
    is JsonArray -> map { it.toPlainValue() }
    is JsonPrimitive -> when {
        isString -> content
        content == "true" || content == "false" -> content.toBoolean()
        else -> content.toLongOrNull() ?: content.toDouble()
    }
}
