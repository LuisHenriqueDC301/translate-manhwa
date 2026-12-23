package mihon.translation

private val LINK = Regex(
    """https?://|www\.|discord\.gg|\b[\w-]+\.(com|net|org|gg|io|me|xyz|site|online)\b|(?<!\w)@\w{3,}""",
    RegexOption.IGNORE_CASE,
)

// Words scanlation groups put on their credit and recruitment pages, which a story rarely says
private val CREDIT_WORDS = listOf(
    "discord", "patreon", "ko-fi", "kofi", "paypal", "donate", "donation", "support us", "join us", "join our",
    "recruit", "recruiting", "recruitment", "we are looking for", "scanlation", "scanlator", "scans", "raws",
    "translator", "translation by", "typesetter", "typesetting", "proofreader", "proofreading", "redrawer",
    "cleaner", "quality checker", "credits", "tl:", "pr:", "ts:", "qc:", "cl:", "rd:", "twitter", "telegram",
    "website", "read on", "read at", "not for sale",
    "번역", "식자", "디스코드", "후원", "스캔", "모집",
).map { word ->
    // Words match whole, in the plural too, and the short role tags like "tl:" only where they start a word
    val plural = if (word.last().isLetter()) "s?" else ""
    Regex("""(?<![\p{L}\p{N}])${Regex.escape(word)}$plural(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
}

/**
 * Whether a page is a scanlation group's credits or recruitment notice rather than part of the story,
 * so it can be left alone without a request. A single word like "Discord" can be dialogue, so it takes a
 * link together with a credit word, or three different credit words. The first and last pages of a
 * chapter, where groups put these pages, need less: a link or two credit words.
 */
fun isScanCreditPage(items: List<TranslationItem>, isChapterEdge: Boolean): Boolean {
    if (items.isEmpty()) return false
    val text = items.joinToString("\n") { it.sourceText }
    val hasLink = LINK.containsMatchIn(text)
    val creditWords = CREDIT_WORDS.count { it.containsMatchIn(text) }
    return when {
        hasLink && creditWords >= 1 -> true
        creditWords >= 3 -> true
        isChapterEdge -> hasLink || creditWords >= 2
        else -> false
    }
}

/** [items] without the ones that mention a term the user asked to ignore, such as their scan group's name. */
fun withoutIgnoredTerms(items: List<TranslationItem>, ignoredTerms: Collection<String>): List<TranslationItem> {
    val terms = ignoredTerms.map { it.trim() }.filter { it.isNotEmpty() }
    if (terms.isEmpty()) return items
    return items.filterNot { item -> terms.any { item.sourceText.contains(it, ignoreCase = true) } }
}
