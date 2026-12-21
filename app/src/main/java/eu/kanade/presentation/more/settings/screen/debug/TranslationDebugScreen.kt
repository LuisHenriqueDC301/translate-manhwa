package eu.kanade.presentation.more.settings.screen.debug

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import mihon.core.navigation.TranslationDebugRoute
import mihon.translation.AnalyzedRegion
import mihon.translation.BubbleDetector
import mihon.translation.DetectorModel
import mihon.translation.MODEL_SIZE_BYTES
import mihon.translation.PageAnalysis
import mihon.translation.PageTextRecognizer
import mihon.translation.RegionKind
import mihon.translation.analyzePage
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
                    model = state.model,
                    onDownload = viewModel::downloadModel,
                )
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
                item { AnnotatedPage(result) }
                itemsIndexed(result.analysis.regions) { index, region ->
                    RegionText(number = index + 1, region = region)
                }
            }
        }
    }
}

@Composable
private fun ModelSection(model: ModelState, onDownload: () -> Unit) {
    when (model) {
        ModelState.Missing -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "The bubble detector model (${MODEL_SIZE_BYTES / 1_000_000} MB) is downloaded on first use.")
            Button(onClick = onDownload) {
                Text(text = "Download the model")
            }
        }
        is ModelState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "Downloading the model… ${(model.progress * 100).toInt()}%")
            LinearProgressIndicator(progress = { model.progress }, modifier = Modifier.fillMaxWidth())
        }
        ModelState.Loading -> Text(text = "Loading the model…")
        ModelState.Ready -> Text(text = "The model is ready.")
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
private fun RegionText(number: Int, region: AnalyzedRegion) {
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
        region.groups.forEach { group ->
            Text(text = "${group.language ?: "Noise"}: ${group.text}")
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
) : ViewModel() {

    private val contentResolver = context.contentResolver

    @Immutable
    data class State(
        val model: ModelState,
        val ocrAvailable: Boolean,
        val isAnalyzing: Boolean = false,
        val result: AnalysisResult? = null,
        val error: String? = null,
    )

    private val recognizer = PageTextRecognizer()
    private var detector: BubbleDetector? = null

    val state: StateFlow<State>
        field = MutableStateFlow(
            State(
                model = if (detectorModel.isDownloaded) ModelState.Loading else ModelState.Missing,
                ocrAvailable = recognizer.isAvailable,
            ),
        )

    init {
        if (detectorModel.isDownloaded) viewModelScope.launch { loadDetector() }
    }

    fun downloadModel() {
        state.update { it.copy(model = ModelState.Downloading(0f), error = null) }
        viewModelScope.launch {
            try {
                detectorModel.download { progress ->
                    state.update { it.copy(model = ModelState.Downloading(progress)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to download the detector model" }
                state.update { it.copy(model = ModelState.Missing, error = "Download failed: ${e.message}") }
                return@launch
            }
            loadDetector()
        }
    }

    private suspend fun loadDetector() {
        state.update { it.copy(model = ModelState.Loading) }
        detector = withContext(Dispatchers.IO) { BubbleDetector(detectorModel.file) }
        state.update { it.copy(model = ModelState.Ready) }
    }

    fun analyze(uri: Uri) {
        val loadedDetector = detector ?: return
        state.update { it.copy(isAnalyzing = true, error = null, result = null) }
        viewModelScope.launch {
            try {
                val (page, decodeTime) = measureTimedValue { decodePage(uri) }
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

    private suspend fun decodePage(uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openImage(uri).use { BitmapFactory.decodeStream(it, null, bounds) }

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
        openImage(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("The image couldn't be decoded")
    }

    private fun openImage(uri: Uri) = contentResolver.openInputStream(uri)
        ?: error("The image couldn't be opened")

    override fun onCleared() {
        detector?.close()
        recognizer.close()
    }
}
