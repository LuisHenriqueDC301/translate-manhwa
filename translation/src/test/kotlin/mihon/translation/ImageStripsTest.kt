package mihon.translation

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import org.junit.jupiter.api.Test

class ImageStripsTest {

    @Test
    fun `keeps a short page whole`() {
        splitIntoStrips(1500) shouldContainExactly listOf(Strip(0, 1500))
        splitIntoStrips(2000) shouldContainExactly listOf(Strip(0, 2000))
    }

    @Test
    fun `splits a tall page into overlapping strips that reach the bottom`() {
        splitIntoStrips(5000) shouldContainExactly listOf(
            Strip(0, 2000),
            Strip(1900, 3900),
            Strip(3800, 5000),
        )
    }

    @Test
    fun `does not leave a sliver strip when the page ends on a cut`() {
        splitIntoStrips(3900) shouldContainExactly listOf(Strip(0, 2000), Strip(1900, 3900))
    }

    @Test
    fun `removes a bubble found in two strips, keeping the best score`() {
        val inFirstStrip = DetectedRegion(BoundingBox(100f, 1850f, 400f, 2000f), RegionKind.Bubble, 0.7f)
        val inSecondStrip = DetectedRegion(BoundingBox(100f, 1860f, 400f, 2010f), RegionKind.Bubble, 0.9f)
        val elsewhere = DetectedRegion(BoundingBox(100f, 100f, 400f, 300f), RegionKind.Bubble, 0.5f)

        removeDuplicateRegions(listOf(inFirstStrip, inSecondStrip, elsewhere)) shouldContainExactlyInAnyOrder
            listOf(inSecondStrip, elsewhere)
    }

    @Test
    fun `keeps overlapping regions of different kinds`() {
        val bubble = DetectedRegion(BoundingBox(0f, 0f, 100f, 100f), RegionKind.Bubble, 0.9f)
        val text = DetectedRegion(BoundingBox(0f, 0f, 100f, 90f), RegionKind.TextInBubble, 0.8f)

        removeDuplicateRegions(listOf(bubble, text)) shouldContainExactlyInAnyOrder listOf(bubble, text)
    }
}
