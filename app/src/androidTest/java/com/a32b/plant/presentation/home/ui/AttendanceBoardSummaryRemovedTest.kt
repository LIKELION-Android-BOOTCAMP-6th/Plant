package com.a32b.plant.presentation.home.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.home.viewmodel.AttendanceUiState
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 출석판에 제목·완료 문구·진행도 막대가 없고, 출석한 칸 수만큼 "✓"가 보이는지 확인 (#954)
 *
 * - 8 → 9는 화면이 떠 있는 채로 칸 수를 늘리는 경우 (실제 출석 성공 때 함께 바뀌는 버튼 문구·보상 창은 보지 않음)
 * - 다음 칸 강조는 [AttendanceNextCellSemanticsTest]에서 확인
 */
@RunWith(AndroidJUnit4::class)
class AttendanceBoardSummaryRemovedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun board_showsOnlyRewardCells() {
        var count by mutableIntStateOf(0)
        composeRule.setContent {
            PlantTheme {
                AttendanceDialogContent(uiState = AttendanceUiState(count = count, buttonText = "출석하기"))
            }
        }

        for (checked in listOf(0, 8, 9, 28)) {
            composeRule.runOnIdle { count = checked }

            composeRule.onAllNodesWithText("이번 달 출석판").assertCountEquals(0)
            composeRule.onAllNodesWithText("칸 완료", substring = true).assertCountEquals(0)
            composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
                .assertCountEquals(0)

            composeRule.onAllNodesWithText("✓", useUnmergedTree = true).assertCountEquals(checked)
            // 창 위쪽 제목·문구는 그대로
            composeRule.onNodeWithText("출석 체크").assertExists()
            composeRule.onNodeWithText("출석할수록 보상이 자라나요").assertExists()
        }
    }
}
