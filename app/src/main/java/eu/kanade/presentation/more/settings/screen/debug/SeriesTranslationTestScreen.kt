package eu.kanade.presentation.more.settings.screen.debug

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.SeriesTranslationTestRoute
import mihon.core.navigation.TranslationGlossaryRoute
import mihon.core.navigation.TranslationSettingsRoute
import mihon.domain.translation.interactor.ApplySeriesMemoryUpdate
import mihon.domain.translation.interactor.GetSeriesSummary
import mihon.domain.translation.interactor.GetTranslatedPages
import mihon.domain.translation.interactor.GetTranslationGlossary
import mihon.domain.translation.interactor.SaveTranslatedPage
import mihon.domain.translation.model.PagePosition
import mihon.domain.translation.model.TranslatedText
import mihon.translation.BubbleDetector
import mihon.translation.DetectorModel
import mihon.translation.DetectorVariant
import mihon.translation.MAX_CONTEXT_PAGES
import mihon.translation.PageTextRecognizer
import mihon.translation.PageTranslationRequest
import mihon.translation.SeriesMemoryRequest
import mihon.translation.TranslationClient
import mihon.translation.TranslationClientFactory
import mihon.translation.TranslationEffort
import mihon.translation.TranslationException
import mihon.translation.TranslationItem
import mihon.translation.TranslationModel
import mihon.translation.TranslationPreferences
import mihon.translation.analyzePage
import mihon.translation.buildContextualRequest
import mihon.translation.isScanCreditPage
import mihon.translation.translatePage
import mihon.translation.translationItems
import mihon.translation.updateSeriesMemory
import mihon.translation.withoutIgnoredTerms
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.model.Manga
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.util.plus

@Composable
fun SeriesTranslationTestScreen() {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<SeriesTranslationTestViewModel>()
    val state by viewModel.state.collectAsState()
    var pickingSeries by remember { mutableStateOf(false) }

    val pickPages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) viewModel.translatePages(uris)
    }

    Scaffold(
        topBar = {
            AppBar(
                title = SeriesTranslationTestRoute.TITLE,
                navigateUp = navigator::pop,
                scrollBehavior = it,
            )
        },
    ) { contentPadding ->
        LazyColumn(
            contentPadding = contentPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = "Pick a series from your library and the pages of one chapter in reading order. Each page " +
                        "is translated with the pages before it, the glossary and the summary, and kept for the next.",
                )
            }
            state.notice?.let { notice ->
                item { Text(text = notice, color = MaterialTheme.colorScheme.error) }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickingSeries = true }, enabled = !state.isWorking) {
                        Text(text = state.series?.title ?: "Choose a series")
                    }
                    OutlinedButton(onClick = { navigator.push(TranslationSettingsRoute) }) {
                        Text(text = "API key")
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = state.chapterInput,
                    onValueChange = viewModel::setChapter,
                    label = { Text(text = "Chapter number") },
                    singleLine = true,
                    enabled = !state.isWorking,
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Compare without context")
                        Text(
                            text = "Translates each page a second time without memory, which uses one more request.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(checked = state.compare, onCheckedChange = viewModel::setCompare, enabled = !state.isWorking)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            pickPages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        enabled = state.canTranslate,
                    ) {
                        Text(text = "Pick pages")
                    }
                    OutlinedButton(onClick = viewModel::updateMemory, enabled = state.canUpdateMemory) {
                        Text(text = "Update glossary and summary")
                    }
                }
            }
            state.series?.let { series ->
                item {
                    TextButton(onClick = { navigator.push(TranslationGlossaryRoute(series.id)) }) {
                        Text(text = "Open the glossary of ${series.title}")
                    }
                }
            }
            item {
                Text(
                    text = "Requests used here: ${state.requests}",
                    fontFamily = FontFamily.Monospace,
                )
            }
            state.progress?.let { progress ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = progress)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            state.error?.let { error ->
                item { Text(text = error, color = MaterialTheme.colorScheme.error) }
            }
            state.memoryUpdate?.let { update ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(text = "Glossary and summary updated", style = MaterialTheme.typography.titleSmall)
                        Text(text = "${update.savedTerms} terms added or changed")
                        Text(text = update.summary)
                    }
                }
            }
            items(state.pages) { page -> PageRow(page = page, compare = state.compare) }
        }
    }

    if (pickingSeries) {
        SeriesPickerDialog(
            library = state.library,
            onPick = {
                viewModel.setSeries(it)
                pickingSeries = false
            },
            onDismiss = { pickingSeries = false },
        )
    }
}

@Composable
private fun PageRow(page: SeriesPageResult, compare: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Page ${page.position.pageIndex + 1} (${page.contextPages} pages of context, " +
                "${page.glossaryTerms} glossary terms)",
            style = MaterialTheme.typography.titleSmall,
        )
        if (page.items.isEmpty()) Text(text = "No Korean or English text was read on this page.")
        page.items.forEach { item ->
            Column {
                Text(text = "${item.id} · ${item.sourceLanguage}: ${item.source}")
                Text(text = "With context: ${item.withContext}", color = MaterialTheme.colorScheme.primary)
                if (compare) {
                    Text(text = "Without context: ${item.withoutContext ?: "—"}")
                }
            }
        }
    }
}

@Composable
private fun SeriesPickerDialog(library: List<Manga>, onPick: (Manga) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Choose a series") },
        text = {
            if (library.isEmpty()) {
                Text(text = "Your library is empty. Add the series to the library first.")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(library, key = { it.id }) { manga ->
                        Text(
                            text = manga.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(manga) }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Close")
            }
        },
    )
}

@Immutable
data class SeriesItemResult(
    val id: String,
    val source: String,
    val sourceLanguage: String,
    val withContext: String,
    val withoutContext: String?,
)

@Immutable
data class SeriesPageResult(
    val position: PagePosition,
    val contextPages: Int,
    val glossaryTerms: Int,
    val items: List<SeriesItemResult>,
)

@Immutable
data class MemoryUpdateResult(
    val savedTerms: Int,
    val summary: String,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class SeriesTranslationTestViewModel(
    context: Context,
    private val detectorModel: DetectorModel,
    private val clientFactory: TranslationClientFactory,
    private val translationPreferences: TranslationPreferences,
    private val getFavorites: GetFavorites,
    private val getTranslatedPages: GetTranslatedPages,
    private val saveTranslatedPage: SaveTranslatedPage,
    private val getTranslationGlossary: GetTranslationGlossary,
    private val getSeriesSummary: GetSeriesSummary,
    private val applySeriesMemoryUpdate: ApplySeriesMemoryUpdate,
) : ViewModel() {

    @Immutable
    data class State(
        val library: List<Manga> = emptyList(),
        val series: Manga? = null,
        val chapterInput: String = "1",
        val compare: Boolean = false,
        val detectorReady: Boolean = false,
        val notice: String? = null,
        val isWorking: Boolean = false,
        val progress: String? = null,
        val error: String? = null,
        val pages: List<SeriesPageResult> = emptyList(),
        val memoryUpdate: MemoryUpdateResult? = null,
        val requests: Int = 0,
    ) {
        val chapterNumber: Double? get() = chapterInput.replace(',', '.').toDoubleOrNull()

        val canTranslate: Boolean
            get() = detectorReady && series != null && chapterNumber != null && !isWorking

        val canUpdateMemory: Boolean
            get() = series != null && chapterNumber != null && !isWorking
    }

    private val contentResolver = context.contentResolver
    private val recognizer = PageTextRecognizer()
    private var detector: BubbleDetector? = null

    val state: StateFlow<State>
        field = MutableStateFlow(State())

    init {
        viewModelScope.launch {
            val library = getFavorites.await().sortedBy { it.title.lowercase() }
            state.update { it.copy(library = library) }
        }
        viewModelScope.launch { loadDetector() }
    }

    private suspend fun loadDetector() {
        val variant = DetectorVariant.entries.firstOrNull { detectorModel.isDownloaded(it) }
        if (variant == null) {
            state.update {
                it.copy(notice = "Download the bubble detector model in Test translation (debug) first.")
            }
            return
        }
        if (!recognizer.isAvailable) {
            state.update { it.copy(notice = "This build has no OCR engine, so no text can be read.") }
            return
        }
        detector = withContext(Dispatchers.IO) { BubbleDetector(detectorModel.file(variant)) }
        state.update { it.copy(detectorReady = true) }
    }

    fun setSeries(manga: Manga) {
        state.update { it.copy(series = manga, pages = emptyList(), memoryUpdate = null, error = null) }
    }

    fun setChapter(input: String) {
        state.update { it.copy(chapterInput = input, pages = emptyList(), memoryUpdate = null) }
    }

    fun setCompare(compare: Boolean) {
        state.update { it.copy(compare = compare) }
    }

    fun translatePages(uris: List<Uri>) {
        val current = state.value
        val mangaId = current.series?.id ?: return
        val chapterNumber = current.chapterNumber ?: return
        val loadedDetector = detector ?: return
        state.update { it.copy(isWorking = true, error = null, memoryUpdate = null) }

        viewModelScope.launch {
            try {
                val model = translationPreferences.model.get()
                val effort = translationPreferences.effort.get()
                clientFactory.create(model.provider).use { client ->
                    val firstIndex = getTranslatedPages.chapter(mangaId, chapterNumber)
                        .maxOfOrNull { it.position.pageIndex + 1 } ?: 0
                    uris.forEachIndexed { offset, uri ->
                        val position = PagePosition(chapterNumber, firstIndex + offset)
                        state.update { it.copy(progress = "Page ${offset + 1} of ${uris.size}…") }
                        val page = translatePage(client, mangaId, position, uri, loadedDetector, model, effort)
                        state.update { it.copy(pages = it.pages + page) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationException) {
                state.update { it.copy(error = e.message) }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "Failed to translate the series pages: ${e::class.simpleName}" }
                state.update { it.copy(error = "Translation failed: ${e.message}") }
            }
            state.update { it.copy(isWorking = false, progress = null) }
        }
    }

    private suspend fun translatePage(
        client: TranslationClient,
        mangaId: Long,
        position: PagePosition,
        uri: Uri,
        loadedDetector: BubbleDetector,
        model: TranslationModel,
        effort: TranslationEffort,
    ): SeriesPageResult {
        val bitmap = decodePageImage(contentResolver, uri)
        val analysis = try {
            analyzePage(bitmap, loadedDetector, recognizer)
        } finally {
            bitmap.recycle()
        }
        val items = withoutIgnoredTerms(translationItems(analysis), translationPreferences.ignoredTerms(mangaId).get())
        if (items.isEmpty() || isScanCreditPage(items, isChapterEdge = false)) {
            return SeriesPageResult(position, 0, 0, emptyList())
        }

        val previousPages = getTranslatedPages.before(mangaId, position, MAX_CONTEXT_PAGES)
        val request = buildContextualRequest(
            items = items,
            previousPages = previousPages,
            glossary = getTranslationGlossary.await(mangaId),
            summary = getSeriesSummary.await(mangaId),
        )
        val result = client.translatePage(request, model, effort)
        countRequest()
        val withContext = result.translations
        val storyItems = items.filterNot { it.id in result.notStory }
        saveTranslatedPage.await(mangaId, position, storyItems.toTranslatedTexts(withContext))

        val withoutContext = if (state.value.compare) {
            client.translatePage(PageTranslationRequest(items), model, effort).translations.also { countRequest() }
        } else {
            null
        }

        return SeriesPageResult(
            position = position,
            contextPages = request.context.size,
            glossaryTerms = request.glossary.size,
            items = items.map { item ->
                SeriesItemResult(
                    id = if (item.id in result.notStory) "${item.id} (not story)" else item.id,
                    source = item.sourceText,
                    sourceLanguage = item.sourceLanguage.name,
                    withContext = withContext.getValue(item.id),
                    withoutContext = withoutContext?.get(item.id),
                )
            },
        )
    }

    fun updateMemory() {
        val current = state.value
        val mangaId = current.series?.id ?: return
        val chapterNumber = current.chapterNumber ?: return
        state.update { it.copy(isWorking = true, error = null, progress = "Reading the chapter…") }

        viewModelScope.launch {
            try {
                val pages = getTranslatedPages.chapter(mangaId, chapterNumber)
                if (pages.isEmpty()) throw TranslationException("Translate some pages of this chapter first.")
                val model = translationPreferences.model.get()
                val request = SeriesMemoryRequest(
                    chapterNumber = chapterNumber,
                    pages = pages,
                    glossary = getTranslationGlossary.await(mangaId),
                    summary = getSeriesSummary.await(mangaId)?.summary.orEmpty(),
                )
                val result = clientFactory.create(model.provider).use { client ->
                    client.updateSeriesMemory(request, model, translationPreferences.effort.get())
                }
                countRequest()
                val savedTerms = applySeriesMemoryUpdate.await(
                    mangaId = mangaId,
                    suggestions = result.update.suggestions,
                    summary = result.update.summary,
                    throughChapter = chapterNumber,
                )
                state.update { it.copy(memoryUpdate = MemoryUpdateResult(savedTerms, result.update.summary)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationException) {
                state.update { it.copy(error = e.message) }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "Failed to update the series memory: ${e::class.simpleName}" }
                state.update { it.copy(error = "Update failed: ${e.message}") }
            }
            state.update { it.copy(isWorking = false, progress = null) }
        }
    }

    private fun countRequest() {
        state.update { it.copy(requests = it.requests + 1) }
    }

    override fun onCleared() {
        detector?.close()
        recognizer.close()
    }
}

private fun List<TranslationItem>.toTranslatedTexts(translations: Map<String, String>) = map { item ->
    TranslatedText(
        itemId = item.id,
        readingOrder = item.readingOrder,
        sourceText = item.sourceText,
        sourceLanguage = item.sourceLanguage.name,
        translation = translations.getValue(item.id),
    )
}
