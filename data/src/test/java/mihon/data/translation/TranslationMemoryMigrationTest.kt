package mihon.data.translation

import app.cash.sqldelight.async.coroutines.await
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import mihon.domain.translation.model.GlossaryEntry
import mihon.domain.translation.model.GlossaryKind
import mihon.domain.translation.model.GlossaryOrigin
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.SeriesSummary
import mihon.domain.translation.model.TranslatedText
import org.junit.jupiter.api.Test
import tachiyomi.data.Database
import tachiyomi.data.DatabaseBindings

class TranslationMemoryMigrationTest {

    private val tables = listOf("translation_glossary", "translation_page_text", "translation_summary")

    private suspend fun freshDriver(): SqlDriver {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        Database.Schema.create(driver).await()
        return driver
    }

    /** A database at the version before the series memory, migrated forward. */
    private suspend fun migratedDriver(): SqlDriver {
        val driver = freshDriver()
        tables.forEach { driver.execute(null, "DROP TABLE $it", 0).await() }
        Database.Schema.migrate(driver, oldVersion = 23, newVersion = 24).await()
        return driver
    }

    private suspend fun SqlDriver.tableSql(): List<String> {
        return executeQuery(
            identifier = null,
            sql = "SELECT sql FROM sqlite_master WHERE name LIKE 'translation_%' ORDER BY name",
            mapper = { cursor ->
                QueryResult.Value(
                    buildList {
                        while (cursor.next().value) add(cursor.getString(0)!!)
                    },
                )
            },
            parameters = 0,
        ).await()
    }

    @Test
    fun `migration creates the same tables as a new database`() = runTest {
        val migrated = migratedDriver().tableSql()

        migrated.size shouldBe tables.size
        migrated shouldContainExactly freshDriver().tableSql()
    }

    @Test
    fun `migrated database keeps and reads series memory`() = runTest {
        val repository = TranslationMemoryRepositoryImpl(DatabaseBindings.providesDatabase(migratedDriver()))
        val texts = listOf(
            TranslatedText("r2g1", 1, "어디 가?", "Korean", "Aonde vai?"),
            TranslatedText("r1g1", 0, "안녕", "Korean", "Oi"),
        )

        repository.savePage(7, PagePosition(1.0, 0), texts)
        repository.savePage(7, PagePosition(1.0, 1), texts.take(1))
        repository.savePage(7, PagePosition(1.0, 1), texts.drop(1))
        repository.savePage(7, PagePosition(2.0, 0), texts)

        val before = repository.getPagesBefore(7, PagePosition(2.0, 0), limit = 4)
        before.map { it.position } shouldContainExactly listOf(PagePosition(1.0, 0), PagePosition(1.0, 1))
        before.first().texts.map { it.itemId } shouldContainExactly listOf("r1g1", "r2g1")
        before.last().texts.map { it.itemId } shouldContainExactly listOf("r1g1")
        repository.getChapter(7, 1.0).map { it.position.pageIndex } shouldContainExactly listOf(0, 1)

        val entry = GlossaryEntry(0, 7, "김독자", "Kim Dokja", GlossaryKind.Character, "", GlossaryOrigin.User, true, true)
        repository.saveGlossaryEntry(entry)
        val saved = repository.getGlossary(7).single()
        saved shouldBe entry.copy(id = saved.id)
        repository.saveGlossaryEntry(saved.copy(translation = "Dokja"))
        repository.getGlossary(7).single().translation shouldBe "Dokja"
        repository.deleteGlossaryEntry(saved.id)
        repository.getGlossary(7) shouldBe emptyList()

        repository.saveSummary(SeriesSummary(7, "Resumo", 1.0))
        repository.saveSummary(SeriesSummary(7, "Resumo novo", 2.0))
        repository.getSummary(7) shouldBe SeriesSummary(7, "Resumo novo", 2.0)
    }
}
