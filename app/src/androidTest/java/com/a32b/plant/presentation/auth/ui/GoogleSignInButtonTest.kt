package com.a32b.plant.presentation.auth.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 구글 로그인 버튼의 로딩 상태 (#1025)
 * TalkBack 진행 안내는 ProcessingSpinnerAnnounceTest가 확인한다
 */
@RunWith(AndroidJUnit4::class)
class GoogleSignInButtonTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var isLoading by mutableStateOf(false)
    private var clicks = 0

    @Test
    fun loading_blocksTouch_andWorksAfter() {
        setButton()

        tap()
        assertEquals(1, clicks)

        isLoading = true
        composeRule.waitForIdle()
        button().assertIsNotEnabled()
        tap()
        assertEquals("로그인 중에 버튼이 눌림", 1, clicks)

        isLoading = false
        composeRule.waitForIdle()
        button().assertIsEnabled()
        tap()
        assertEquals("로그인이 끝난 뒤 버튼이 눌리지 않음", 2, clicks)
    }

    @Test
    fun loading_keepsSize_oneLine() {
        setButton()
        assertSizeKeptWhileLoading()
    }

    @Test
    fun loading_keepsSize_twoLinesWithLargeFont() {
        setButton(width = 200.dp, fontScale = 2f)
        val height = button().fetchSemanticsNode().size.height
        // 한 줄이면 64dp(줄 높이 20sp의 2배 + 위아래 여백 24dp)를 넘지 않으므로, 이보다 크면 두 줄이다
        assertTrue("글자가 두 줄이 되지 않음: ${height}px", height > 64 * DENSITY + 1)
        assertSizeKeptWhileLoading()
    }

    @Test
    fun loading_showsOnlySpinner_light() = assertOnlySpinnerWhileLoading(darkTheme = false)

    @Test
    fun loading_showsOnlySpinner_dark() = assertOnlySpinnerWhileLoading(darkTheme = true)

    private fun assertSizeKeptWhileLoading() {
        val before = button().fetchSemanticsNode().size
        isLoading = true
        composeRule.waitForIdle()
        assertEquals(before, button().fetchSemanticsNode().size)
    }

    /** 배경·테두리는 그대로이고, 스피너 자리 밖에는 로고·글자가 남지 않으며, 스피너는 글자색인지 픽셀로 본다 */
    private fun assertOnlySpinnerWhileLoading(darkTheme: Boolean) {
        // 시계가 자동으로 가면 테스트 환경이 무한 애니메이션을 멈춘다. 스피너가 실제로 돌아간 모습을 찍으려고 시계를 직접 넘긴다
        composeRule.mainClock.autoAdvance = false
        setButton(darkTheme = darkTheme)
        composeRule.mainClock.advanceTimeBy(500)
        val before = capture()
        val background = before.getPixel(before.width / 8, before.height / 2)
        val textColor = mostContrasting(before, background)

        isLoading = true
        composeRule.mainClock.advanceTimeBy(700)
        val loading = capture()

        val centerX = loading.width / 2
        val spinnerHalf = (11 * DENSITY).toInt() // 스피너 지름 20dp의 절반 + 여유 1dp
        var spinnerPixels = 0
        for (y in 0 until loading.height) for (x in 0 until loading.width) {
            val inSpinner = x in centerX - spinnerHalf..centerX + spinnerHalf
            val inContent = y in loading.height / 4..loading.height * 3 / 4 && x in loading.width / 8..loading.width * 7 / 8
            when {
                inSpinner && inContent -> if (loading.getPixel(x, y) == textColor) spinnerPixels++
                inContent -> assertEquals("($x, $y)에 로고나 글자가 남음", background, loading.getPixel(x, y))
                else -> assertEquals("($x, $y)의 배경·테두리가 바뀜", before.getPixel(x, y), loading.getPixel(x, y))
            }
        }
        assertTrue("글자색 스피너가 보이지 않음", spinnerPixels > 0)
    }

    private fun mostContrasting(bitmap: Bitmap, background: Int): Int {
        // 로고(왼쪽)를 피해 글자가 있는 오른쪽 절반에서 배경과 가장 차이 나는 색을 고른다
        var best = background
        for (y in bitmap.height / 4..bitmap.height * 3 / 4) for (x in bitmap.width / 2..bitmap.width * 7 / 8) {
            val pixel = bitmap.getPixel(x, y)
            if (distance(pixel, background) > distance(best, background)) best = pixel
        }
        return best
    }

    private fun distance(a: Int, b: Int): Int =
        listOf(16, 8, 0).sumOf { shift -> kotlin.math.abs((a shr shift and 0xFF) - (b shr shift and 0xFF)) }

    private fun capture(): Bitmap =
        composeRule.onNodeWithTag(TAG).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

    // 막힌 버튼도 실제 터치처럼 확인하려고 좌표로 누른다
    private fun tap() {
        composeRule.onNodeWithTag(TAG).performTouchInput { down(center); up() }
        composeRule.waitForIdle()
    }

    private fun button() = composeRule.onNode(hasText("Google로 계속하기") and hasClickAction())

    private fun setButton(darkTheme: Boolean = false, width: Dp = 300.dp, fontScale: Float = 1f) {
        composeRule.setContent {
            PlantTheme(darkTheme = darkTheme) {
                CompositionLocalProvider(LocalDensity provides Density(DENSITY, fontScale)) {
                    Box(Modifier.testTag(TAG)) {
                        GoogleSignInButton(
                            onClick = { clicks++ },
                            modifier = Modifier.width(width),
                            isLoading = isLoading
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "googleButton"
        const val DENSITY = 2f
    }
}
