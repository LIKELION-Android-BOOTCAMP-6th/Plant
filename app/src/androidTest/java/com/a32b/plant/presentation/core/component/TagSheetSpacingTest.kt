package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 태그 선택 창의 칩 간격과 누르는 영역 (#1021)
 *
 * 폭은 requiredWidth로, 글꼴 배율은 LocalDensity의 fontScale로 바꾼다 (TagFilterRowLargeFontTest와 같은 방식)
 */
@RunWith(AndroidJUnit4::class)
class TagSheetSpacingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var combo by mutableStateOf(360.dp to 1f)
    private var picked: List<Tag>? = null

    private fun setSheet(init: List<Tag> = emptyList(), enable: Boolean = true) {
        composeRule.setContent {
            key(combo) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, combo.second)) {
                    PlantTheme(darkTheme = false) {
                        Box(Modifier.requiredWidth(combo.first).testTag(SHEET)) {
                            TagSheet(TagCategory.ALL, init = init, enable = enable) { picked = it.toList() }
                        }
                    }
                }
            }
        }
    }

    private fun show(width: Dp, fontScale: Float) {
        composeRule.runOnIdle { combo = width to fontScale }
        composeRule.waitForIdle()
    }

    /** 눈에 보이는 칩 범위 (바깥 여백과 최소 크기로 넓힌 자리는 빠진다) */
    private fun chip(tag: Tag): Rect = composeRule.onNodeWithText(tag.name).fetchSemanticsNode().boundsInRoot

    /** 화면에 놓인 줄 단위로 묶은 칩 */
    private fun rows(): List<List<Pair<Tag, Rect>>> =
        TagCategory.ALL.map { it to chip(it) }.groupBy { it.second.top }.toSortedMap().values.toList()

    private fun Float.toDpValue() = this / composeRule.density.density

    /** 420dpi 에뮬레이터에서 잰 위아래 간격: 최소 크기 48dp일 때 약 34dp, 32dp일 때 약 18dp. 밀도별 px 반올림을 고려해 ±2dp */
    @Test
    fun defaultFont_rowGapIsNarrow_andColumnGapIsEven() {
        setSheet()
        for (width in WIDTHS) {
            show(width, 1f)
            val rows = rows()
            assertTrue("$width: 두 줄 이상이어야 간격을 잴 수 있음", rows.size >= 2)
            rows.zipWithNext { upper, lower ->
                val gap = (lower.first().second.top - upper.first().second.bottom).toDpValue()
                assertTrue("$width: 위아래 간격 ${gap}dp", gap in 16f..20f)
            }
            rows.forEach { row ->
                row.zipWithNext { left, right ->
                    val gap = (right.second.left - left.second.right).toDpValue()
                    assertEquals("$width: ${left.first.name}-${right.first.name} 좌우 간격", 4f, gap, 1f)
                }
            }
        }
    }

    @Test
    fun largeFontNarrowWidth_noOverlap_noClipping() {
        setSheet()
        for (width in WIDTHS) for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
            show(width, fontScale)
            val sheet = composeRule.onNodeWithTag(SHEET).fetchSemanticsNode().boundsInRoot
            val chips = TagCategory.ALL.map { it to chip(it) }
            chips.forEachIndexed { index, (tag, rect) ->
                val label = "$width x$fontScale ${tag.name}"
                assertTrue("$label: 창 밖으로 나감", rect.left >= sheet.left && rect.right <= sheet.right && rect.bottom <= sheet.bottom)
                chips.drop(index + 1).forEach { (other, otherRect) ->
                    assertFalse("$label: ${other.name}과 겹침", rect.overlaps(otherRect))
                }
                val layout = layoutOf(tag)
                assertEquals("$label: 글자가 여러 줄", 1, layout.lineCount)
                assertFalse("$label: 글자 높이 잘림", layout.didOverflowHeight)
            }
        }
    }

    @Test
    fun tapBetweenRows_picksOnlyNearestTag() {
        setSheet()
        show(320.dp, 1f)
        val rows = rows()
        rows.zipWithNext { upperRow, lowerRow ->
            val (upper, upperRect) = upperRow.first()
            val (lower, lowerRect) = lowerRow.first()
            val x = minOf(upperRect.center.x, lowerRect.center.x)
            val gap = lowerRect.top - upperRect.bottom

            // 칩 안쪽 가장자리와, 간격의 1/4 지점(각 칩에 더 가까운 쪽)
            for (y in listOf(upperRect.bottom - 2f, upperRect.bottom + gap / 4)) assertPicked(upper, Offset(x, y))
            for (y in listOf(lowerRect.top + 2f, lowerRect.top - gap / 4)) assertPicked(lower, Offset(x, y))
        }
    }

    @Test
    fun lockedTag_tapDoesNothing() {
        val locked = TagCategory.ALL.first()
        setSheet(init = listOf(locked), enable = false)
        composeRule.onNodeWithText(locked.name).assertIsNotEnabled()
        tap(chip(locked).center)
        assertEquals(null, picked)
    }

    private fun assertPicked(expected: Tag, position: Offset) {
        picked = null
        tap(position)
        assertEquals("$position", listOf(expected.name), picked?.map { it.name })
    }

    private fun tap(positionInRoot: Offset) {
        val sheet = composeRule.onNodeWithTag(SHEET)
        val origin = sheet.fetchSemanticsNode().boundsInRoot.topLeft
        sheet.performTouchInput { click(positionInRoot - origin) }
        composeRule.waitForIdle()
    }

    private fun layoutOf(tag: Tag): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(tag.name, useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first()
    }

    private companion object {
        const val SHEET = "sheet"
        val WIDTHS = listOf(320.dp, 360.dp, 411.dp)
    }
}
