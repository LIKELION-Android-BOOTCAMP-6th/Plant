package com.a32b.plant.presentation.goalPresets.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 자주 쓰는 목표 화면·입력 창 배치 (#895)
 * 화면은 360×640dp와 글꼴 1.0·1.3·2.0으로 확인한다.
 * 입력 창은 별도 창이라 LocalDensity로 준 글꼴이 닿지 않아 기기 글꼴 그대로 확인한다 (큰 글꼴은 기기 설정을 바꿔 다시 돌린다)
 */
@RunWith(AndroidJUnit4::class)
class GoalPresetsLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun layoutOf(text: String): TextLayoutResult = mutableListOf<TextLayoutResult>().also { list ->
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(list)
    }.first()

    private fun assertNotCut(text: String, label: String) {
        val layout = layoutOf(text)
        assertFalse("$label '$text' 위아래가 잘림", layout.didOverflowHeight)
        assertFalse("$label '$text' 말줄임됨", layout.isLineEllipsized(layout.lineCount - 1))
    }

    @Test
    fun contentFitsSmallScreenWithLargeFont() {
        val presets = List(19) { "목표 $it" } + "가".repeat(100)
        var fontScale by mutableStateOf(1f)
        val clicked = mutableListOf<String>()
        composeRule.setContent {
            val density = LocalDensity.current
            key(fontScale) {
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    PlantTheme(darkTheme = false) {
                        Box(Modifier.requiredSize(360.dp, 640.dp).testTag("frame")) {
                            GoalPresetsContent(presets, isReadOnly = false, onBack = {}, onAddClick = { clicked += "추가" }, onPresetClick = { clicked += it })
                        }
                    }
                }
            }
        }
        for (scale in listOf(1f, 1.3f, 2f)) {
            composeRule.runOnIdle { fontScale = scale; clicked.clear() }
            composeRule.waitForIdle()
            assertNotCut("20 / 20", "글꼴 $scale")
            assertNotCut("자주 쓰는 목표", "글꼴 $scale")
            assertNotCut("추가하기", "글꼴 $scale")
            val frame = composeRule.onNodeWithTag("frame").getUnclippedBoundsInRoot()
            val button = composeRule.onNodeWithText("추가하기").getUnclippedBoundsInRoot()
            assertTrue("글꼴 $scale 추가하기가 화면 밖", button.bottom <= frame.bottom + 0.5.dp)

            // 마지막 긴 목표까지 스크롤되고, 버튼에 가리지 않고, 글자가 다 보인다
            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(presets.last()))
            assertNotCut(presets.last(), "글꼴 $scale")
            val last = composeRule.onNodeWithText(presets.last()).getUnclippedBoundsInRoot()
            assertTrue("글꼴 $scale 마지막 목표가 버튼에 가림: $last / $button", last.bottom <= button.top + 0.5.dp)

            composeRule.onNodeWithText(presets.last()).performClick()
            composeRule.onNodeWithText("추가하기").performClick()
            composeRule.runOnIdle { assertEquals(listOf(presets.last(), "추가"), clicked) }
        }
    }

    @Test
    fun readOnlyAndMissingPotHideAddButton() {
        var presets by mutableStateOf<List<String>?>(listOf("가"))
        val clicked = mutableListOf<String>()
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                GoalPresetsContent(presets, isReadOnly = true, onBack = {}, onAddClick = {}, onPresetClick = { clicked += it })
            }
        }
        composeRule.onNodeWithText("추가하기").assertDoesNotExist()
        composeRule.onNodeWithText("가").performClick()
        composeRule.runOnIdle { assertTrue(clicked.isEmpty()); presets = null }
        composeRule.onNodeWithText("추가하기").assertDoesNotExist()
        composeRule.onNodeWithText("돌아가기").assertExists()
    }

    @Test
    fun dialogButtonsAndCounterPlacement() {
        var editing by mutableStateOf(false)
        val calls = mutableListOf<String>()
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                GoalPresetInputDialog(
                    text = "가".repeat(100), isEditing = editing, isSaving = false, onTextChange = {},
                    onSave = { calls += "저장" }, onDelete = { calls += "삭제" }, onClose = { calls += "닫기" }
                )
            }
        }
        composeRule.onNodeWithText("자주 쓰는 목표 추가").assertExists()
        composeRule.onNodeWithText("삭제").assertDoesNotExist()
        val (saveWhenAdding, closeWhenAdding) = listOf("저장", "닫기").map { composeRule.onNodeWithText(it).getUnclippedBoundsInRoot() }

        composeRule.runOnIdle { editing = true }
        composeRule.onNodeWithText("자주 쓰는 목표 수정").assertExists()
        val (delete, save, close) = listOf("삭제", "저장", "닫기").map {
            assertNotCut(it, "버튼")
            assertEquals("버튼 '$it' 줄 수", 1, layoutOf(it).lineCount)
            composeRule.onNodeWithText(it).getUnclippedBoundsInRoot()
        }
        assertTrue("순서: 삭제 < 저장 < 닫기", delete.right <= save.left && save.right <= close.left)
        // 네 칸 중 둘째 칸이 비어 있다: 삭제와 저장 사이 = 버튼 한 칸 + 양옆 간격 8dp씩 (#957)
        val buttonWidth = (save.right - save.left).value
        assertEquals("삭제·저장 폭", buttonWidth, (delete.right - delete.left).value, 1f)
        assertEquals("삭제와 저장 사이 간격", buttonWidth + 16f, (save.left - delete.right).value, 1.5f)
        for ((name, adding, edit) in listOf(Triple("저장", saveWhenAdding, save), Triple("닫기", closeWhenAdding, close))) {
            assertEquals("추가·수정에서 $name 왼쪽", adding.left.value, edit.left.value, 0.5f)
            assertEquals("추가·수정에서 $name 오른쪽", adding.right.value, edit.right.value, 0.5f)
            assertEquals("추가·수정에서 $name 높이", (adding.bottom - adding.top).value, (edit.bottom - edit.top).value, 0.5f)
        }

        // 글자 수는 입력칸 안, 버튼보다 위에 있다
        val field = composeRule.onNodeWithText("가".repeat(100)).getUnclippedBoundsInRoot()
        val counter = composeRule.onNodeWithText("100/100").getUnclippedBoundsInRoot()
        assertTrue("글자 수가 입력칸 밖: $counter / $field", counter.bottom <= field.bottom && counter.right <= field.right)
        assertTrue("입력칸이 버튼과 겹침", field.bottom <= save.top)

        listOf("삭제", "저장", "닫기").forEach { composeRule.onNodeWithText(it).performClick() }
        composeRule.runOnIdle { assertEquals(listOf("삭제", "저장", "닫기"), calls) }
    }
}
