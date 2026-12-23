package mihon.domain.translation.model

enum class GlossaryKind {
    Character,
    Place,
    Technique,
    Other,
}

enum class GlossaryOrigin {
    /** Found by the model while it read a chapter. */
    Automatic,

    /** Added or edited by the user. */
    User,
}

data class GlossaryEntry(
    val id: Long,
    val mangaId: Long,
    val sourceTerm: String,
    val translation: String,
    val kind: GlossaryKind,
    val note: String,
    val origin: GlossaryOrigin,
    /** A locked entry keeps its translation when the model suggests another. */
    val locked: Boolean,
    val mainCharacter: Boolean,
)

/** A term the model found in a chapter, before it's merged into the glossary. */
data class GlossarySuggestion(
    val sourceTerm: String,
    val translation: String,
    val kind: GlossaryKind,
    val note: String,
    val mainCharacter: Boolean,
)

data class SeriesSummary(
    val mangaId: Long,
    val summary: String,
    /** The last chapter the summary covers, or null for one the user wrote. */
    val throughChapter: Double?,
)
