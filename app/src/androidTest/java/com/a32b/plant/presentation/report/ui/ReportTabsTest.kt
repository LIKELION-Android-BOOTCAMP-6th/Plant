package com.a32b.plant.presentation.report.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.report.viewmodel.ReportTab
import com.a32b.plant.presentation.report.viewmodel.ReportUiState
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 리포트 일간·월간 칩: 보이는 높이는 36dp, 터치 영역은 48dp (#880) */
@RunWith(AndroidJUnit4::class)
class ReportTabsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val selected = mutableListOf<ReportTab>()

    private fun setContent(fontScale: Float) = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            PlantTheme(darkTheme = false) {
                Box(Modifier.requiredWidth(360.dp)) {
                    ReportContent(
                        state = STATE,
                        onPreviousMonth = {},
                        onNextMonth = {},
                        onDateSelected = {},
                        onTabSelected = { selected += it },
                        onRetry = {}
                    )
                }
            }
        }
    }

    /** 칩 위·아래로 5dp 벗어난 곳(48dp 안)은 눌리고, 8dp 벗어난 곳(48dp 밖)은 눌리지 않음 */
    @Test
    fun tab_is36dp_andTouchAreaIs48dp() {
        setContent(1f)
        val tab = composeRule.onNodeWithText("월간")
        val bounds = tab.getUnclippedBoundsInRoot()
        assertEquals(36f, (bounds.bottom - bounds.top).value, 0.5f)

        tab.performTouchInput { click(Offset(centerX, -5.dp.toPx())) }
        tab.performTouchInput { click(Offset(centerX, height + 5.dp.toPx())) }
        composeRule.runOnIdle { assertEquals(listOf(ReportTab.MONTHLY, ReportTab.MONTHLY), selected) }

        tab.performTouchInput { click(Offset(centerX, -8.dp.toPx())) }
        tab.performTouchInput { click(Offset(centerX, height + 8.dp.toPx())) }
        composeRule.runOnIdle { assertEquals("48dp 밖", 2, selected.size) }
    }

    /** 글꼴 2.0에서 글자가 잘리지 않음 — 높이가 고정이면 Text도 그 높이로 눌려, 위치가 아니라 글자 높이로 확인한다 */
    @Test
    fun tabText_fitsAtMaxFont() {
        setContent(2f)
        for (text in listOf("일간", "월간")) {
            val results = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
                .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val r = results.first()
            assertFalse("$text: 높이 넘침 ${r.multiParagraph.height}/${r.size.height}px", r.didOverflowHeight)
        }
    }

    private companion object {
        val STATE = ReportUiState(isLoading = false)
    }
}
