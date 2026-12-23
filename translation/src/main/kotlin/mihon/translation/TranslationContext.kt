// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.model.TranslatedPage

/** Pages of context a request carries at most, the nearest ones. */
const val MAX_CONTEXT_PAGES = 4
private const val MAX_CONTEXT_CHARS = 4_000
private const val MAX_GLOSSARY_TERMS = 64

/**
 * A page request with what the series memory knows: the last [MAX_CONTEXT_PAGES] pages that fit in
 * the context limit, the glossary terms the page mentions and then its main characters, and the summary.
 */
fun buildContextualRequest(
    items: List<TranslationItem>,
    previousPages: List<TranslatedPage>,
    glossary: List<GlossaryEntry>,
    summary: SeriesSummary?,
): PageTranslationRequest {
    return PageTranslationRequest(
        items = items,
        context = contextPages(previousPages),
        glossary = relevantTerms(items, glossary),
        summary = summary?.summary.orEmpty(),
    )
}

/** The nearest pages that fit in the limit, oldest first, so the last one read is never left out for an older one. */
internal fun contextPages(previousPages: List<TranslatedPage>): List<String> {
    val kept = mutableListOf<String>()
    var length = 0
    for (page in previousPages.takeLast(MAX_CONTEXT_PAGES).asReversed()) {
        val text = formatContextPage(page)
        if (length + text.length > MAX_CONTEXT_CHARS) break
        kept += text
        length += text.length
    }
    return kept.asReversed()
}

private fun formatContextPage(page: TranslatedPage): String {
    val chapter = page.position.chapterNumber.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
    val lines = page.texts
        .sortedBy { it.readingOrder }
        .joinToString("\n") { "${it.sourceText} => ${it.translation}" }
    return "Chapter $chapter, page ${page.position.pageIndex + 1}:\n$lines"
}

/** Terms the page's text mentions first, then the main characters, up to the limit. */
internal fun relevantTerms(items: List<TranslationItem>, glossary: List<GlossaryEntry>): List<GlossaryTerm> {
    val pageText = items.joinToString("\n") { it.sourceText }
    val mentioned = glossary.filter { pageText.contains(it.sourceTerm, ignoreCase = true) }
    val mainCharacters = glossary.filter { it.mainCharacter }
    return (mentioned + mainCharacters)
        .distinctBy { it.id }
        .take(MAX_GLOSSARY_TERMS)
        .map { entry ->
            GlossaryTerm(
                source = entry.sourceTerm,
                target = entry.translation,
                kind = entry.kind.name.lowercase(),
                note = entry.note,
            )
        }
}
