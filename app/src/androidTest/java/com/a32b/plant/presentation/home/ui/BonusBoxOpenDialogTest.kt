package com.a32b.plant.presentation.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.core.component.STEP_BUTTON_HOLD_DELAY_MILLIS
import com.a32b.plant.presentation.core.component.STEP_BUTTON_REPEAT_MILLIS
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 보너스 박스 개봉 창 (#885)
 * - 개수: 1에서 "-"를 한 번 누르면 최대, 누르고 있으면 계속 증감하다가 1·최대에서 멈춤
 * - 개봉: "개봉하기" → 재확인 창 → 확인해야 요청 한 번, 취소하면 개수를 유지한 채 돌아감
 */
@RunWith(AndroidJUnit4::class)
class BonusBoxOpenDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val opened = mutableListOf<Int>()
    private var isOpening by mutableStateOf(false)
    private var maxCount by mutableStateOf(0)

    @Test
    fun minusAtOneGoesToMaxAndPlusAtMaxIsBlocked() {
        showDialog(max = 7)

        minus.performClick()
        assertCount(7)
        plus.assertIsNotEnabled().performClick()
        assertCount(7)
        minus.performClick()
        assertCount(6)
        plus.performClick()
        assertCount(7)
        composeRule.onNodeWithText("MAX", substring = true).assertDoesNotExist()
    }

    @Test
    fun holdingPlusRepeatsAndStopsAtMax() {
        showDialog(max = 100)

        // 1 → 최대까지 필요한 시간보다 오래 누른다. 자릿수가 두 번 바뀌는 동안 버튼이 움직이지 않아야 한다
        val before = plus.fetchSemanticsNode().boundsInRoot
        hold(plus, steps = 5)
        assertCount(6)
        hold(plus, steps = 150)
        assertCount(100)
        assertEquals(before, plus.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun holdingMinusStopsAtOneWithoutJumpingToMax() {
        showDialog(max = 10)
        minus.performClick()
        assertCount(10)

        hold(minus, steps = 30)
        assertCount(1)
        // 1에서 누르기 시작해도 길게 누르면 그대로 1
        hold(minus, steps = 3)
        assertCount(1)
        // 길게 누른 다음의 한 번 누르기는 정상 동작
        minus.performClick()
        assertCount(10)
    }

    // 손가락이 밖으로 나가면 클릭 없이 끝난다. 그 뒤 TalkBack 클릭(누름 없이 오는 OnClick)이 무시되면 안 된다
    @Test
    fun talkBackClickWorksAfterHoldIsCancelled() {
        showDialog(max = 10)
        composeRule.mainClock.autoAdvance = false
        plus.performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(holdMillis(steps = 2))
        plus.performTouchInput { moveBy(Offset(0f, height * 5f)) }
        composeRule.mainClock.advanceTimeBy(holdMillis(steps = 5))
        plus.performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        assertCount(3)

        plus.performSemanticsAction(SemanticsActions.OnClick)
        assertCount(4)
        minus.performSemanticsAction(SemanticsActions.OnClick)
        assertCount(3)
    }

    @Test
    fun singleBoxStaysAtOne() {
        showDialog(max = 1)

        minus.assertIsNotEnabled().performClick()
        assertCount(1)
        plus.assertIsNotEnabled().performClick()
        assertCount(1)
    }

    @Test
    fun cancelKeepsCountAndConfirmOpensOnce() {
        showDialog(max = 5)
        plus.performClick()

        openButton.performClick()
        confirmText(2).assertIsDisplayed()
        composeRule.onNode(hasText("취소") and hasAnySibling(hasText("예"))).performClick()
        confirmText(2).assertDoesNotExist()
        assertCount(2)
        assertTrue(opened.isEmpty())

        openButton.performClick()
        passConfirmGuard()
        composeRule.onNodeWithText("예").performClick()
        confirmText(2).assertDoesNotExist()
        assertEquals(listOf(2), opened)

        composeRule.runOnIdle { isOpening = true }
        composeRule.onNodeWithText("개봉 중...").assertIsNotEnabled()
    }

    // 다시 그리기 전에 같은 클릭이 두 번 들어와도 창은 하나, 개봉 요청은 한 번
    @Test
    fun repeatedClicksShowOneConfirmAndOpenOnce() {
        showDialog(max = 5)

        clickTwiceInOneFrame(openButton)
        composeRule.onAllNodesWithText(confirmMessage(1)).assertCountEquals(1)
        passConfirmGuard()
        clickTwiceInOneFrame(composeRule.onNodeWithText("예"))
        confirmText(1).assertDoesNotExist()
        assertEquals(listOf(1), opened)
    }

    // "개봉하기" 연타의 두 번째 터치가 겹쳐 있는 "예"에 닿아도 바로 개봉하지 않는다
    @Test
    fun confirmIsIgnoredRightAfterShown() {
        showDialog(max = 5)

        composeRule.mainClock.autoAdvance = false
        openButton.performClick()
        composeRule.mainClock.advanceTimeBy(100) // 창이 그려질 만큼만
        composeRule.onNodeWithText("예").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.mainClock.autoAdvance = true
        confirmText(1).assertIsDisplayed()
        assertTrue(opened.isEmpty())

        passConfirmGuard()
        composeRule.onNodeWithText("예").performClick()
        assertEquals(listOf(1), opened)
    }

    @Test
    fun countFollowsWhenMaxDecreases() {
        showDialog(max = 10)
        minus.performClick()
        openButton.performClick()

        composeRule.runOnIdle { maxCount = 4 }
        confirmText(4).assertIsDisplayed()
        passConfirmGuard()
        composeRule.onNodeWithText("예").performClick()
        assertEquals(listOf(4), opened)
    }

    // 큰 화면 회전처럼 화면이 다시 만들어져도 고른 개수와 재확인 창이 남는다 (#613)
    @Test
    fun countAndConfirmSurviveRecreation() {
        val restorationTester = StateRestorationTester(composeRule)
        maxCount = 5
        restorationTester.setContent { TestDialog() }
        plus.performClick()
        openButton.performClick()

        restorationTester.emulateSavedInstanceStateRestore()

        confirmText(2).assertIsDisplayed()
        passConfirmGuard()
        composeRule.onNodeWithText("예").performClick()
        assertEquals(listOf(2), opened)
        assertCount(2)
    }

    private val minus get() = composeRule.onNodeWithText("-")
    private val plus get() = composeRule.onNodeWithText("+")
    private val openButton get() = composeRule.onNodeWithText("개봉하기")

    private fun confirmMessage(count: Int) = "보너스 박스 ${count}개를 개봉할까요?"
    private fun confirmText(count: Int) = composeRule.onNodeWithText(confirmMessage(count))
    private fun assertCount(count: Int) = composeRule.onNodeWithText("${count}개").assertIsDisplayed()

    private fun passConfirmGuard() = composeRule.mainClock.advanceTimeBy(BONUS_BOX_CONFIRM_GUARD_MILLIS + 50)

    private fun showDialog(max: Int) {
        maxCount = max
        composeRule.setContent { TestDialog() }
    }

    @Composable
    private fun TestDialog() {
        PlantTheme(darkTheme = false) {
            BonusBoxOpenDialog(
                ownedCount = maxCount,
                maxCount = maxCount,
                isOpening = isOpening,
                onDismiss = {},
                onConfirm = { opened += it }
            )
        }
    }

    // steps번째 반복이 일어난 뒤, 다음 반복이 일어나기 전의 시간
    private fun holdMillis(steps: Int) =
        STEP_BUTTON_HOLD_DELAY_MILLIS + STEP_BUTTON_REPEAT_MILLIS * (steps - 1) + STEP_BUTTON_REPEAT_MILLIS / 2

    private fun hold(button: SemanticsNodeInteraction, steps: Int) {
        composeRule.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(holdMillis(steps))
        button.performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
    }

    private fun clickTwiceInOneFrame(button: SemanticsNodeInteraction) {
        val click = button.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        composeRule.runOnUiThread {
            click()
            click()
        }
        composeRule.waitForIdle()
    }
}
