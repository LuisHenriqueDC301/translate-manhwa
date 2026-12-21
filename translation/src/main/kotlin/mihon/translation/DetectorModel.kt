package mihon.translation

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.ProgressListener
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.newCachelessCallWithProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

private const val MODEL_REVISION = "4269a0e53d40419f4746e8b3e30ae7faef3a26c6"

/**
 * Builds of ogkalu/comic-text-and-bubble-detector at one revision. The int8 build is the original
 * with its weights quantized, published on this fork's releases, a quarter of the original's size.
 */
enum class DetectorVariant(
    val fileName: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
) {
    Int8(
        fileName = "detector-$MODEL_REVISION-int8.onnx",
        url = "https://github.com/LuisHenriqueDC301/translate-manhwa/releases/download/models-1/detector-int8.onnx",
        sha256 = "08cf35ae6dd5528467fc2410be87ab8385b43d0575a729f5ce5c238ef94373a7",
        sizeBytes = 43_839_319L,
    ),
    Original(
        fileName = "detector-$MODEL_REVISION.onnx",
        url = "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/$MODEL_REVISION/detector.onnx",
        sha256 = "065744e91c0594ad8663aa8b870ce3fb27222942eded5a3cc388ce23421bd195",
        sizeBytes = 168_481_531L,
    ),
}

/**
 * The bubble detector model, which is too large to ship in the APK, so it's downloaded on first use
 * from a fixed revision and kept only if its SHA-256 matches.
 */
@Inject
@SingleIn(AppScope::class)
class DetectorModel(
    context: Context,
    private val networkHelper: NetworkHelper,
) {
    private val directory = File(context.filesDir, "translation")

    fun file(variant: DetectorVariant) = File(directory, variant.fileName)

    fun isDownloaded(variant: DetectorVariant): Boolean = file(variant).exists()

    /** Downloads [variant] unless it's there, reporting the share done from 0 to 1. */
    suspend fun download(variant: DetectorVariant, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val file = file(variant)
        if (file.exists()) return@withContext
        directory.mkdirs()
        val partFile = File(directory, file.name + ".part")
        partFile.delete()

        val listener = object : ProgressListener {
            override fun update(bytesRead: Long, contentLength: Long, done: Boolean) {
                onProgress(bytesRead.toFloat() / variant.sizeBytes)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            networkHelper.client.newCachelessCallWithProgress(GET(variant.url), listener)
                .awaitSuccess()
                .use { response ->
                    response.body.byteStream().use { input ->
                        partFile.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                digest.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                }

            val sha256 = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
            if (sha256 != variant.sha256) {
                throw IOException("Detector model checksum mismatch: $sha256")
            }
            if (!partFile.renameTo(file)) {
                throw IOException("Couldn't move the detector model into place")
            }
        } finally {
            partFile.delete()
        }
    }
}
