package com.a32b.plant.presentation.studying.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.studying.viewmodel.StudyingGoalPresetPicker
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 학습 목표 창의 칸 추가·버튼 배치와 불러오기 창 (#895)
 * 다이얼로그는 별도 창이라 LocalDensity로 준 글꼴이 닿지 않는다 → 큰 글꼴은 기기 설정을 바꿔 다시 돌린다
 */
@RunWith(AndroidJUnit4::class)
class StudyingGoalInputDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var logs by mutableStateOf(listOf(""))
    private val calls = mutableListOf<String>()

    private fun showInputDialog(isEditing: Boolean = false, initialIndex: Int = 0, title: String = "토익 900점") {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                StudyingGoalInputDialog(
                    isEditing = isEditing, initialIndex = initialIndex, tag = "어학", title = title,
                    logs = logs, onLogsChange = { logs = it },
                    onLoadPreset = { calls += "불러오기 $it" },
                    onDismiss = { calls += "닫기" },
                    onConfirm = { calls += "완료 ${it.size}" },
                    onConfirmEdit = { calls += "수정 $it" }
                )
            }
        }
    }

    private fun text(text: String) = composeRule.onNodeWithText(text)
    private fun icon(description: String) = composeRule.onNodeWithContentDescription(description)

    private fun assertNotCut(text: String) {
        val layout = mutableListOf<TextLayoutResult>().also { list ->
            composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
                .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(list)
        }.first()
        assertFalse("'$text' 위아래가 잘림", layout.didOverflowHeight)
    }

    @Test
    fun plusAddsSlotsUpToTen() {
        showInputDialog()
        text("1 / 1").assertExists()
        text("추가").assertDoesNotExist()
        icon("오른쪽").assertDoesNotExist()

        for (size in 2..10) {
            icon("목표 칸 추가").performClick()
            text("$size / $size").assertExists()
        }
        // 10번째 칸에는 화살표도 '+'도 없다
        icon("목표 칸 추가").assertDoesNotExist()
        icon("오른쪽").assertDoesNotExist()

        // 가운데 칸에는 화살표만 있고, 개수는 늘지 않는다
        icon("왼쪽").performClick()
        text("9 / 10").assertExists()
        icon("목표 칸 추가").assertDoesNotExist()
        icon("오른쪽").performClick()
        text("10 / 10").assertExists()

        // 마지막 칸을 지우면 앞 칸으로 가고 다시 '+'가 보인다
        text("삭제").performClick()
        text("9 / 9").assertExists()
        icon("목표 칸 추가").assertExists()
    }

    @Test
    fun loadPassesCurrentSlotAndButtonsArePlaced() {
        logs = listOf("가", "나", "다")
        // 화분 이름 최대 길이(15자)에서도 제목이 불러오기 버튼과 겹치지 않는다
        val title = "가나다라마바사아자차카타파하가"
        showInputDialog(title = title)
        icon("오른쪽").performClick()
        icon("자주 쓰는 목표 불러오기").performClick()
        assertButtonPlacement("[어학] $title", "나")
        text("완료").performClick()
        text("닫기").performClick()
        composeRule.runOnIdle { assertEquals(listOf("불러오기 1", "완료 3", "닫기"), calls) }
    }

    @Test
    fun editDialogHasLoadButWithoutArrowsOrCounter() {
        logs = listOf("가", "나".repeat(100))
        showInputDialog(isEditing = true, initialIndex = 1)
        text("2 / 2").assertDoesNotExist()
        listOf("왼쪽", "오른쪽", "목표 칸 추가").forEach { icon(it).assertDoesNotExist() }
        icon("자주 쓰는 목표 불러오기").performClick()
        assertButtonPlacement("[어학] 토익 900점", "나".repeat(100))
        text("삭제").performClick()
        composeRule.runOnIdle { assertEquals(listOf("가", ""), logs) }
        text("완료").performClick()
        composeRule.runOnIdle { assertEquals(listOf("불러오기 1", "수정 "), calls) }
    }

    private fun assertButtonPlacement(title: String, fieldText: String) {
        val titleBounds = text(title).getUnclippedBoundsInRoot()
        val load = icon("자주 쓰는 목표 불러오기").getUnclippedBoundsInRoot()
        assertTrue("제목이 불러오기 버튼과 겹침: $titleBounds / $load", titleBounds.right <= load.left)
        assertNotCut(title)

        val (delete, done, close) = listOf("삭제", "완료", "닫기").map {
            assertNotCut(it)
            text(it).getUnclippedBoundsInRoot()
        }
        assertTrue("완료와 닫기가 붙어 있어야 함", close.left - done.right < 12.dp)
        assertTrue("삭제와 완료 사이가 비어 있어야 함", done.left - delete.right > delete.right - delete.left)

        val field = text(fieldText).getUnclippedBoundsInRoot()
        assertTrue("입력칸이 불러오기 버튼이나 하단 버튼과 겹침: $load / $field / $done", load.bottom <= field.top && field.bottom <= done.top)
    }

    private var picker by mutableStateOf(StudyingGoalPresetPicker(targetIndex = 0))

    @Test
    fun pickerShowsTwentyPresetsAndMessages() {
        val presets = List(19) { "목표 $it" } + "가".repeat(100)
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                StudyingGoalPresetDialog(picker, onSelect = { calls += it }, onDismiss = { calls += "닫기" })
            }
        }
        composeRule.runOnIdle { picker = picker.copy(isLoading = false, presets = presets) }
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(presets.last()))
        assertNotCut(presets.last())
        // 큰 글꼴에서는 목표 하나가 목록보다 높을 수 있어 목록 자리로 비교한다
        val list = composeRule.onNode(hasScrollToNodeAction()).getUnclippedBoundsInRoot()
        assertTrue("목록이 닫기 버튼과 겹침", list.bottom <= text("닫기").getUnclippedBoundsInRoot().top + 0.5.dp)
        text(presets.last()).performClick()
        text("닫기").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(presets.last(), "닫기"), calls)
            picker = picker.copy(presets = emptyList())
        }
        composeRule.onNodeWithText("아직 저장한 목표가 없어요.", substring = true).assertExists()
        composeRule.runOnIdle { picker = picker.copy(errorMessage = "불러오지 못했어요.") }
        text("불러오지 못했어요.").assertExists()
        text("닫기").assertExists()
    }
}
