package eu.kanade.presentation.more.settings.screen.debug

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import mihon.core.navigation.TranslationDebugRoute
import mihon.core.navigation.TranslationSettingsRoute
import mihon.translation.AnalyzedRegion
import mihon.translation.BubbleDetector
import mihon.translation.DetectorModel
import mihon.translation.DetectorVariant
import mihon.translation.PageAnalysis
import mihon.translation.PageTextRecognizer
import mihon.translation.PageTranslationRequest
import mihon.translation.PageTranslationResult
import mihon.translation.RegionKind
import mihon.translation.TranslationClientFactory
import mihon.translation.TranslationException
import mihon.translation.TranslationPreferences
import mihon.translation.TranslationProvider
import mihon.translation.analyzePage
import mihon.translation.translatePage
import mihon.translation.translationItems
import tachiyomi.core.common.util.system.logcat
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.util.plus
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.measureTimedValue

// Webtoon pages come up to tens of thousands of pixels tall, and Android refuses to draw bitmaps
// much over 100 MB, so large picks are decoded at a lower resolution.
private const val MAX_PAGE_WIDTH = 1600
private const val MAX_PAGE_PIXELS = 20_000_000

@Composable
fun TranslationDebugScreen() {
    val navigator = LocalNavigator.current
    val viewModel = metroViewModel<TranslationDebugViewModel>()
    val state by viewModel.state.collectAsState()

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.analyze(uri)
    }

    Scaffold(
        topBar = {
            AppBar(
                title = TranslationDebugRoute.TITLE,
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
                ModelSection(
                    variant = state.variant,
                    model = state.model,
                    canSwitch =
                    !state.isAnalyzing && (state.model == ModelState.Ready || state.model == ModelState.Missing),
                    onSelect = viewModel::selectVariant,
                    onDownload = viewModel::downloadModel,
                )
            }
            item {
                OutlinedButton(onClick = { navigator.push(SeriesTranslationTestRoute) }) {
                    Text(text = "Test several pages of a series")
                }
            }
            if (!state.ocrAvailable) {
                item {
                    Text(
                        text = "This build has no OCR engine, as ML Kit isn't open source, so only the " +
                            "regions are found and no text is read.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            item {
                Button(
                    onClick = {
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = state.model == ModelState.Ready && !state.isAnalyzing,
                ) {
                    Text(text = "Pick an image")
                }
            }
            if (state.isAnalyzing) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }
            state.error?.let { error ->
                item { Text(text = error, color = MaterialTheme.colorScheme.error) }
            }
            val result = state.result
            if (result != null) {
                item { TimingsText(result) }
                item {
                    TranslationSection(
                        translation = state.translation,
                        hasItems = translationItems(result.analysis).isNotEmpty(),
                        onTranslate = viewModel::translate,
                        onOpenSettings = { navigator.push(TranslationSettingsRoute) },
                    )
                }
                item { AnnotatedPage(result) }
                itemsIndexed(result.analysis.regions) { index, region ->
                    RegionText(
                        number = index + 1,
                        region = region,
                        translations = state.translation.result?.translations.orEmpty(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelSection(
    variant: DetectorVariant,
    model: ModelState,
    canSwitch: Boolean,
    onSelect: (DetectorVariant) -> Unit,
    onDownload: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DetectorVariant.entries.forEach { entry ->
                FilterChip(
                    selected = entry == variant,
                    onClick = { onSelect(entry) },
                    label = { Text(text = "${entry.name} (${entry.sizeBytes / 1_000_000} MB)") },
                    enabled = canSwitch,
                )
            }
        }
        when (model) {
            ModelState.Missing -> {
                Text(text = "The bubble detector model is downloaded on first use.")
                Button(onClick = onDownload) {
                    Text(text = "Download the model")
                }
            }
            is ModelState.Downloading -> {
                Text(text = "Downloading the model… ${(model.progress * 100).toInt()}%")
                LinearProgressIndicator(progress = { model.progress }, modifier = Modifier.fillMaxWidth())
            }
            ModelState.Loading -> Text(text = "Loading the model…")
            ModelState.Ready -> Text(text = "The model is ready.")
        }
    }
}

@Composable
private fun TranslationSection(
    translation: TranslationState,
    hasItems: Boolean,
    onTranslate: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onTranslate, enabled = hasItems && !translation.isTranslating) {
                Text(text = "Translate to Portuguese")
            }
            OutlinedButton(onClick = onOpenSettings) {
                Text(text = "API key")
            }
        }
        if (!hasItems) Text(text = "No Korean or English text was read on this page.")
        if (translation.isTranslating) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        translation.error?.let { Text(text = it, color = MaterialTheme.colorScheme.error) }
        translation.result?.let { result ->
            val usage = result.usage
            Text(
                text = buildString {
                    appendLine("Provider: ${result.provider.label}")
                    appendLine("Model: ${result.modelId}")
                    appendLine("Input tokens: ${usage.inputTokens}")
                    appendLine("Cache write / read: ${usage.cacheWriteTokens} / ${usage.cacheReadTokens}")
                    appendLine("Output tokens: ${usage.outputTokens}")
                    appendLine("Time: ${translation.duration?.inWholeMilliseconds} ms")
                    append("Cost: ")
                    append(
                        when {
                            result.provider == TranslationProvider.Gemini -> "free (Gemini free tier)"
                            result.costUsd != null -> "US$ %.4f".format(Locale.ROOT, result.costUsd)
                            else -> "unknown"
                        },
                    )
                },
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun TimingsText(result: AnalysisResult) {
    val timings = result.analysis.timings
    val total = result.decodeTime + timings.detection + timings.ocr + timings.grouping
    Text(
        text = buildString {
            appendLine("Page: ${result.analysis.width} × ${result.analysis.height} px")
            appendLine("Regions: ${result.analysis.regions.size}")
            appendLine("Decoding: ${result.decodeTime.inWholeMilliseconds} ms")
            appendLine("Detection: ${timings.detection.inWholeMilliseconds} ms")
            appendLine("OCR: ${timings.ocr.inWholeMilliseconds} ms")
            appendLine("Grouping: ${timings.grouping.inWholeMilliseconds} ms")
            append("Total: ${total.inWholeMilliseconds} ms")
        },
        fontFamily = FontFamily.Monospace,
    )
}

@Composable
private fun AnnotatedPage(result: AnalysisResult) {
    val textMeasurer = rememberTextMeasurer()
    val analysis = result.analysis
    val labelStyle = TextStyle(color = Color.White, background = Color.Black, fontSize = 12.sp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(analysis.width.toFloat() / analysis.height),
    ) {
        Image(
            bitmap = result.page,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.matchParentSize(),
        )
        Canvas(modifier = Modifier.matchParentSize()) {
            val scale = size.width / analysis.width
            analysis.regions.forEachIndexed { index, analyzed ->
                val box = analyzed.region.box
                val topLeft = Offset(box.left * scale, box.top * scale)
                drawRect(
                    color = analyzed.region.kind.color,
                    topLeft = topLeft,
                    size = Size(box.width * scale, box.height * scale),
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawText(
                    textMeasurer = textMeasurer,
                    text = "${index + 1}",
                    topLeft = topLeft,
                    style = labelStyle,
                )
            }
        }
    }
}

@Composable
private fun RegionText(number: Int, region: AnalyzedRegion, translations: Map<String, String>) {
    Column {
        Text(
            text = buildString {
                append("$number. ${region.region.kind} (${"%.2f".format(Locale.ROOT, region.region.score)})")
                if (region.isTitle) append(", title")
            },
            style = MaterialTheme.typography.titleSmall,
            color = region.region.kind.color,
        )
        if (region.groups.isEmpty()) {
            Text(text = "No text read", style = MaterialTheme.typography.bodySmall)
        }
        region.groups.forEachIndexed { groupIndex, group ->
            Text(text = "${group.language ?: "Noise"}: ${group.text}")
            translations["r${number}g${groupIndex + 1}"]?.let { translated ->
                Text(text = "Portuguese: $translated", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private val RegionKind.color: Color
    get() = when (this) {
        RegionKind.Bubble -> Color(0xFF2E7D32)
        RegionKind.TextInBubble -> Color(0xFF1565C0)
        RegionKind.FreeText -> Color(0xFFEF6C00)
        RegionKind.TextCluster -> Color(0xFFC2185B)
    }

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val progress: Float) : ModelState
    data object Loading : ModelState
    data object Ready : ModelState
}

@Immutable
data class TranslationState(
    val isTranslating: Boolean = false,
    val result: PageTranslationResult? = null,
    val duration: Duration? = null,
    val error: String? = null,
)

@Immutable
data class AnalysisResult(
    val page: ImageBitmap,
    val decodeTime: Duration,
    val analysis: PageAnalysis,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class TranslationDebugViewModel(
    context: Context,
    private val detectorModel: DetectorModel,
    private val clientFactory: TranslationClientFactory,
    private val translationPreferences: TranslationPreferences,
) : ViewModel() {

    private val contentResolver = context.contentResolver

    @Immutable
    data class State(
        val variant: DetectorVariant,
        val model: ModelState,
        val ocrAvailable: Boolean,
        val isAnalyzing: Boolean = false,
        val result: AnalysisResult? = null,
        val error: String? = null,
        val translation: TranslationState = TranslationState(),
    )

    private val recognizer = PageTextRecognizer()
    private var detector: BubbleDetector? = null

    val state: StateFlow<State>
        field = MutableStateFlow(
            State(
                variant = DetectorVariant.Int8,
                model = ModelState.Missing,
                ocrAvailable = recognizer.isAvailable,
            ),
        )

    init {
        selectVariant(DetectorVariant.Int8)
    }

    fun selectVariant(variant: DetectorVariant) {
        detector?.close()
        detector = null
        state.update { it.copy(variant = variant, model = ModelState.Missing, result = null, error = null) }
        if (detectorModel.isDownloaded(variant)) viewModelScope.launch { loadDetector(variant) }
    }

    fun downloadModel() {
        val variant = state.value.variant
        state.update { it.copy(model = ModelState.Downloading(0f), error = null) }
        viewModelScope.launch {
            try {
                detectorModel.download(variant) { progress ->
                    state.update { it.copy(model = ModelState.Downloading(progress)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to download the detector model" }
                state.update { it.copy(model = ModelState.Missing, error = "Download failed: ${e.message}") }
                return@launch
            }
            loadDetector(variant)
        }
    }

    private suspend fun loadDetector(variant: DetectorVariant) {
        state.update { it.copy(model = ModelState.Loading) }
        detector = withContext(Dispatchers.IO) { BubbleDetector(detectorModel.file(variant)) }
        state.update { it.copy(model = ModelState.Ready) }
    }

    fun analyze(uri: Uri) {
        val loadedDetector = detector ?: return
        state.update {
            it.copy(isAnalyzing = true, error = null, result = null, translation = TranslationState())
        }
        viewModelScope.launch {
            try {
                val (page, decodeTime) = measureTimedValue { decodePageImage(contentResolver, uri) }
                val analysis = analyzePage(page, loadedDetector, recognizer)
                val result = AnalysisResult(page.asImageBitmap(), decodeTime, analysis)
                state.update { it.copy(isAnalyzing = false, result = result) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to analyze the page" }
                state.update { it.copy(isAnalyzing = false, error = "Analysis failed: ${e.message}") }
            }
        }
    }

    fun translate() {
        val analysis = state.value.result?.analysis ?: return
        state.update { it.copy(translation = TranslationState(isTranslating = true)) }
        viewModelScope.launch {
            val translation = try {
                val model = translationPreferences.model.get()
                val request = PageTranslationRequest(items = translationItems(analysis))
                val (result, duration) = measureTimedValue {
                    clientFactory.create(model.provider).use { client ->
                        client.translatePage(
                            request = request,
                            model = model,
                            effort = translationPreferences.effort.get(),
                        )
                    }
                }
                TranslationState(result = result, duration = duration)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TranslationException) {
                TranslationState(error = e.message)
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "Failed to translate the page: ${e::class.simpleName}" }
                TranslationState(error = "Translation failed: ${e.message}")
            }
            state.update { it.copy(translation = translation) }
        }
    }

    override fun onCleared() {
        detector?.close()
        recognizer.close()
    }
}

/** Decodes a picked page, at a lower resolution when it's too large to draw. */
internal suspend fun decodePageImage(contentResolver: ContentResolver, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
    fun open() = contentResolver.openInputStream(uri) ?: error("The image couldn't be opened")

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }

    var sampleSize = 1
    while (
        bounds.outWidth / sampleSize > MAX_PAGE_WIDTH ||
        bounds.outWidth.toLong() * bounds.outHeight / (sampleSize * sampleSize) > MAX_PAGE_PIXELS
    ) {
        sampleSize *= 2
    }

    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    open().use { BitmapFactory.decodeStream(it, null, options) } ?: error("The image couldn't be decoded")
}
