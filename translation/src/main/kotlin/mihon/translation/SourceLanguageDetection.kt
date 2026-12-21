// Adapted from https://github.com/akitaonrails/FrankYomik
// Copyright Fabio Akita, AGPL-3.0

package mihon.translation

private const val NEUTRAL_ASCII = ".!?,;:…-~()[]{}\"' \t\n"

/**
 * Tells whether OCR output is Korean, English or noise. FrankYomik counts Latin letters as noise
 * because its pages are all Korean, but here English scans are a source too, so Latin letters
 * count as text and any Hangul makes it Korean, which keeps English words in Korean dialogue.
 */
fun detectSourceLanguage(text: String): SourceLanguage? {
    val content = text.trim()
    if (content.length < 2) return null

    var hangul = 0
    var latin = 0
    var other = 0
    for (char in content) {
        when {
            char.isHangul() -> hangul++
            char in 'a'..'z' || char in 'A'..'Z' -> latin++
            char.isDigit() || char.isNeutralPunctuation() -> Unit
            else -> other++
        }
    }

    val letters = hangul + latin
    val meaningful = letters + other
    if (meaningful == 0 || letters.toFloat() / meaningful <= 0.5f) return null

    return when {
        hangul >= 2 -> SourceLanguage.Korean
        latin >= 2 -> SourceLanguage.English
        else -> null
    }
}

private fun Char.isHangul(): Boolean {
    return this in '가'..'힯' ||
        this in 'ᄀ'..'ᇿ' ||
        this in '㄰'..'㆏'
}

private fun Char.isNeutralPunctuation(): Boolean {
    return this in '　'..'〿' ||
        this in '！'..'｠' ||
        this == '—' ||
        this == '–' ||
        this in NEUTRAL_ASCII
}
