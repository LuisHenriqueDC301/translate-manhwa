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

private const val PROTOCOL_REVISION = "page-translation-v1"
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
    - "dialogue" items are speech balloons. Write natural spoken Brazilian Portuguese that fits the speaker
      and is about as short as the source, so it fits the balloon.
    - "free_text" items are text outside balloons: narration, signs or sound effects. Render sound effects as
      a short uppercase Portuguese onomatopoeia.
    - Keep names as they are, and use context only to resolve continuity, names and pronouns.
    - Apply the glossary terms exactly whenever their source appears.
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

data class GlossaryTerm(val source: String, val target: String)

/**
 * A page to translate. [context] and [glossary] carry what earlier pages of the series established,
 * such as the last lines of dialogue and the names of its characters.
 */
data class PageTranslationRequest(
    val items: List<TranslationItem>,
    val context: List<String> = emptyList(),
    val glossary: List<GlossaryTerm> = emptyList(),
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
                id = "r${regionIndex + 1}g${groupIndex + 1}",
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
                }
            }
        }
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
    }
    putJsonArray("required") { add(JsonPrimitive("translations")) }
    put("additionalProperties", false)
}

/** Reads the model's answer, which must translate every id in [ids] and no other. */
fun parsePageResponse(raw: String, ids: List<String>): Map<String, String> {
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

    return ids.associateWith { id ->
        val text = (translations.getValue(id) as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?.trim()
        if (text.isNullOrEmpty()) throw TranslationContractException("The translation of $id is empty")
        text
    }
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
