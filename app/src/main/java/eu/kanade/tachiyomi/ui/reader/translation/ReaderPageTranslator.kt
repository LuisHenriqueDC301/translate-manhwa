package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import android.graphics.Bitmap
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.translation.interactor.ApplySeriesMemoryUpdate
import mihon.domain.translation.interactor.GetSeriesSummary
import mihon.domain.translation.interactor.GetTranslatedPages
import mihon.domain.translation.interactor.GetTranslationGlossary
import mihon.domain.translation.interactor.SaveTranslatedPage
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.TranslatedText
import mihon.translation.BubbleDetector
import mihon.translation.CachedPage
import mihon.translation.DetectorModel
import mihon.translation.DetectorVariant
import mihon.translation.MAX_CONTEXT_PAGES
import mihon.translation.PageCacheKey
import mihon.translation.PageRenderer
import mihon.translation.PageTextRecognizer
import mihon.translation.PageTranslationCache
import mihon.translation.QueuedPage
import mihon.translation.QuotaLimit
import mihon.translation.SeriesMemoryRequest
import mihon.translation.TranslationClient
import mihon.translation.TranslationClientFactory
import mihon.translation.TranslationException
import mihon.translation.TranslationPreferences
import mihon.translation.TranslationProvider
import mihon.translation.analyzePage
import mihon.translation.buildContextualRequest
import mihon.translation.decodePage
import mihon.translation.isScanCreditPage
import mihon.translation.nextInReadingOrder
import mihon.translation.sha256
import mihon.translation.translatePage
import mihon.translation.translationItems
import mihon.translation.updateSeriesMemory
import mihon.translation.withoutIgnoredTerms
import tachiyomi.core.common.util.system.logcat
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** Pages translated ahead of the one on screen, so turning the page finds them ready. */
private const val PAGES_AHEAD = 3

sealed interface PageTranslationStatus {
    /** Translation is off for the series, or the page isn't handed in yet. */
    data object None : PageTranslationStatus

    data object Waiting : PageTranslationStatus

    data object Working : PageTranslationStatus

    data class Done(val image: File) : PageTranslationStatus

    /** The page has no Korean or English text to translate. */
    data object NoText : PageTranslationStatus

    data class Failed(val message: String) : PageTranslationStatus
}

/**
 * Translates the pages of a series while it's read: one page at a time in reading order from the
 * page on screen, with the series memory as context, drawing the translations over each page and
 * keeping the result on disk. At the end of a chapter it updates the glossary and summary.
 */
@Inject
class ReaderPageTranslator(
    private val context: Context,
    private val preferences: TranslationPreferences,
    private val clientFactory: TranslationClientFactory,
    private val detectorModel: DetectorModel,
    private val cache: PageTranslationCache,
    private val getTranslatedPages: GetTranslatedPages,
    private val saveTranslatedPage: SaveTranslatedPage,
    private val getTranslationGlossary: GetTranslationGlossary,
    private val getSeriesSummary: GetSeriesSummary,
    private val applySeriesMemoryUpdate: ApplySeriesMemoryUpdate,
) {
    private lateinit var scope: CoroutineScope
    private var mangaId = -1L

    /** Whether the series is translated, off until [start] reads its setting. */
    val enabled: StateFlow<Boolean>
        field = MutableStateFlow(false)

    /** Whether the reader shows the original pages instead of the translated ones. */
    val showOriginal: StateFlow<Boolean>
        field = MutableStateFlow(false)

    private val noticeChannel = Channel<String>(Channel.CONFLATED)

    /** Messages to show once, such as the provider's quota running out. */
    val notices: Flow<String> = noticeChannel.receiveAsFlow()

    private val statuses = mutableMapOf<String, MutableStateFlow<PageTranslationStatus>>()
    private val pending = mutableMapOf<String, QueuedPage<PendingPage>>()
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)
    private var current: ReaderPage? = null
    private var pausedUntil = 0L
    private val updatedChapters = mutableSetOf<Long>()
    private val translatedChapters = mutableSetOf<Long>()

    private var detector: BubbleDetector? = null
    private var recognizer: PageTextRecognizer? = null
    private var renderer: PageRenderer? = null
    private var client: TranslationClient? = null

    private class PendingPage(val page: ReaderPage, val image: ByteArray)

    fun start(scope: CoroutineScope, mangaId: Long) {
        this.scope = scope
        this.mangaId = mangaId
        val enabledPreference = preferences.seriesEnabled(mangaId)
        enabled.value = enabledPreference.get()
        scope.launch { enabledPreference.changes().collect { enabled.value = it } }
        scope.launch(Dispatchers.Default) { work() }
    }

    fun setEnabled(isEnabled: Boolean) {
        preferences.seriesEnabled(mangaId).set(isEnabled)
    }

    fun toggleOriginal() {
        showOriginal.value = !showOriginal.value
    }

    fun status(page: ReaderPage): StateFlow<PageTranslationStatus> = statusFlow(page).asStateFlow()

    /** Takes the [image] of a page that just loaded, and translates it unless it's done or translation is off. */
    fun submit(page: ReaderPage, image: ByteArray) {
        if (!enabled.value) return
        val status = statusFlow(page)
        if (status.value != PageTranslationStatus.None && status.value !is PageTranslationStatus.Failed) return

        status.value = PageTranslationStatus.Waiting
        synchronized(pending) {
            pending[page.key] = QueuedPage(page.chapter.position, page.index, PendingPage(page, image))
        }
        wakeUp.trySend(Unit)
    }

    /** Follows the page on screen, so the queue starts there, and updates the memory at a chapter's end. */
    fun onPageSelected(page: ReaderPage) {
        current = page
        wakeUp.trySend(Unit)
        if (!enabled.value) return

        val pages = page.chapter.pages ?: return
        pages.drop(page.index + 1).take(PAGES_AHEAD).forEach { next ->
            val stream = next.stream ?: return@forEach
            if (next.status != Page.State.Ready) return@forEach
            scope.launch(Dispatchers.IO) {
                val image = runCatching { stream().use { it.readBytes() } }.getOrNull() ?: return@launch
                submit(next, image)
            }
        }
        if (page.index == pages.lastIndex) updateMemory(page.chapter)
    }

    private fun statusFlow(page: ReaderPage): MutableStateFlow<PageTranslationStatus> = synchronized(statuses) {
        statuses.getOrPut(page.key) { MutableStateFlow(PageTranslationStatus.None) }
    }

    private suspend fun work() {
        while (true) {
            wakeUp.receive()
            while (true) {
                val next = synchronized(pending) {
                    val reading = current
                    nextInReadingOrder(
                        pending.values,
                        currentChapter = reading?.chapter?.position ?: 0.0,
                        currentIndex = reading?.index ?: 0,
                    )?.also { pending.remove(it.payload.page.key) }
                } ?: break
                translate(next.payload.page, next.payload.image)
            }
        }
    }

    private suspend fun translate(page: ReaderPage, image: ByteArray) {
        val status = statusFlow(page)
        val waitMillis = pausedUntil - System.currentTimeMillis()
        if (waitMillis > 0) {
            status.value = PageTranslationStatus.Failed("Paused while the quota refills")
            return
        }
        status.value = PageTranslationStatus.Working
        status.value = try {
            translateImage(page, image)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TranslationException) {
            onQuota(e)
            PageTranslationStatus.Failed(e.message.orEmpty())
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { "Failed to translate a page: ${e::class.simpleName}" }
            PageTranslationStatus.Failed(e.message.orEmpty())
        }
    }

    private fun onQuota(e: TranslationException) {
        val quota = e.quota ?: return
        val pause = if (quota == QuotaLimit.Daily) 24.hours else 1.minutes
        val firstTime = pausedUntil < System.currentTimeMillis()
        pausedUntil = System.currentTimeMillis() + pause.inWholeMilliseconds
        if (firstTime) {
            noticeChannel.trySend(
                if (quota == QuotaLimit.Daily) {
                    "A cota diária do Gemini acabou. Ela volta às 5h; até lá as páginas ficam no original."
                } else {
                    "Muitos pedidos em pouco tempo. Espere um minuto; até lá as páginas ficam no original."
                },
            )
        }
        if (quota == QuotaLimit.PerMinute) {
            scope.launch {
                delay(pause)
                wakeUp.trySend(Unit)
            }
        }
    }

    private suspend fun translateImage(page: ReaderPage, image: ByteArray): PageTranslationStatus {
        val model = preferences.model.get()
        val position = PagePosition(page.chapter.position, page.index)
        val ignoredTerms = preferences.ignoredTerms(mangaId).get()
        val key = PageCacheKey(
            mangaId = mangaId,
            chapterNumber = position.chapterNumber,
            pageIndex = position.pageIndex,
            imageSha256 = sha256(image),
            modelId = model.id,
            ignoredTerms = ignoredTerms,
        )
        when (val cached = cache.get(key)) {
            is CachedPage.Translated -> return PageTranslationStatus.Done(cached.image)
            CachedPage.NothingToTranslate -> return PageTranslationStatus.NoText
            null -> Unit
        }

        val loadedDetector = detector() ?: throw TranslationException(
            "Baixe o modelo de balões em Configurações > Avançado > Test translation (debug).",
        )
        val textRecognizer = recognizer ?: PageTextRecognizer().also { recognizer = it }
        if (!textRecognizer.isAvailable) throw TranslationException("Esta versão do app não tem OCR.")

        val bitmap = decodePage { image.inputStream() }
        try {
            val analysis = analyzePage(bitmap, loadedDetector, textRecognizer)
            val items = withoutIgnoredTerms(translationItems(analysis), ignoredTerms)
            val pageCount = page.chapter.pages?.size ?: 0
            val isChapterEdge = page.index == 0 || page.index >= pageCount - 1
            if (items.isEmpty() || isScanCreditPage(items, isChapterEdge)) {
                cache.putNothingToTranslate(key)
                return PageTranslationStatus.NoText
            }

            val request = buildContextualRequest(
                items = items,
                previousPages = getTranslatedPages.before(mangaId, position, MAX_CONTEXT_PAGES),
                glossary = getTranslationGlossary.await(mangaId),
                summary = getSeriesSummary.await(mangaId),
            )
            val result = client(model.provider).translatePage(request, model, preferences.effort.get())
            val translations = result.translations - result.notStory
            if (translations.isEmpty()) {
                cache.putNothingToTranslate(key)
                return PageTranslationStatus.NoText
            }
            saveTranslatedPage.await(
                mangaId,
                position,
                items.filter { it.id in translations }.map { item ->
                    TranslatedText(
                        itemId = item.id,
                        readingOrder = item.readingOrder,
                        sourceText = item.sourceText,
                        sourceLanguage = item.sourceLanguage.name,
                        translation = translations.getValue(item.id),
                    )
                },
            )
            synchronized(translatedChapters) { translatedChapters += page.chapter.chapter.id }

            val drawn = renderer().render(bitmap, analysis, translations)
            val encoded = try {
                ByteArrayOutputStream().also { drawn.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
            } finally {
                drawn.recycle()
            }
            return PageTranslationStatus.Done(cache.put(key, encoded))
        } finally {
            bitmap.recycle()
        }
    }

    /** One request per chapter reads what was translated of it and updates the glossary and summary. */
    private fun updateMemory(chapter: ReaderChapter) {
        val chapterId = chapter.chapter.id
        val shouldUpdate = synchronized(translatedChapters) {
            chapterId in translatedChapters && updatedChapters.add(chapterId)
        }
        if (!shouldUpdate) return

        scope.launch(Dispatchers.Default) {
            try {
                val pages = getTranslatedPages.chapter(mangaId, chapter.position)
                if (pages.none { it.texts.isNotEmpty() }) return@launch
                val model = preferences.model.get()
                val result = client(model.provider).updateSeriesMemory(
                    SeriesMemoryRequest(
                        chapterNumber = chapter.position,
                        pages = pages,
                        glossary = getTranslationGlossary.await(mangaId),
                        summary = getSeriesSummary.await(mangaId)?.summary.orEmpty(),
                    ),
                    model,
                    preferences.effort.get(),
                )
                val _ = applySeriesMemoryUpdate.await(
                    mangaId,
                    result.update.suggestions,
                    result.update.summary,
                    chapter.position,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationException) {
                onQuota(e)
                synchronized(translatedChapters) { updatedChapters -= chapterId }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "Failed to update the series memory: ${e::class.simpleName}" }
                synchronized(translatedChapters) { updatedChapters -= chapterId }
            }
        }
    }

    private suspend fun detector(): BubbleDetector? {
        detector?.let { return it }
        val variant = DetectorVariant.entries.firstOrNull { detectorModel.isDownloaded(it) } ?: return null
        return withContext(Dispatchers.IO) { BubbleDetector(detectorModel.file(variant)) }.also { detector = it }
    }

    private fun renderer(): PageRenderer = renderer ?: PageRenderer(context).also { renderer = it }

    private suspend fun client(provider: TranslationProvider): TranslationClient {
        client?.takeIf { it.provider == provider }?.let { return it }
        client?.close()
        return clientFactory.create(provider).also { client = it }
    }

    fun close() {
        detector?.close()
        recognizer?.close()
        client?.close()
    }
}

/** Where a chapter sits in the series memory: its number, or its id when the source gives no number. */
private val ReaderChapter.position: Double
    get() = if (chapter.isRecognizedNumber) chapter.chapterNumber else chapter.id.toDouble()

private val ReaderPage.key: String get() = "${chapter.chapter.id}:$index"
