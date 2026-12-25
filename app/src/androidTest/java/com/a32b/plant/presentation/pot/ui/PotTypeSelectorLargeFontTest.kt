package com.a32b.plant.presentation.pot.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 글꼴을 키웠을 때 새 화분 만들기의 "화분 종류" 이름 줄바꿈·칸 높이 (#987)
 *
 * - 칸 폭이 80dp로 고정이라 화면 폭은 하나만 두고, 화면 밀도·글꼴 배율을 LocalDensity로 바꿔 확인한다
 * - 줄 수·보이는 글자 수·줄인 크기는 onNameTextLayout으로 받은, 실제로 그린 배치로 확인한다
 */
@RunWith(AndroidJUnit4::class)
class PotTypeSelectorLargeFontTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class Combo(val density: Float, val fontScale: Float, val selected: PotType = PotType.DEFAULT)

    private val layouts = mutableMapOf<PotType, TextLayoutResult>()

    /** 조합마다 새로 그려(key) [check]를 부른다. 비교용으로 이름과 같은 스타일의 한 줄 글자([REFERENCE_TEXT])도 그린다 */
    private fun forEachCombo(combos: List<Combo>, check: (Combo) -> Unit) {
        var current by mutableStateOf(combos.first())
        composeRule.setContent {
            key(current) {
                CompositionLocalProvider(LocalDensity provides Density(current.density, current.fontScale)) {
                    PlantTheme(darkTheme = false) {
                        Column {
                            Text(REFERENCE_TEXT, style = MaterialTheme.typography.bodySmall)
                            Box(modifier = Modifier.requiredWidth(320.dp)) {
                                PotTypeSelector(
                                    types = PotType.entries,
                                    selected = current.selected,
                                    enabled = true,
                                    onSelect = {},
                                    onNameTextLayout = { type, result -> layouts[type] = result }
                                )
                            }
                        }
                    }
                }
            }
        }
        for (combo in combos) {
            composeRule.runOnIdle {
                if (combo != current) layouts.clear()
                current = combo
            }
            composeRule.waitForIdle()
            check(combo)
        }
    }

    private fun cells(): List<SemanticsNode> =
        composeRule.onAllNodes(isSelectable()).fetchSemanticsNodes().also { assertEquals(PotType.entries.size, it.size) }

    /** 모든 조합: 이름이 모두 한 줄로 끝까지 보이고, 들어가는 이름은 원래 크기(12sp) 그대로다 */
    @Test
    fun names_oneLineFullyVisible() = forEachCombo(COMBOS) { c ->
        for (type in PotType.entries) {
            val result = requireNotNull(layouts[type]) { "$c: ${type.displayName} 배치 결과 없음" }
            val message = "$c: ${type.displayName}"
            assertEquals("$message 줄 수", 1, result.lineCount)
            assertEquals("$message 보이는 글자 수", type.displayName.length, result.getLineEnd(0, visibleEnd = true))
            assertFalse("$message 말줄임", result.isLineEllipsized(0))

            val size = result.layoutInput.style.fontSize.value
            val keepsSize = when (type) {
                PotType.CACTUS1, PotType.BAMBOO1 -> true
                PotType.DEFAULT, PotType.SUNFLOWER1 -> c.fontScale <= 1.3f
                PotType.XMAS1 -> c.fontScale == 1.0f
            }
            if (keepsSize) assertEquals("$message 글자 크기", NAME_SP, size, 0.01f)
            else assertTrue("$message 줄인 크기 $size", size < NAME_SP)
        }
    }

    /** 모든 조합: 이름을 줄인 칸도 높이가 같다 (위아래 여백 8dp + 그림 64dp + 원래 크기 한 줄) */
    @Test
    fun cells_sameHeight() = forEachCombo(COMBOS) { c ->
        val textHeight = composeRule.onNodeWithText(REFERENCE_TEXT).fetchSemanticsNode().size.height
        val expected = with(Density(c.density)) { 8.dp.roundToPx() * 2 + 64.dp.roundToPx() } + textHeight
        cells().forEachIndexed { i, cell ->
            assertEquals("$c: ${PotType.entries[i].displayName} 칸 높이(px)", expected, cell.size.height)
        }
    }

    /** 모든 조합: 어느 종류를 골라도 이름이 테두리(3dp) 안쪽에 있고 칸 가운데에 있다 */
    @Test
    fun selectedName_insideBorder() {
        val combos = COMBOS.flatMap { c -> PotType.entries.map { c.copy(selected = it) } }
        forEachCombo(combos) { c ->
            val cell = cells()[c.selected.ordinal]
            val name = composeRule.onNodeWithText(c.selected.displayName, useUnmergedTree = true).fetchSemanticsNode()
            val border = with(Density(c.density)) { 3.dp.toPx() }
            val left = name.positionInRoot.x - cell.positionInRoot.x
            val right = cell.size.width - left - name.size.width
            assertTrue("$c: 왼쪽 $left / 테두리 $border", left >= border - TOLERANCE_PX)
            assertTrue("$c: 오른쪽 $right / 테두리 $border", right >= border - TOLERANCE_PX)
            assertEquals("$c: 가로 가운데", left, right, TOLERANCE_PX)
        }
    }

    /** 최소 크기로 줄여도 넘치면 말줄임한다. 그만큼 긴 이름이 아직 없어 글꼴 배율을 더 키워 확인한다 */
    @Test
    fun tooLongName_ellipsized() = forEachCombo(listOf(Combo(density = 2.625f, fontScale = 3.0f))) { c ->
        val result = requireNotNull(layouts[PotType.XMAS1])
        assertEquals("$c: 줄 수", 1, result.lineCount)
        assertTrue("$c: 말줄임", result.isLineEllipsized(0))
    }

    private companion object {
        const val REFERENCE_TEXT = "기준"
        // 이름 원래 크기 (bodySmall)
        const val NAME_SP = 12f
        // px 반올림 오차 (여백·가운데 맞춤이 각각 반올림된다)
        const val TOLERANCE_PX = 1f
        // 1080px 기기의 dpi 540·450·420, 720px 기기의 dpi 320·360
        val COMBOS = listOf(3.375f, 2.8125f, 2.625f, 2f, 2.25f).flatMap { density ->
            listOf(1.0f, 1.3f, 2.0f).map { Combo(density, it) }
        }
    }
}
