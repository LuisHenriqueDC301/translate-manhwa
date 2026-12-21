package mihon.translation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import androidx.core.graphics.scale
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Runs ogkalu/comic-text-and-bubble-detector, an RT-DETR-v2 model, with ONNX Runtime. */
class BubbleDetector(modelFile: File) : AutoCloseable {

    private val environment = OrtEnvironment.getEnvironment()
    private val session = environment.createSession(modelFile.path, OrtSession.SessionOptions())

    /** Finds the regions in [strip], a band of the page starting [offsetY] pixels from its top. */
    fun detect(strip: Bitmap, offsetY: Int): List<DetectedRegion> {
        val square = strip.scale(DETECTOR_INPUT_SIZE, DETECTOR_INPUT_SIZE)
        val pixels = IntArray(DETECTOR_INPUT_SIZE * DETECTOR_INPUT_SIZE)
        square.getPixels(pixels, 0, DETECTOR_INPUT_SIZE, 0, 0, DETECTOR_INPUT_SIZE, DETECTOR_INPUT_SIZE)
        if (square !== strip) square.recycle()

        val inputShape = longArrayOf(1, 3, DETECTOR_INPUT_SIZE.toLong(), DETECTOR_INPUT_SIZE.toLong())
        val stripSize = longArrayOf(strip.width.toLong(), strip.height.toLong())
        OnnxTensor.createTensor(
            environment,
            FloatBuffer.wrap(pixelsToDetectorInput(pixels)),
            inputShape,
        ).use { images ->
            OnnxTensor.createTensor(environment, LongBuffer.wrap(stripSize), longArrayOf(1, 2)).use { sizes ->
                session.run(mapOf("images" to images, "orig_target_sizes" to sizes)).use { result ->
                    val labels = (result.get("labels").get() as OnnxTensor).longBuffer
                    val boxes = (result.get("boxes").get() as OnnxTensor).floatBuffer
                    val scores = (result.get("scores").get() as OnnxTensor).floatBuffer
                    return parseDetections(
                        labels = LongArray(labels.remaining()).also(labels::get),
                        boxes = FloatArray(boxes.remaining()).also(boxes::get),
                        scores = FloatArray(scores.remaining()).also(scores::get),
                        offsetY = offsetY.toFloat(),
                    )
                }
            }
        }
    }

    override fun close() {
        session.close()
    }
}
