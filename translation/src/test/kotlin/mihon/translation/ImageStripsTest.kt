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
    fun `stretches a strip rather than adding a short one`() {
        splitIntoStrips(2340) shouldContainExactly listOf(Strip(0, 2340))
        splitIntoStrips(2500) shouldContainExactly listOf(Strip(0, 2500))
        splitIntoStrips(2600) shouldContainExactly listOf(Strip(0, 2000), Strip(1900, 2600))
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

    @Test
    fun `joins the two halves of a bubble cut by the strips' edge`() {
        val upperStrip = Strip(0, 2000)
        val lowerStrip = Strip(1900, 2340)
        val upperHalf = DetectedRegion(BoundingBox(200f, 1780f, 800f, 1998f), RegionKind.Bubble, 0.85f)
        val lowerHalf = DetectedRegion(BoundingBox(205f, 1902f, 805f, 2150f), RegionKind.Bubble, 0.98f)
        val other = DetectedRegion(BoundingBox(300f, 100f, 700f, 400f), RegionKind.Bubble, 0.9f)

        stitchStripRegions(
            listOf(upperStrip to listOf(other, upperHalf), lowerStrip to listOf(lowerHalf)),
        ) shouldContainExactlyInAnyOrder listOf(
            other,
            DetectedRegion(BoundingBox(200f, 1780f, 805f, 2150f), RegionKind.Bubble, 0.98f),
        )
    }

    @Test
    fun `keeps neighbouring bubbles apart when neither is cut`() {
        val upperStrip = Strip(0, 2000)
        val lowerStrip = Strip(1900, 3900)
        val upper = DetectedRegion(BoundingBox(200f, 1700f, 800f, 1950f), RegionKind.Bubble, 0.9f)
        val lower = DetectedRegion(BoundingBox(200f, 1960f, 800f, 2200f), RegionKind.Bubble, 0.9f)
        val besideCut = DetectedRegion(BoundingBox(0f, 1901f, 100f, 2100f), RegionKind.Bubble, 0.9f)

        stitchStripRegions(
            listOf(upperStrip to listOf(upper), lowerStrip to listOf(lower, besideCut)),
        ) shouldContainExactlyInAnyOrder listOf(upper, lower, besideCut)
    }
}
