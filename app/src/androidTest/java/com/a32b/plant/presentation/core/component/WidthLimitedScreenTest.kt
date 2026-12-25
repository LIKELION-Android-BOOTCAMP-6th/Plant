package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.home.ui.AttendanceDialogContent
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 넓은 화면(태블릿 가로 등)에서만 내용 폭이 제한되고, 폰 폭에서는 그대로인지 확인한다 (#613) */
@RunWith(AndroidJUnit4::class)
class WidthLimitedScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** 밀도를 바꿔 테스트 창의 폭이 [widthDp]dp가 되게 한다 */
    private fun setContentWithWidth(widthDp: Int, content: @Composable () -> Unit) {
        composeRule.setContent {
            val windowWidthPx = LocalWindowInfo.current.containerSize.width
            density = windowWidthPx / widthDp.toFloat()
            CompositionLocalProvider(LocalDensity provides Density(density, 1f)) { PlantTheme(darkTheme = false) { content() } }
        }
        composeRule.waitForIdle()
    }

    private var density = 1f

    private fun boundsOf(tag: String): Rect = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
    private val rootBounds: Rect get() = composeRule.onRoot().fetchSemanticsNode().boundsInRoot

    @Test
    fun wideScreen_contentIsCenteredWithMaxWidth() {
        setContentWithWidth(1280) { WidthLimitedScreen { Box(Modifier.fillMaxSize().testTag(CONTENT)) } }

        val bounds = boundsOf(CONTENT)
        assertEquals(600f * density, bounds.width, 1f)
        assertEquals(rootBounds.center.x, bounds.center.x, 1f)
        assertEquals(rootBounds.height, bounds.height, 0f)
    }

    @Test
    fun phoneWidth_contentFillsScreen() {
        setContentWithWidth(411) { WidthLimitedScreen { Box(Modifier.fillMaxSize().testTag(CONTENT)) } }

        assertEquals(rootBounds, boundsOf(CONTENT))
    }

    @Test
    fun wideScreen_attendanceDialogIsNotStretched() {
        setContentWithWidth(1280) { AttendanceDialogContent() }

        // 출석하기 버튼은 창 폭에서 안쪽 여백(16dp × 2)을 뺀 폭을 채운다
        val button = composeRule.onNodeWithText("출석하기").fetchSemanticsNode().boundsInRoot
        assertEquals((480f * 0.92f - 32f) * density, button.width, 2f)
    }

    @Test
    fun phoneWidth_attendanceDialogKeepsItsRatio() {
        setContentWithWidth(411) { AttendanceDialogContent() }

        val button = composeRule.onNodeWithText("출석하기").fetchSemanticsNode().boundsInRoot
        assertEquals((411f * 0.92f - 32f) * density, button.width, 2f)
    }

    private companion object {
        const val CONTENT = "content"
    }
}
