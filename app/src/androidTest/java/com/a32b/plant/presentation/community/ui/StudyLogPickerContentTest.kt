package com.a32b.plant.presentation.community.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.presentation.community.viewmodel.StudyLogPicker
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 공부 기록 불러오기 시트 내용 [StudyLogPickerContent]와 [StudyLogsHeader] (#894)
 *
 * - 단계·상태별 문구, 눌렀을 때 불리는 동작
 * - 폭 320·360dp, 글꼴 1.0·1.5·2.0에서 화분의 태그 줄, 기록 선택 단계의 버튼·전체 선택·기록 제목, "공유 기록" 줄의
 *   글자가 잘리지 않고, 기록이 많아도 불러오기 버튼이 시트 안에 남는다
 *   (실제 시트는 별도 창이라 LocalDensity가 닿지 않아 내용만 그린다)
 */
@RunWith(AndroidJUnit4::class)
class StudyLogPickerContentTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val calls = mutableListOf<String>()
    private var picker by mutableStateOf(StudyLogPicker())
    private var width by mutableStateOf(360.dp)
    private var fontScale by mutableStateOf(1.0f)

    private fun setContent() = composeRule.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            PlantTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.requiredWidth(width).requiredHeight(SHEET_HEIGHT).testTag(SHEET)) {
                        StudyLogPickerContent(
                            picker = picker,
                            onPotSelect = { calls += "pot:${it.id}" },
                            onBackToPots = { calls += "back" },
                            onLogToggle = { calls += "log:$it" },
                            onSelectAllChange = { calls += "all:$it" },
                            onConfirm = { calls += "confirm" },
                            onDismiss = { calls += "dismiss" }
                        )
                    }
                }
            }
        }
    }

    @Test
    fun potStep_showsPotsAndCallsSelect() {
        picker = StudyLogPicker(pots = listOf(POT, POT.copy(id = "done", name = "다 키운 화분", isCompleted = true)))
        setContent()

        composeRule.onNodeWithText("화분 선택").assertIsDisplayed()
        composeRule.onNodeWithText("자격증 · 기른 화분", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("다 키운 화분").performClick()
        assertEquals(listOf("pot:done"), calls)
    }

    @Test
    fun emptyAndFailedStates_showMessages() {
        setContent()
        mapOf(
            StudyLogPicker(pots = emptyList()) to "아직 화분이 없어요",
            StudyLogPicker(isPotsFailed = true) to "화분 목록을 불러오지 못했어요.",
            StudyLogPicker(pot = POT, logs = emptyList()) to "공유할 기록이 없어요",
            StudyLogPicker(pot = POT, logsErrorMessage = "조회 실패") to "조회 실패"
        ).forEach { (state, message) ->
            picker = state
            composeRule.waitForIdle()
            composeRule.onNodeWithText(message).assertIsDisplayed()
            composeRule.onNodeWithText("불러오기", substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun logStep_togglesSelectionAndConfirms() {
        picker = StudyLogPicker(pot = POT, logs = listOf(log(1), log(2)), selectedLogIds = setOf("2"))
        setContent()

        composeRule.onNode(hasText("기록 1") and isToggleable()).assertIsOff().performClick()
        composeRule.onNode(hasText("기록 2") and isToggleable()).assertIsOn()
        composeRule.onNode(hasText("전체 선택") and isToggleable()).assertIsOff().performClick()
        composeRule.onNodeWithText("1개 불러오기").performClick()
        composeRule.onNodeWithContentDescription("화분 다시 선택").performClick()
        composeRule.onNodeWithText("닫기").performClick()
        assertEquals(listOf("log:1", "all:true", "confirm", "back", "dismiss"), calls)
    }

    /** 고른 기록이 없어도 안내 토스트를 띄울 수 있게 버튼은 눌린다 */
    @Test
    fun noSelection_confirmIsStillClickable() {
        picker = StudyLogPicker(pot = POT, logs = listOf(log(1)))
        setContent()
        composeRule.onNodeWithText("불러오기").performClick()
        assertEquals(listOf("confirm"), calls)
    }

    @Test
    fun narrowAndLargeFont_confirmStaysInsideAndTextIsNotCut() {
        picker = StudyLogPicker(pot = POT, logs = (1..30).map(::log), selectedLogIds = (1..30).map { "$it" }.toSet())
        setContent()
        forEachSize { label ->
            val sheet = composeRule.onNodeWithTag(SHEET).getUnclippedBoundsInRoot()
            val button = composeRule.onNodeWithText("30개 불러오기").getUnclippedBoundsInRoot()
            assertTrue("$label 버튼 아래(${button.bottom})가 시트(${sheet.bottom}) 밖", button.bottom <= sheet.bottom)
            listOf("30개 불러오기", "닫기", "전체 선택", "기록 1").forEach { assertNotCut(label, it) }
        }
    }

    /** 실제 기본 제목("날짜 시작 ~ 종료")은 큰 글꼴에서 줄바꿈되더라도 끝까지 보여야 같은 날 기록을 구분할 수 있다 */
    @Test
    fun defaultLogTitle_isShownToTheEnd() {
        picker = StudyLogPicker(pot = POT, logs = listOf(log(1).copy(title = DEFAULT_TITLE)))
        setContent()
        forEachSize { label -> assertShownToTheEnd(label, DEFAULT_TITLE) }
    }

    /** 가장 긴 대분류 이름에 "기른 화분"이 붙어도 끝까지 보인다 */
    @Test
    fun completedPotTagLine_isShownToTheEnd() {
        picker = StudyLogPicker(pots = listOf(POT.copy(tagName = "대학·대학원", isCompleted = true)))
        setContent()
        forEachSize { label -> assertShownToTheEnd(label, "대학·대학원 · 기른 화분") }
    }

    @Test
    fun header_buttonsAreNotCut() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                PlantTheme(darkTheme = false) {
                    // 글쓰기 화면의 좌우 여백 20dp를 뺀 폭
                    Column(Modifier.requiredWidth(width - 40.dp).height(SHEET_HEIGHT)) {
                        StudyLogsHeader(isEditable = true, onReload = { calls += "reload" }, onRemove = { calls += "remove" })
                    }
                }
            }
        }
        forEachSize { label ->
            listOf("공유 기록", "다시 불러오기", "불러오기 취소").forEach { assertNotCut(label, it) }
        }
        composeRule.onNodeWithText("다시 불러오기").performClick()
        composeRule.onNodeWithText("불러오기 취소").performClick()
        assertEquals(listOf("reload", "remove"), calls)
    }

    private fun forEachSize(check: (String) -> Unit) {
        for (w in listOf<Dp>(320.dp, 360.dp)) for (scale in listOf(1.0f, 1.5f, 2.0f)) {
            width = w
            fontScale = scale
            composeRule.waitForIdle()
            check("폭 $w 글꼴 $scale")
        }
    }

    private fun assertNotCut(label: String, text: String) {
        val layout = textLayout(text)
        assertEquals("$label '$text' 줄 수", 1, layout.lineCount)
        assertFalse("$label '$text' 말줄임됨", layout.isLineEllipsized(0))
        assertFalse("$label '$text' 위아래가 잘림", layout.didOverflowHeight)
    }

    /** 줄바꿈은 허용하고 말줄임·잘림만 막는다 */
    private fun assertShownToTheEnd(label: String, text: String) {
        val layout = textLayout(text)
        val last = layout.lineCount - 1
        assertFalse("$label '$text' 말줄임됨", layout.isLineEllipsized(last))
        assertEquals("$label '$text' 끝까지 보임", text.length, layout.getLineEnd(last))
        assertFalse("$label '$text' 위아래가 잘림", layout.didOverflowHeight)
    }

    private fun textLayout(text: String): TextLayoutResult = mutableListOf<TextLayoutResult>().also { results ->
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
    }.first()

    private fun log(n: Int) = StudyLog.write(
        title = "기록 $n", contents = listOf("단어 외우기", "문제 풀기"), completedContents = listOf(true, false),
        time = 3_600_000L, startedAt = 0L
    ).copy(id = "$n")

    private companion object {
        const val SHEET = "sheet"
        const val DEFAULT_TITLE = "2026년 12월 18일 20:53 ~ 20:55"
        val SHEET_HEIGHT = 560.dp
        val POT = Pot.EMPTY.copy(id = "pot1", name = "정보처리기사", tagName = "자격증")
    }
}
