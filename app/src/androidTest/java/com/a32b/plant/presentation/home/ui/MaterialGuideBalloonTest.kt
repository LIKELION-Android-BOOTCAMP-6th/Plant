package com.a32b.plant.presentation.home.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 홈 보유 아이템 칸 "?" 말풍선 (#845)
 * - "?"는 박스 칸 누름으로 이어지지 않는다
 * - 뒤로가기·바깥 누름은 말풍선만 닫는다 (화면의 뒤로가기 처리·박스 칸 누름이 불리지 않음)
 * - 말풍선이 창 안에 있다. 말풍선은 별도 창(Popup)이라 테스트의 LocalDensity가 적용되지 않아, 글꼴 크기는 기기 설정을 따른다
 * - 글꼴 2배에서 높이가 모자라면 스크롤해 마지막 줄까지 본다 (창 없이 말풍선 본체만 그려 확인)
 */
@RunWith(AndroidJUnit4::class)
class MaterialGuideBalloonTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var itemClicks = 0
    private var screenBacks = 0

    private fun setSection(alignment: Alignment = Alignment.BottomCenter) {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                BackHandler { screenBacks++ }
                Box(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 60.dp),
                    contentAlignment = alignment
                ) {
                    HomeItemBoxSection(item = Item(heart = 1, sun = 0, water = 0, fertilizer = 0, nutrient = 0, box = 3), onItemClick = { itemClicks++ })
                }
            }
        }
    }

    private fun openBalloon() {
        composeRule.onNodeWithContentDescription(MATERIAL_GUIDE_LABEL).performClick()
        composeRule.onNode(balloon).assertExists()
    }

    // performClick은 말풍선 창을 거치지 않고 아래 화면에 바로 전달되므로, 기기 화면을 실제로 누른다
    private fun tapScreen(at: Offset) {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("input tap ${at.x.toInt()} ${at.y.toInt()}").close()
    }

    private val balloon = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, MATERIAL_GUIDE_LABEL)

    @Test
    fun guideButton_opensBalloon_withoutItemClick() {
        setSection()
        openBalloon()

        listOf("공부: ", "출석 체크: ", "보너스 박스: ", "상점: ").forEach {
            composeRule.onNode(hasText(it, substring = true)).assertExists()
        }
        assertEquals(0, itemClicks)
    }

    @Test
    fun back_closesOnlyBalloon() {
        setSection()
        openBalloon()

        Espresso.pressBack()
        composeRule.waitForIdle()

        composeRule.onNode(balloon).assertDoesNotExist()
        assertEquals("화면의 뒤로가기가 불림", 0, screenBacks)
    }

    /** 말풍선이 떠 있을 때 박스 칸을 실제 터치로 눌러도 닫히기만 하고, 닫힌 뒤에는 박스 칸이 눌린다 */
    @Test
    fun outsideTap_closesOnlyBalloon() {
        setSection()
        // 기기 글꼴이 크면 아이템 줄이 가로로 넘쳐 박스 칸이 화면 끝에 가려지므로, 누를 수 있게 먼저 스크롤한다
        val box = composeRule.onNodeWithContentDescription("${ItemType.BOX.kor} 3개").performScrollTo().fetchSemanticsNode()
        val center = box.positionOnScreen + Offset(box.size.width / 2f, box.size.height / 2f)
        openBalloon()

        tapScreen(center)
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(balloon).fetchSemanticsNodes().isEmpty() }
        assertEquals("박스 칸이 눌림", 0, itemClicks)

        tapScreen(center)
        composeRule.waitUntil(5_000) { itemClicks == 1 }
    }

    @Test
    fun talkBackDismissAction_closesBalloon() {
        setSection()
        openBalloon()

        composeRule.onNode(balloon).performSemanticsAction(SemanticsActions.Dismiss)

        composeRule.onNode(balloon).assertDoesNotExist()
    }

    /** 가운데에 두어 위·아래 공간을 모두 좁게 한다. 기기 글꼴을 키우고 돌리면 큰 글꼴도 확인된다 */
    @Test
    fun sectionAtCenter_balloonStaysInWindow() {
        setSection(alignment = Alignment.Center)
        openBalloon()

        val node = composeRule.onNode(balloon).fetchSemanticsNode()
        val view = composeRule.activity.window.decorView
        val top = node.positionOnScreen.y
        assertTrue("위로 잘림 $top", top >= 0f)
        assertTrue("아래로 잘림", top + node.size.height <= view.height)
        assertTrue("옆으로 잘림", node.positionOnScreen.x >= 0f && node.positionOnScreen.x + node.size.width <= view.width)
    }

    @Test
    fun largeFont_balloonScrollsToLastLine_whenHeightIsShort() {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                PlantTheme(darkTheme = false) {
                    MaterialGuideBalloon(isTailAtBottom = true, modifier = Modifier.width(320.dp).heightIn(max = 200.dp))
                }
            }
        }
        val lastLine = composeRule.onNode(hasText("상점: ", substring = true))
        // 처음에는 가려져 있어야 스크롤이 실제로 필요한 상황이다
        lastLine.assertIsNotDisplayed()

        lastLine.performScrollTo().assertIsDisplayed()
    }

    /** 화면 위쪽에 있으면 말풍선이 버튼 아래로 뜬다 */
    @Test
    fun sectionNearTop_balloonOpensBelowButton() {
        setSection(alignment = Alignment.TopCenter)
        val button = composeRule.onNodeWithContentDescription(MATERIAL_GUIDE_LABEL).fetchSemanticsNode()
        openBalloon()

        val node = composeRule.onNode(balloon).fetchSemanticsNode()
        assertTrue(node.positionOnScreen.y >= button.positionOnScreen.y + button.size.height - 1)
    }
}
