package com.a32b.plant.presentation.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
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
 * 홈 카드 "업그레이드 진행도" 줄 (#843)
 *
 * - 화면 폭은 Box 폭으로, 글꼴 배율은 LocalDensity의 fontScale로 바꿔 확인한다
 * - 줄 폭 = 화면 폭(480dp 이하) - 본문 좌우 여백 16dp×2(HomeBodyLayout) - 카드 안 좌우 여백 20dp×2(MainPlantCard)
 *   (본문은 widthIn(max = 480.dp) 안에 여백을 두므로 480dp보다 넓은 화면에서는 줄 폭이 408dp로 고정)
 * - 줄을 IntrinsicSize.Min 높이 안에 넣어, 카드 최소 높이 계산(minIntrinsicHeight, #376)이 실제 배치 높이보다 모자라지 않은지도 확인한다
 * - 같은 검사를 RTL 배치 방향에서도 돌린다 (끝 = LTR 오른쪽, RTL 왼쪽)
 */
@RunWith(AndroidJUnit4::class)
class LevelUpProgressHeaderTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Composable
    private fun Frame(screenWidth: Dp, fontScale: Float, text: String, direction: LayoutDirection) {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, fontScale),
            LocalLayoutDirection provides direction
        ) {
            PlantTheme(darkTheme = false) {
                Box(
                    modifier = Modifier
                        .testTag(FRAME_TAG)
                        .requiredWidth(screenWidth - SCREEN_TO_LINE_PADDING)
                        .height(IntrinsicSize.Min)
                ) {
                    LevelUpProgressHeader(progressText = text)
                }
            }
        }
    }

    private data class Combo(
        val screenWidth: Dp,
        val fontScale: Float,
        val text: String,
        val direction: LayoutDirection = LayoutDirection.Ltr
    )

    /** 조합마다 새로 그려(key) [check]를 부른다 */
    private fun forEachCombo(combos: List<Combo>, check: (Combo) -> Unit) {
        var current by mutableStateOf(combos.first())
        composeRule.setContent {
            key(current) { Frame(current.screenWidth, current.fontScale, current.text, current.direction) }
        }
        for (combo in combos) {
            composeRule.runOnIdle { current = combo }
            composeRule.waitForIdle()
            check(combo)
        }
    }

    private fun allCombos(direction: LayoutDirection = LayoutDirection.Ltr): List<Combo> =
        SCREEN_WIDTHS.flatMap { w -> FONT_SCALES.flatMap { f -> TEXTS.map { t -> Combo(w, f, t, direction) } } }

    /**
     * 화면에 그려진 위치 (dp)
     * - getUnclippedBoundsInRoot는 위치 + 원래 크기라 긴 값을 줄여 그린 비율(graphicsLayer scale)이 빠진다
     * - 줄 밖으로 넘친 것도 잡으려고, 변환을 반영하고 잘라내지 않는 localBoundingBoxOf(clipBounds = false)를 쓴다
     */
    private fun bounds(text: String): DpRect {
        val coordinates = composeRule.onNodeWithText(text).fetchSemanticsNode().layoutInfo.coordinates
        val rect = coordinates.findRootCoordinates().localBoundingBoxOf(coordinates, clipBounds = false)
        return with(composeRule.density) { DpRect(rect.left.toDp(), rect.top.toDp(), rect.right.toDp(), rect.bottom.toDp()) }
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first()
    }

    private fun isOneLine(label: DpRect, value: DpRect) = kotlin.math.abs(label.top.value - value.top.value) < TOLERANCE_DP

    /**
     * 모든 조합 공통
     * - 진행 값은 한 줄 (글자 중간에서 쪼개지지 않음)·줄 안에 들어감·줄 끝에 붙음, 제목은 줄 시작에 붙음
     * - 같은 줄이면 제목과 최소 8dp 떨어짐, 다음 줄이면 제목 아래
     * - 최소 높이(IntrinsicSize.Min)로 잡은 칸 안에 두 글자가 다 들어감
     */
    private fun assertLaidOut(c: Combo) {
        val name = "${c.direction}, 화면 ${c.screenWidth}, 글꼴 ${c.fontScale}, \"${c.text}\""
        val ltr = c.direction == LayoutDirection.Ltr
        val frame = composeRule.onNodeWithTag(FRAME_TAG).getUnclippedBoundsInRoot()
        val label = bounds(LEVEL_UP_PROGRESS_LABEL)
        val value = bounds(c.text)

        val r = layoutOf(c.text)
        assertEquals("$name: 진행 값 줄 수", 1, r.lineCount)
        assertFalse("$name: 진행 값 잘림", r.multiParagraph.didExceedMaxLines)

        assertTrue(
            "$name: 진행 값이 줄 밖 [${value.left}, ${value.right}]",
            value.left.value >= frame.left.value - TOLERANCE_DP && value.right.value <= frame.right.value + TOLERANCE_DP
        )
        assertEquals("$name: 진행 값 끝", if (ltr) frame.right.value else frame.left.value, if (ltr) value.right.value else value.left.value, TOLERANCE_DP)
        assertEquals("$name: 제목 시작", if (ltr) frame.left.value else frame.right.value, if (ltr) label.left.value else label.right.value, TOLERANCE_DP)

        if (isOneLine(label, value)) {
            val gap = if (ltr) value.left.value - label.right.value else label.left.value - value.right.value
            assertTrue("$name: 간격 $gap dp", gap >= MIN_GAP_DP - TOLERANCE_DP)
        } else {
            assertTrue("$name: 진행 값이 제목과 겹침", value.top.value >= label.bottom.value - TOLERANCE_DP)
        }

        assertTrue("$name: 최소 높이 칸 밖으로 나감 ${value.bottom}/${frame.bottom}", value.bottom.value <= frame.bottom.value + TOLERANCE_DP)
        assertTrue("$name: 제목이 최소 높이 칸 밖으로 나감", label.bottom.value <= frame.bottom.value + TOLERANCE_DP)
    }

    @Test
    fun progressText_neverSplit_keepsGap_fitsIntrinsicHeight() {
        forEachCombo(allCombos(), ::assertLaidOut)
    }

    /** RTL: 줄여 그린 값이 줄 밖(왼쪽)으로 밀리던 문제 (PR #850 리뷰) 포함, 같은 검사를 끝 방향만 바꿔 확인 */
    @Test
    fun rtl_progressText_neverSplit_keepsGap_fitsIntrinsicHeight() {
        forEachCombo(allCombos(LayoutDirection.Rtl), ::assertLaidOut)
    }

    /** 회귀 방지: 411dp·글꼴 1.0은 모든 문구가 지금처럼 한 줄 양 끝 */
    @Test
    fun normalScreen_defaultFont_oneLine() {
        forEachCombo(TEXTS.map { Combo(411.dp, 1.0f, it) }) { c ->
            assertTrue("\"${c.text}\" 한 줄이어야 함", isOneLine(bounds(LEVEL_UP_PROGRESS_LABEL), bounds(c.text)))
            assertEquals(
                "\"${c.text}\" 제목 왼쪽 끝",
                composeRule.onNodeWithTag(FRAME_TAG).getUnclippedBoundsInRoot().left.value,
                bounds(LEVEL_UP_PROGRESS_LABEL).left.value,
                TOLERANCE_DP
            )
        }
    }

    /** 이슈 재현 조건: 360dp·글꼴 2.0의 "1% (1분/1시간)"은 다음 줄로 통째로 내려감 */
    @Test
    fun issueCondition_valueMovesToNextLine() {
        forEachCombo(listOf(Combo(360.dp, 2.0f, ISSUE_TEXT))) {
            val label = bounds(LEVEL_UP_PROGRESS_LABEL)
            val value = bounds(ISSUE_TEXT)
            assertFalse("다음 줄이어야 함", isOneLine(label, value))
        }
    }

    private companion object {
        const val FRAME_TAG = "level_up_progress_frame"
        // 본문 좌우 16dp×2 + 카드 안 좌우 20dp×2
        val SCREEN_TO_LINE_PADDING = 72.dp
        // 411dp: 1080px ÷ 2.625, 360dp: 이슈 재현 조건, 320dp: 더 좁은 화면
        val SCREEN_WIDTHS = listOf(411.dp, 360.dp, 320.dp)
        val FONT_SCALES = listOf(1.0f, 1.3f, 1.5f, 2.0f)
        const val ISSUE_TEXT = "1% (1분/1시간)"
        // 문구 종류 (LevelUpProgress.kt): 퍼센트 + 시간("1분 미만"·"n시간 n분" 포함), "최고 레벨"
        // (완료 화분도 레벨로만 정해져 이 둘 중 하나)
        // 가장 긴 문구: Lv.5 구간(70시간 → 150시간)의 "99% (79시간 59분/80시간)"
        val TEXTS = listOf(ISSUE_TEXT, "0% (1분 미만/80시간)", "99% (79시간 59분/80시간)", "100% (80시간/80시간)", "최고 레벨")
        const val MIN_GAP_DP = 8f
        // px 반올림 오차 허용
        const val TOLERANCE_DP = 1f
    }
}
