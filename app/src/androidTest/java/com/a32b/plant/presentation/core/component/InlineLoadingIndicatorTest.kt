package com.a32b.plant.presentation.core.component

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 덮개 없는 로딩 표시([InlineLoadingIndicator]) 확인 (#827)
 *
 * - 표시 지연: 테스트 시계(mainClock)를 멈추고 시간을 직접 넘겨, 느린 응답(300ms 넘게 로딩)과 빠른 응답(300ms 안에 끝남)을 재현한다
 * - 자리: 크기를 정하지 않은 modifier에서도 표시 전·후 높이가 같은지 본다
 * - 터치: 표시를 아래 버튼 위에 겹쳐 그리고 표시 자리를 눌러, 아래 버튼까지 눌리는지 본다.
 *   대조군 [LoadingBox]는 같은 조건에서 아래 버튼이 눌리지 않아야 한다 (테스트가 막힘을 잡을 수 있는지 확인)
 */
@RunWith(AndroidJUnit4::class)
class InlineLoadingIndicatorTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val progress = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    private fun assertProgressCount(count: Int) = composeRule.onAllNodes(progress).assertCountEquals(count)

    @Test
    fun slowLoading_showsOnlyAfterDelay() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PlantTheme(darkTheme = false) { InlineLoadingIndicator(Modifier.size(100.dp)) }
        }

        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS - 50)
        assertProgressCount(0)

        composeRule.mainClock.advanceTimeBy(100)
        assertProgressCount(1)
    }

    @Test
    fun fastLoading_neverShows() {
        var isLoading by mutableStateOf(true)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                if (isLoading) InlineLoadingIndicator(Modifier.size(100.dp))
            }
        }

        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS - 100)
        assertProgressCount(0)

        isLoading = false   // 300ms 안에 응답이 와서 로딩이 끝남
        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS * 2)
        assertProgressCount(0)
    }

    @Test
    fun recomposingWhileLoading_doesNotRestartDelay() {
        // 검색어를 이어 입력하는 동안처럼, 로딩이 이어지는 중에 다시 그려져도 지연은 처음부터 세지 않는다
        var sizeDp by mutableStateOf(100)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PlantTheme(darkTheme = false) { InlineLoadingIndicator(Modifier.size(sizeDp.dp)) }
        }

        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS - 100)
        sizeDp = 120
        composeRule.mainClock.advanceTimeBy(150)   // 처음부터 약 350ms, 다시 그린 뒤로는 약 150ms
        assertProgressCount(1)
    }

    @Test
    fun zeroDelay_showsImmediately() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PlantTheme(darkTheme = false) { InlineLoadingIndicator(Modifier.size(100.dp), showDelayMillis = 0L) }
        }
        composeRule.mainClock.advanceTimeByFrame()
        assertProgressCount(1)
    }

    @Test
    fun unsizedModifier_keepsSameHeightBeforeAndAfterShowing() {
        // 크기를 정하지 않은 modifier(여백만)여도 표시 전에 같은 자리를 비워 둬, 보일 때 아래 내용이 밀리지 않는다
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                InlineLoadingIndicator(Modifier.padding(16.dp).testTag(OVERLAY_TAG))
            }
        }

        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS - 50)
        assertProgressCount(0)
        composeRule.onNodeWithTag(OVERLAY_TAG).assertHeightIsEqualTo(32.dp)

        composeRule.mainClock.advanceTimeBy(100)
        assertProgressCount(1)
        composeRule.onNodeWithTag(OVERLAY_TAG).assertHeightIsEqualTo(32.dp)
    }

    @Test
    fun touchPassesThroughToContentBelow() {
        assertEquals(1, clicksBelow(overlay = { InlineLoadingIndicator(it, showDelayMillis = 0L) }))
    }

    @Test
    fun control_loadingBoxBlocksTouch() {
        assertEquals(0, clicksBelow(overlay = { LoadingBox(it) }))
    }

    /** 아래 버튼 위에 [overlay]를 겹쳐 그리고(필터·FAB 위 로딩 표시와 같은 zIndex 3) 겹친 자리를 한 번 눌렀을 때 아래 버튼이 눌린 횟수 */
    private fun clicksBelow(overlay: @androidx.compose.runtime.Composable (Modifier) -> Unit): Int {
        var clicks = 0
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                Box(Modifier.size(200.dp)) {
                    Box(Modifier.fillMaxSize().clickable { clicks++ })
                    overlay(Modifier.fillMaxSize().zIndex(3f).testTag(OVERLAY_TAG))
                }
            }
        }
        composeRule.onNodeWithTag(OVERLAY_TAG).performTouchInput { click(center) }
        composeRule.waitForIdle()
        return clicks
    }

    private companion object {
        const val OVERLAY_TAG = "overlay"
    }
}
