package mihon.translation

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

private const val MAX_CACHE_BYTES = 300L * 1024 * 1024

/** What makes a translated page: change any of it and the page is translated again. */
data class PageCacheKey(
    val mangaId: Long,
    val chapterNumber: Double,
    val pageIndex: Int,
    val imageSha256: String,
    val modelId: String,
    /** The series' ignored terms, which decide which text is translated. */
    val ignoredTerms: Set<String> = emptySet(),
    /** Changes with the translation prompt, so a better prompt doesn't serve old translations. */
    val promptRevision: String = sha256(PAGE_TRANSLATION_SYSTEM_PROMPT.toByteArray()),
) {
    val fileName: String
        get() = sha256(
            listOf(
                mangaId,
                chapterNumber,
                pageIndex,
                imageSha256,
                modelId,
                ignoredTerms.map { it.trim().lowercase() }.sorted().joinToString(","),
                promptRevision,
                RENDER_REVISION,
            )
                .joinToString("|")
                .toByteArray(),
        )
}

sealed interface CachedPage {
    data class Translated(val image: File) : CachedPage

    /** The page was found to have nothing to translate, such as art only or a scan group's credits. */
    data object NothingToTranslate : CachedPage
}

// Bump when the drawing of translations changes, so cached pages are drawn again
private const val RENDER_REVISION = 1

fun sha256(bytes: ByteArray): String {
    return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
        "%02x".format(java.util.Locale.ROOT, it)
    }
}

/** Translated pages on disk, so reading a page again doesn't use up the provider's quota. */
@Inject
@SingleIn(AppScope::class)
class PageTranslationCache(context: Context) {

    private val directory = File(context.cacheDir, "translated_pages")

    suspend fun get(key: PageCacheKey): CachedPage? = withContext(Dispatchers.IO) {
        val image = File(directory, key.fileName)
        val nothing = File(directory, "${key.fileName}.none")
        when {
            image.exists() -> CachedPage.Translated(image.touched())
            nothing.exists() -> CachedPage.NothingToTranslate.also { nothing.touched() }
            else -> null
        }
    }

    suspend fun putNothingToTranslate(key: PageCacheKey) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        File(directory, "${key.fileName}.none").writeBytes(ByteArray(0))
    }

    private fun File.touched() = also { it.setLastModified(System.currentTimeMillis()) }

    suspend fun put(key: PageCacheKey, image: ByteArray): File = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val file = File(directory, key.fileName)
        val partFile = File(directory, "${key.fileName}.part")
        partFile.writeBytes(image)
        partFile.renameTo(file)
        trim()
        file
    }

    private fun trim() {
        val files = directory.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        for (file in files) {
            total += file.length()
            if (total > MAX_CACHE_BYTES) file.delete()
        }
    }
}
