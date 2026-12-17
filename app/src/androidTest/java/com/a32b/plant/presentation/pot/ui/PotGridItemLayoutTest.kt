package com.a32b.plant.presentation.pot.ui

import com.a32b.plant.domain.type.PotType
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 내 화분 카드(PotGridItem): 이름 / 공부 시간 / 태그 세 줄 배치 (#826)
 *
 * - 칸 폭은 360dp 화면의 3열 그리드 한 칸: (360 - 좌우 여백 16dp×2 - 칸 사이 12dp×2) ÷ 3 ≈ 101.3dp → 101dp
 * - 글꼴 배율은 LocalDensity의 fontScale로 바꾼다 (ReportSummaryMetricsLargeFontTest와 같은 방식).
 *   Density(density, fontScale)도 기기 설정과 같은 비선형 배율을 쓴다 (fontScale 1.03 이상, ui-unit FontScaling.android.kt)
 */
@RunWith(AndroidJUnit4::class)
class PotGridItemLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** 글꼴 배율마다 카드를 새로 그려(key) [check]를 부른다 */
    private fun forEachFontScale(potName: String, tagName: String, check: (fontScale: Float) -> Unit) {
        var fontScale by mutableFloatStateOf(FONT_SCALES.first())
        composeRule.setContent {
            key(fontScale) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    PlantTheme(darkTheme = false) {
                        Box(modifier = Modifier.requiredWidth(CELL_WIDTH).testTag(CELL_TAG)) {
                            PotGridItem(
                                potName = potName,
                                tagName = tagName,
                                potLevel = 3,
                                potType = PotType.DEFAULT,
                                totalStudyingTime = TIME_MILLIS,
                                onClick = {}
                            )
                        }
                    }
                }
            }
        }
        for (scale in FONT_SCALES) {
            composeRule.runOnIdle { fontScale = scale }
            composeRule.waitForIdle()
            check(scale)
        }
    }

    private fun cellBounds(): DpRect = composeRule.onNodeWithTag(CELL_TAG).getUnclippedBoundsInRoot()

    private fun bounds(text: String): DpRect =
        composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun layoutOf(text: String): TextLayoutResult {
        val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first()
    }

    private fun centerX(r: DpRect) = (r.left.value + r.right.value) / 2

    @Test
    fun 짧은_이름과_태그는_이름_시간_태그_순서로_가운데_정렬되고_칸_안에_겹치지_않는다() {
        forEachFontScale(potName = SHORT_NAME, tagName = SHORT_TAG) { scale ->
            val cell = cellBounds()
            val rows = listOf("이름" to bounds(SHORT_NAME), "시간" to bounds(TIME_TEXT), "태그" to bounds(SHORT_TAG))
            for ((label, r) in rows) {
                assertEquals("글꼴 ${scale}배 $label 가로 가운데", centerX(cell), centerX(r), TOLERANCE)
                assertTrue(
                    "글꼴 ${scale}배 $label $r 이(가) 칸 $cell 밖으로 나감",
                    r.left.value >= cell.left.value - TOLERANCE && r.right.value <= cell.right.value + TOLERANCE &&
                        r.bottom.value <= cell.bottom.value + TOLERANCE
                )
            }
            rows.zipWithNext { (upperLabel, upper), (lowerLabel, lower) ->
                assertTrue(
                    "글꼴 ${scale}배 $upperLabel($upper)이 $lowerLabel($lower) 위에 겹치지 않게 있지 않음",
                    upper.bottom.value <= lower.top.value + TOLERANCE
                )
            }
        }
    }

    @Test
    fun 태그가_빈_값이면_태그_줄이_없고_시간이_마지막_줄() {
        forEachFontScale(potName = SHORT_NAME, tagName = "") { scale ->
            assertEquals(
                "글꼴 ${scale}배 시간 줄 아래 빈 자리",
                cellBounds().bottom.value,
                bounds(TIME_TEXT).bottom.value,
                TOLERANCE
            )
        }
    }

    @Test
    fun 긴_이름과_긴_태그는_각각_한_줄_말줄임() {
        forEachFontScale(potName = LONG_NAME, tagName = LONG_TAG) { scale ->
            for (text in listOf(LONG_NAME, LONG_TAG)) {
                val r = layoutOf(text)
                assertEquals("글꼴 ${scale}배 $text 줄 수", 1, r.lineCount)
                assertTrue("글꼴 ${scale}배 $text 말줄임 안 됨", r.isLineEllipsized(0))
            }
        }
    }

    companion object {
        private const val CELL_TAG = "cell"
        private val CELL_WIDTH = 101.dp
        private const val TOLERANCE = 0.5f
        private val FONT_SCALES = listOf(1f, 1.3f, 2f)

        // 1시간 5분
        private const val TIME_MILLIS = (60 + 5) * 60 * 1000L
        private const val TIME_TEXT = "1시간 5분"

        private const val SHORT_NAME = "영어"
        private const val SHORT_TAG = "외국어"
        private const val LONG_NAME = "토익 900점 달성을 위한 아침 단어 암기 화분"
        private const val LONG_TAG = "자격증 시험 준비 어학 영역 아주 긴 태그 이름"
    }
}
