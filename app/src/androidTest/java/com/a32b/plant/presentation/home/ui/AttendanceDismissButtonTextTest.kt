package com.a32b.plant.presentation.home.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.home.viewmodel.AttendanceUiState
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 출석체크 창의 닫는 버튼이 출석 전에는 "취소", 출석 후에는 "닫기"로 보이는지 확인 (#931)
 *
 * - 창이 떠 있는 채로 출석 전 → 요청 중 → 출석 완료로 바꾼다
 * - 누르면 onDismiss만 불리는지, 요청 중에는 눌리지 않는지도 본다 (홈에 그대로 남는지는 보지 않음)
 */
@RunWith(AndroidJUnit4::class)
class AttendanceDismissButtonTextTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dismissButton_textFollowsAttendanceState() {
        var uiState by mutableStateOf(AttendanceUiState(count = 8))
        val calls = mutableListOf<String>()
        composeRule.setContent {
            PlantTheme {
                AttendanceDialogContent(
                    uiState = uiState,
                    onCheckClick = { calls += "출석" },
                    onDismiss = { calls += "창 닫기" }
                )
            }
        }

        // 출석 전
        assertOnlyShown("취소", hidden = "닫기")
        composeRule.onNodeWithText("취소").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(listOf("창 닫기"), calls) }

        // 요청 중
        composeRule.runOnIdle { uiState = uiState.copy(isChecking = true) }
        // 요청 중에는 버튼이 접근성 트리에서 빠지므로(#767) 병합 전 트리에서 찾는다
        composeRule.onNode(hasClickAction() and hasAnyDescendant(hasText("취소")), useUnmergedTree = true)
            .assertIsNotEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals(listOf("창 닫기"), calls) }

        // 출석 완료
        composeRule.runOnIdle {
            uiState = AttendanceUiState(count = 9, buttonText = "오늘 출석 완료", isAttendanceCompleted = true)
        }
        assertOnlyShown("닫기", hidden = "취소")
        composeRule.onNodeWithText("닫기").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(listOf("창 닫기", "창 닫기"), calls) }
    }

    private fun assertOnlyShown(shown: String, hidden: String) {
        composeRule.onNodeWithText(shown).assertExists()
        composeRule.onAllNodesWithText(hidden).assertCountEquals(0)
        composeRule.onAllNodesWithText("나가기").assertCountEquals(0)
    }
}
