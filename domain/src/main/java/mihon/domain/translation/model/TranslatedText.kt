package mihon.domain.translation.model

/** One translated text region of a page, as the series memory keeps it. */
data class TranslatedText(
    val itemId: String,
    val readingOrder: Int,
    val sourceText: String,
    /** The name of the language the text was read in, such as "Korean". */
    val sourceLanguage: String,
    val translation: String,
)

/** Where a page sits in a series: pages are read in chapter order, then in page order. */
data class PagePosition(
    val chapterNumber: Double,
    val pageIndex: Int,
)

data class TranslatedPage(
    val position: PagePosition,
    val texts: List<TranslatedText>,
)
