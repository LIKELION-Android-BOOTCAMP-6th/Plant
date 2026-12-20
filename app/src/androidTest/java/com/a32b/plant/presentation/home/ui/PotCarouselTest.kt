package com.a32b.plant.presentation.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 홈 카드의 양옆 화분 미리보기·위치 표시·밀기와 누르기 (#956) */
@RunWith(AndroidJUnit4::class)
class PotCarouselTest {

    @get:Rule
    val composeRule = createComposeRule()

    // 화분마다 레벨이 달라 가운데 그림 설명으로 어느 화분인지 알 수 있다
    private fun potList(count: Int) =
        List(count) { Pot.EMPTY.copy(id = "pot-$it", name = "화분$it", tagName = "어학", potLevel = it) }

    private var pots by mutableStateOf(emptyList<Pot>())
    private var displayPot by mutableStateOf(Pot.EMPTY)
    private val selected = mutableListOf<String>()

    private fun setCard(
        count: Int,
        center: Int = 0,
        compact: Boolean = false,
        // null: 카드 최소 높이 그대로
        height: Dp? = 560.dp,
        width: Dp = 328.dp,
        fontScale: Float = 1f
    ) {
        pots = potList(count)
        displayPot = pots.getOrElse(center) { Pot.EMPTY }
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                PlantTheme(darkTheme = false) {
                    Box(
                        Modifier
                            .testTag(CARD_TAG)
                            .width(width)
                            .then(if (height == null) Modifier.height(IntrinsicSize.Min) else Modifier.height(height))
                    ) {
                        Card(compact)
                    }
                }
            }
        }
    }

    @Composable
    private fun Card(compact: Boolean) {
        MainPlantCard(
            displayPot = displayPot,
            studyingPots = pots,
            hasNoPot = displayPot == Pot.EMPTY,
            todayStudyTime = "1시간 20분",
            levelUpProgress = 0.4f,
            levelUpProgressText = "40% (2시간/5시간)",
            levelUpReady = false,
            isLoading = false,
            onSelectPot = { selected += it.id; displayPot = it },
            onStartClick = {},
            onLevelUpClick = {},
            onChangeOrMakeClick = {},
            onRecordClick = {},
            compact = compact
        )
    }

    private val sideButton = SemanticsMatcher("이전·다음 화분 버튼") { node ->
        node.config.getOrElseNullable(SemanticsProperties.Role) { null } == Role.Button &&
            node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }
                ?.any { it.startsWith("이전 화분") || it.startsWith("다음 화분") } == true
    }

    private fun assertSides(prev: Int?, next: Int?) {
        composeRule.onAllNodes(sideButton).assertCountEquals(listOfNotNull(prev, next).size)
        prev?.let { composeRule.onNodeWithContentDescription("이전 화분, 화분$it").assertIsDisplayed() }
        next?.let { composeRule.onNodeWithContentDescription("다음 화분, 화분$it").assertIsDisplayed() }
    }

    private fun centerNode(index: Int) = composeRule.onNodeWithContentDescription("화분 성장 단계 : lv.$index")

    private fun assertCenter(index: Int) {
        assertEquals("pot-$index", displayPot.id)
        composeRule.onNode(
            hasContentDescription("화분 성장 단계 : lv.$index") and hasStateDescription("${pots.size}개 중 ${index + 1}번째")
        ).assertIsDisplayed()
        val card = composeRule.onNodeWithTag(CARD_TAG).getUnclippedBoundsInRoot()
        val image = centerNode(index).getUnclippedBoundsInRoot()
        assertEquals("가운데 화분이 카드 가운데에 멈춰야 함", (card.left + card.right).value / 2, (image.left + image.right).value / 2, 1f)
    }

    private fun swipe(dxRatio: Float) {
        composeRule.onNodeWithTag(CARD_TAG).performTouchInput {
            // 카드 높이의 1/3은 화분 그림 영역 안 (560dp 카드 기준)
            down(Offset(width / 2f, height / 3f))
            repeat(10) { moveBy(Offset(width * dxRatio / 10, 0f)) }
            up()
        }
    }

    @Test
    fun 화분_0개와_1개는_양옆과_위치_표시가_없고_밀어도_그대로다() {
        setCard(count = 0)
        assertSides(null, null)
        composeRule.onAllNodesWithTag(POT_INDICATOR_TEST_TAG).assertCountEquals(0)
        swipe(-0.6f)
        composeRule.runOnIdle { pots = potList(1); displayPot = pots[0] }
        assertSides(null, null)
        composeRule.onAllNodesWithTag(POT_INDICATOR_TEST_TAG).assertCountEquals(0)
        swipe(-0.6f)
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), selected)
    }

    @Test
    fun 화분_2개는_한쪽에만_보이고_없는_쪽으로_밀면_제자리로_온다() {
        setCard(count = 2)
        assertSides(prev = null, next = 1)
        swipe(0.6f)
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), selected)
        assertCenter(0)
        swipe(-0.6f)
        composeRule.waitForIdle()
        assertCenter(1)
        assertSides(prev = 0, next = null)
    }

    @Test
    fun 화분_3개는_양옆에_보이고_끝에서_이어진다() {
        setCard(count = 3)
        assertSides(prev = 2, next = 1)
        composeRule.onNodeWithTag(POT_INDICATOR_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("이전 화분, 화분2").performClick()
        composeRule.waitForIdle()
        assertCenter(2)
        assertSides(prev = 1, next = 0)
        swipe(-0.6f)
        composeRule.waitForIdle()
        assertCenter(0)
        assertEquals(listOf("pot-2", "pot-0"), selected)
    }

    @Test
    fun 화분_6개는_양옆과_위치_표시가_보인다() {
        setCard(count = 6, center = 5)
        assertSides(prev = 4, next = 0)
        composeRule.onNodeWithTag(POT_INDICATOR_TEST_TAG).assertIsDisplayed()
        assertCenter(5)
    }

    @Test
    fun 조금만_밀면_제자리로_돌아온다() {
        setCard(count = 3)
        swipe(-0.15f)
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), selected)
        assertCenter(0)
    }

    @Test
    fun 움직임이_끝나기_전에_이어서_눌러도_마지막_화분이_가운데에_온다() {
        setCard(count = 6)
        composeRule.mainClock.autoAdvance = false
        repeat(4) { i ->
            composeRule.onNodeWithContentDescription("다음 화분, 화분${i + 1}").performClick()
            // 누른 순간 선택되고, 그림은 아직 움직이는 중이다
            assertEquals("pot-${i + 1}", selected.last())
            composeRule.mainClock.advanceTimeBy(50)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf("pot-1", "pot-2", "pot-3", "pot-4"), selected)
        assertCenter(4)
    }

    @Test
    fun 다시_그려지기_전에_두_번_눌러도_두_칸_넘어간다() {
        setCard(count = 6)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        // 프레임을 진행하지 않아 두 번째 누름도 같은 버튼에 들어간다
        repeat(2) { composeRule.onNodeWithContentDescription("다음 화분, 화분1").performClick() }
        assertEquals(listOf("pot-1", "pot-2"), selected)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertCenter(2)
    }

    @Test
    fun 간격_모드에서는_화분_사이_거리만큼_밀면_넘어간다() {
        setCard(count = 3, compact = true, height = null)
        // 그림 칸 폭 288dp의 1/4(72dp)보다는 적고, 화분 사이 거리(약 50dp)의 85%보다는 많이 민다
        centerNode(0).performTouchInput {
            down(center)
            moveBy(Offset(-viewConfiguration.touchSlop, 0f))
            repeat(6) { moveBy(Offset(-8.dp.toPx(), 0f)) }
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf("pot-1"), selected)
        assertCenter(1)
    }

    @Test
    fun 넘기는_동안_그림이_이어서_움직인다() {
        setCard(count = 3)
        composeRule.waitForIdle()
        val restLeft = centerNode(0).getUnclippedBoundsInRoot().left
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("다음 화분, 화분1").performClick()
        val lefts = List(12) {
            composeRule.mainClock.advanceTimeByFrame()
            centerNode(1).getUnclippedBoundsInRoot().left.value
        }
        assertTrue("오른쪽에서 시작해야 함: $lefts", lefts.first() > restLeft.value + 60f)
        assertTrue("왼쪽으로만 움직여야 함: $lefts", lefts.zipWithNext().all { (a, b) -> b <= a + 0.5f })
        assertTrue("중간 위치를 거쳐야 함: $lefts", lefts.any { it > restLeft.value + 10f && it < restLeft.value + 60f })
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertCenter(1)
    }

    @Test
    fun 화분_변경_창에서_고르면_움직임_없이_바뀐다() {
        setCard(count = 6)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        displayPot = pots[3]
        // 값 반영과 다시 그리기에 필요한 프레임만 진행 (움직임 200ms보다 짧음)
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        assertCenter(3)
        assertSides(prev = 2, next = 4)
    }

    @Test
    fun 움직이는_중_화분_목록이_바뀌어도_지금_화분_기준으로_다시_계산한다() {
        setCard(count = 4)
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("다음 화분, 화분1").performClick()
        composeRule.mainClock.advanceTimeBy(50)
        // 넘긴 화분(1)이 사라지고 첫 화분이 대표가 된다 (GetActivePotUseCase)
        pots = listOf(pots[0], pots[2], pots[3])
        displayPot = pots[0]
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertCenter(0)
        assertSides(prev = 3, next = 2)
        composeRule.runOnIdle { pots = listOf(pots[0]) }
        assertSides(null, null)
    }

    @Test
    fun 미는_중에_화분이_1개로_줄면_그림이_제자리로_돌아온다() {
        setCard(count = 3)
        val card = composeRule.onNodeWithTag(CARD_TAG)
        card.performTouchInput {
            down(Offset(width / 2f, height / 3f))
            repeat(5) { moveBy(Offset(-width * 0.08f, 0f)) }
        }
        composeRule.runOnIdle { pots = listOf(pots[0]) }
        composeRule.waitForIdle()
        val cardBounds = card.getUnclippedBoundsInRoot()
        val image = centerNode(0).getUnclippedBoundsInRoot()
        assertEquals((cardBounds.left + cardBounds.right).value / 2, (image.left + image.right).value / 2, 1f)
        card.performTouchInput { up() }
        assertEquals(emptyList<String>(), selected)
    }

    @Test
    fun 세로로_밀면_화분이_바뀌지_않는다() {
        setCard(count = 3)
        composeRule.onNodeWithTag(CARD_TAG).performTouchInput {
            down(Offset(width / 2f, height / 3f))
            repeat(10) { moveBy(Offset(0f, 20f)) }
            up()
        }
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), selected)
        assertCenter(0)
    }

    private fun assertMinHeightSame(compact: Boolean) {
        setCard(count = 1, compact = compact, height = null)
        composeRule.waitForIdle()
        fun cardHeight() = composeRule.onNodeWithTag(CARD_TAG).fetchSemanticsNode().size.height
        val single = cardHeight()
        for (count in listOf(2, 3, 6)) {
            composeRule.runOnIdle { pots = potList(count) }
            composeRule.waitForIdle()
            assertEquals("화분 ${count}개일 때 카드 최소 높이", single, cardHeight())
        }
    }

    @Test
    fun 일반_모드_카드_최소_높이는_화분_개수와_관계없다() = assertMinHeightSame(compact = false)

    @Test
    fun 간격_모드_카드_최소_높이는_화분_개수와_관계없다() = assertMinHeightSame(compact = true)

    @Test
    fun 일반_모드는_최소_높이와_글꼴_2배에서도_숫자가_화분과_글자_사이에_보인다() {
        setCard(count = 6, height = null, fontScale = 2f)
        val indicator = composeRule.onNodeWithTag(POT_INDICATOR_TEST_TAG)
        indicator.assertIsDisplayed()
        val bounds = indicator.getUnclippedBoundsInRoot()
        val image = centerNode(0).getUnclippedBoundsInRoot()
        // Lv6 PNG의 그림 아래쪽은 이미지 칸의 약 95.2%
        val potBottom = image.top.value + (image.bottom - image.top).value * 0.952f
        assertTrue("화분($potBottom)과 겹치지 않아야 함: $bounds", bounds.top.value >= potBottom - 0.5f)
        assertTrue("간격(8dp) 안에 있어야 함: $bounds", bounds.bottom.value <= image.bottom.value + 8.5f)
    }

    private fun assertTouchAreas(width: Dp, compact: Boolean, height: Dp?) {
        setCard(count = 3, compact = compact, width = width, height = height)
        val card = composeRule.onNodeWithTag(CARD_TAG).getUnclippedBoundsInRoot()
        val prev = composeRule.onNodeWithContentDescription("이전 화분, 화분2").getUnclippedBoundsInRoot()
        val next = composeRule.onNodeWithContentDescription("다음 화분, 화분1").getUnclippedBoundsInRoot()
        for (side in listOf(prev, next)) {
            assertTrue("누르는 폭 48dp 이상", (side.right - side.left).value >= 47.5f)
            assertTrue("누르는 높이 48dp 이상", (side.bottom - side.top).value >= 47.5f)
        }
        assertTrue("카드 안에 있어야 함", prev.left >= card.left && next.right <= card.right)
        // 그림이 실제로 겹치지 않는지: Lv6 그림 폭은 이미지 칸 높이의 약 47%, 양옆은 그 70%
        val image = centerNode(0).getUnclippedBoundsInRoot()
        val imageHeight = (image.bottom - image.top).value
        val spacing = ((next.left + next.right).value - (image.left + image.right).value) / 2
        assertTrue("화분 그림이 겹치지 않아야 함", spacing >= imageHeight * 0.4725f / 2 * 1.7f)
    }

    @Test
    fun 좁은_화면_320dp에서_겹치지_않는다() = assertTouchAreas(width = 288.dp, compact = false, height = 560.dp)

    @Test
    fun 간격_모드_최소_높이에서_겹치지_않는다() = assertTouchAreas(width = 288.dp, compact = true, height = null)

    private companion object {
        const val CARD_TAG = "main_plant_card"
    }
}
