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
private const val MODEL_URL =
    "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/$MODEL_REVISION/detector.onnx"
private const val MODEL_SHA256 = "065744e91c0594ad8663aa8b870ce3fb27222942eded5a3cc388ce23421bd195"
const val MODEL_SIZE_BYTES = 168_481_531L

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

    val file = File(directory, "detector-$MODEL_REVISION.onnx")

    val isDownloaded: Boolean get() = file.exists()

    /** Downloads the model unless it's there, reporting the share done from 0 to 1. */
    suspend fun download(onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (isDownloaded) return@withContext
        directory.mkdirs()
        val partFile = File(directory, file.name + ".part")
        partFile.delete()

        val listener = object : ProgressListener {
            override fun update(bytesRead: Long, contentLength: Long, done: Boolean) {
                onProgress(bytesRead.toFloat() / MODEL_SIZE_BYTES)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            networkHelper.client.newCachelessCallWithProgress(GET(MODEL_URL), listener)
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
            if (sha256 != MODEL_SHA256) {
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
