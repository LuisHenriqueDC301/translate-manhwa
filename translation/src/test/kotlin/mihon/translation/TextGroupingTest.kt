package mihon.translation

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TextGroupingTest {

    private fun line(text: String, left: Float, top: Float, right: Float, bottom: Float) =
        TextLine(BoundingBox(left, top, right, bottom), text, confidence = 0.9f)

    @Test
    fun `clusters lines that sit close above each other`() {
        val first = line("안녕하세요,", 100f, 100f, 300f, 130f)
        val second = line("친구야!", 120f, 140f, 280f, 170f)
        val farBelow = line("어디 가?", 100f, 400f, 250f, 430f)

        clusterLines(listOf(farBelow, second, first)) shouldContainExactly listOf(
            listOf(first, second),
            listOf(farBelow),
        )
    }

    @Test
    fun `does not cluster lines far apart sideways`() {
        val left = line("왼쪽", 0f, 100f, 100f, 130f)
        val right = line("오른쪽", 400f, 110f, 500f, 140f)

        clusterLines(listOf(left, right)) shouldHaveSize 2
    }

    @Test
    fun `splits a region into speech boxes by gap and sideways shift`() {
        val first = line("첫 번째 줄", 100f, 0f, 300f, 30f)
        val second = line("두 번째 줄", 110f, 35f, 290f, 65f)
        val shiftedAfterGap = line("다른 상자", 200f, 120f, 400f, 150f)
        val farSideways = line("옆 상자", 500f, 152f, 700f, 182f)

        splitIntoGroups(listOf(farSideways, first, shiftedAfterGap, second)) shouldContainExactly listOf(
            listOf(first, second),
            listOf(shiftedAfterGap),
            listOf(farSideways),
        )
    }

    @Test
    fun `keeps lines of one message together across a gap without a shift`() {
        val first = line("알림", 100f, 0f, 300f, 30f)
        val second = line("새 메시지", 100f, 80f, 300f, 110f)

        splitIntoGroups(listOf(first, second)) shouldHaveSize 1
    }

    @Test
    fun `tells sound effects from short dialogue`() {
        isSoundEffect(line("쾅", 0f, 0f, 120f, 150f)) shouldBe true
        isSoundEffect(line("쾅쾅", 0f, 0f, 220f, 250f)) shouldBe true
        isSoundEffect(line("뭐?", 0f, 0f, 60f, 40f)) shouldBe false
        isSoundEffect(line("바로", 0f, 0f, 80f, 150f)) shouldBe false
    }

    @Test
    fun `tells title lettering from dialogue`() {
        isTitleText(listOf(line("제", 0f, 0f, 80f, 90f), line("목", 0f, 100f, 80f, 190f))) shouldBe true
        isTitleText(listOf(line("이건 대사야", 0f, 0f, 300f, 90f))) shouldBe false
        isTitleText(emptyList()) shouldBe false
    }

    @Test
    fun `puts lines into the smallest region around them, in reading order`() {
        val bubble = DetectedRegion(BoundingBox(0f, 500f, 400f, 800f), RegionKind.Bubble, 0.9f)
        val freeText = DetectedRegion(BoundingBox(0f, 0f, 400f, 100f), RegionKind.FreeText, 0.8f)
        val bubbleLine = line("안녕하세요", 50f, 600f, 350f, 640f)
        val narration = line("THREE DAYS LATER", 20f, 30f, 380f, 70f)

        val regions = groupPage(listOf(bubble, freeText), listOf(bubbleLine, narration), width = 800, height = 1000)

        regions.map { it.region } shouldContainExactly listOf(freeText, bubble)
        regions[0].groups.single().language shouldBe SourceLanguage.English
        regions[1].groups.single().text shouldBe "안녕하세요"
        regions[1].groups.single().language shouldBe SourceLanguage.Korean
    }

    @Test
    fun `drops text boxes a bubble already covers`() {
        val bubble = DetectedRegion(BoundingBox(0f, 0f, 400f, 300f), RegionKind.Bubble, 0.9f)
        val textInside = DetectedRegion(BoundingBox(50f, 50f, 350f, 250f), RegionKind.TextInBubble, 0.9f)
        val textOutside = DetectedRegion(BoundingBox(500f, 50f, 700f, 150f), RegionKind.TextInBubble, 0.9f)

        val regions = groupPage(listOf(bubble, textInside, textOutside), emptyList(), width = 800, height = 400)

        regions.map { it.region } shouldContainExactly listOf(bubble, textOutside)
        regions.forEach { it.groups.shouldBeEmpty() }
    }

    @Test
    fun `clusters lines outside every region into padded bubbles, without sound effects`() {
        val first = line("놓친", 100f, 100f, 200f, 130f)
        val second = line("말풍선", 100f, 140f, 220f, 170f)
        val soundEffect = line("쾅", 500f, 100f, 650f, 300f)

        val regions = groupPage(emptyList(), listOf(first, second, soundEffect), width = 800, height = 1000)

        val cluster = regions.single()
        cluster.region.kind shouldBe RegionKind.TextCluster
        cluster.region.box shouldBe BoundingBox(85f, 90f, 235f, 180f)
        cluster.groups.single().text shouldBe "놓친 말풍선"
    }
}
