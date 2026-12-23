package mihon.domain.translation

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import mihon.domain.translation.interactor.mergeGlossary
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryKind
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.model.GlossarySuggestion
import org.junit.jupiter.api.Test

class MergeGlossaryTest {

    private fun entry(
        id: Long,
        term: String,
        translation: String,
        origin: GlossaryOrigin = GlossaryOrigin.Automatic,
        locked: Boolean = false,
    ) = GlossaryEntry(id, 1, term, translation, GlossaryKind.Character, "", origin, locked, mainCharacter = false)

    private fun suggestion(term: String, translation: String, main: Boolean = false) =
        GlossarySuggestion(term, translation, GlossaryKind.Character, "note", main)

    @Test
    fun `adds new terms as automatic and unlocked`() {
        mergeGlossary(1, emptyList(), listOf(suggestion(" 김독자 ", " Kim Dokja ", main = true))) shouldContainExactly
            listOf(
                GlossaryEntry(
                    id = 0,
                    mangaId = 1,
                    sourceTerm = "김독자",
                    translation = "Kim Dokja",
                    kind = GlossaryKind.Character,
                    note = "note",
                    origin = GlossaryOrigin.Automatic,
                    locked = false,
                    mainCharacter = true,
                ),
            )
    }

    @Test
    fun `updates automatic terms but never locked or user ones`() {
        val automatic = entry(1, "유중혁", "Yoo Jonghyuk")
        val locked = entry(2, "한수영", "Han Sooyoung", locked = true)
        val userWritten = entry(3, "Sword Saint", "Santo da Espada", origin = GlossaryOrigin.User)

        val merged = mergeGlossary(
            mangaId = 1,
            existing = listOf(automatic, locked, userWritten),
            suggestions = listOf(
                suggestion("유중혁", "Yu Junghyeok"),
                suggestion("한수영", "Han Suyeong"),
                suggestion("sword saint ", "Espadachim Sagrado"),
            ),
        )

        merged shouldContainExactly listOf(
            automatic.copy(translation = "Yu Junghyeok", note = "note"),
        )
    }

    @Test
    fun `skips blank and repeated suggestions`() {
        mergeGlossary(
            mangaId = 1,
            existing = emptyList(),
            suggestions = listOf(
                suggestion(" ", "x"),
                suggestion("a", " "),
                suggestion("A", "1"),
                suggestion("a", "2"),
            ),
        ).map { it.translation } shouldContainExactly listOf("1")

        mergeGlossary(1, emptyList(), emptyList()).shouldBeEmpty()
    }
}
