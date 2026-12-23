package eu.kanade.tachiyomi.ui.reader.translation

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.system.dpToPx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR

/**
 * The image a viewer shows for [page]: its translation once it's drawn, unless translation is off or
 * the reader asked for the originals, and [original] otherwise. Handing the page in is what starts its
 * translation, so it's done again whenever the series is turned on.
 */
fun ReaderPageTranslator.displayedImages(page: ReaderPage, original: ByteArray): Flow<ByteArray> {
    return combine(enabled, showOriginal, status(page)) { isEnabled, showingOriginal, status ->
        if (isEnabled) submit(page, original)
        (status as? PageTranslationStatus.Done)?.image?.takeIf { isEnabled && !showingOriginal }
    }
        .distinctUntilChanged()
        .map { image -> image?.let { withContext(Dispatchers.IO) { it.readBytes() } } ?: original }
}

/** What the badge in a page's corner says, or null to hide it. */
fun ReaderPageTranslator.badgeStates(page: ReaderPage): Flow<PageTranslationStatus?> {
    return combine(enabled, showOriginal, status(page)) { isEnabled, showingOriginal, status ->
        status.takeIf { isEnabled && !showingOriginal }
    }.distinctUntilChanged()
}

/** A small label in the corner of a page that says how its translation is going. */
class TranslationBadge(context: Context) : AppCompatTextView(context) {

    init {
        setTextColor(Color.WHITE)
        textSize = 11f
        setPadding(6.dpToPx, 2.dpToPx, 6.dpToPx, 2.dpToPx)
        setBackgroundColor(Color.argb(150, 0, 0, 0))
        isVisible = false
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply {
            topMargin = 8.dpToPx
            marginEnd = 8.dpToPx
        }
    }

    fun bind(status: PageTranslationStatus?) {
        val label = when (status) {
            PageTranslationStatus.Waiting, PageTranslationStatus.Working ->
                context.stringResource(MR.strings.translation_status_working)
            is PageTranslationStatus.Done -> context.stringResource(MR.strings.translation_status_done)
            is PageTranslationStatus.Failed -> context.stringResource(MR.strings.translation_status_failed)
            PageTranslationStatus.NoText, PageTranslationStatus.None, null -> null
        }
        text = label
        isVisible = label != null
    }
}
