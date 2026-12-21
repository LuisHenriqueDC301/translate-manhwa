package mihon.translation

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DetectorOutputTest {

    @Test
    fun `maps labels to kinds and moves boxes by the strip offset`() {
        val regions = parseDetections(
            labels = longArrayOf(0, 1, 2),
            boxes = floatArrayOf(
                10f, 20f, 110f, 220f,
                30f, 40f, 90f, 80f,
                5f, 5f, 50f, 50f,
            ),
            scores = floatArrayOf(0.9f, 0.8f, 0.7f),
            offsetY = 1000f,
        )

        regions shouldContainExactly listOf(
            DetectedRegion(BoundingBox(10f, 1020f, 110f, 1220f), RegionKind.Bubble, 0.9f),
            DetectedRegion(BoundingBox(30f, 1040f, 90f, 1080f), RegionKind.TextInBubble, 0.8f),
            DetectedRegion(BoundingBox(5f, 1005f, 50f, 1050f), RegionKind.FreeText, 0.7f),
        )
    }

    @Test
    fun `drops low scores, with a stricter bar for free text`() {
        val regions = parseDetections(
            labels = longArrayOf(0, 1, 2, 2),
            boxes = FloatArray(16) { if (it % 4 < 2) 0f else 10f },
            scores = floatArrayOf(0.34f, 0.35f, 0.59f, 0.6f),
            offsetY = 0f,
        )

        regions.map { it.kind to it.score } shouldContainExactly listOf(
            RegionKind.TextInBubble to 0.35f,
            RegionKind.FreeText to 0.6f,
        )
    }

    @Test
    fun `drops unknown labels and empty boxes`() {
        val regions = parseDetections(
            labels = longArrayOf(3, 7, 0),
            boxes = floatArrayOf(
                0f, 0f, 10f, 10f,
                0f, 0f, 10f, 10f,
                10f, 10f, 10f, 30f,
            ),
            scores = floatArrayOf(0.9f, 0.9f, 0.9f),
            offsetY = 0f,
        )

        regions.shouldBeEmpty()
    }

    @Test
    fun `lays out pixels as planar RGB from 0 to 1`() {
        val planeSize = DETECTOR_INPUT_SIZE * DETECTOR_INPUT_SIZE
        val pixels = IntArray(planeSize) { 0xFF000000.toInt() }
        pixels[1] = 0xFFFF8000.toInt()

        val input = pixelsToDetectorInput(pixels)

        input.size shouldBe planeSize * 3
        input[1] shouldBe 1f
        input[planeSize + 1] shouldBe 128 / 255f
        input[planeSize * 2 + 1] shouldBe 0f
        input[0] shouldBe 0f
    }
}
