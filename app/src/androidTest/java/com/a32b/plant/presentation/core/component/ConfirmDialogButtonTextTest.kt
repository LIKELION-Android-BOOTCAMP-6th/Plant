package com.a32b.plant.presentation.core.component

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.presentation.theme.LightColorScheme
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [ConfirmDialog] 버튼 글자의 줄 수와 가운데 정렬 (#878)
 *
 * - Dialog 안에는 테스트의 LocalDensity가 적용되지 않아, 글꼴 크기는 기기 설정을 따른다.
 *   다른 글꼴 크기는 `adb shell settings put system font_scale 1.1`(또는 2.0) 뒤 같은 테스트를 실행해 확인한다
 */
@RunWith(AndroidJUnit4::class)
class ConfirmDialogButtonTextTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun showDialog(confirmText: String, isSingleBtn: Boolean = false) {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                ConfirmDialog(
                    text = "제목",
                    isSingleBtn = isSingleBtn,
                    onDismiss = {},
                    onConfirm = {},
                    confirmBtnText = confirmText
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun boundsOf(matcher: SemanticsMatcher, unmerged: Boolean = false): Rect =
        composeRule.onNode(matcher, useUnmergedTree = unmerged).fetchSemanticsNode().boundsInRoot

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first()
    }

    /**
     * 글자가 잘리지 않고, 줄마다 실제로 그려진 글자의 좌우 끝 가운데가 버튼 가운데와 같은지
     * - 줄의 가로 위치는 캡처 픽셀로 잰다. semantics로 받은 TextLayoutResult는 한 줄일 때 실제 Text 폭이 아니라
     *   최대 폭 기준으로 배치돼, 가운데 정렬된 글자의 가로 위치가 화면과 다르다
     * - 글자 모양의 좌우 여백 차이 때문에 4px까지 허용한다
     */
    private fun assertCenteredAndNotClipped(text: String) {
        val button = boundsOf(hasClickAction() and hasText(text))
        val textBounds = boundsOf(hasText(text), unmerged = true)
        val layout = layoutOf(text)

        assertEquals("$text: 배치되지 않은 글자 있음", text.length, layout.getLineEnd(layout.lineCount - 1))
        assertFalse("$text: 글자 높이가 잘림", layout.didOverflowHeight)

        val pixels = composeRule.onNode(hasClickAction() and hasText(text)).captureToImage().toPixelMap()
        val textArgb = LightColorScheme.onSurface.toArgb()
        val textTop = textBounds.top - button.top
        for (line in 0 until layout.lineCount) {
            val rows = (textTop + layout.getLineTop(line)).toInt() until (textTop + layout.getLineBottom(line)).toInt()
            val columns = (0 until pixels.width).filter { x -> rows.any { y -> pixels[x, y].toArgb() == textArgb } }
            assertTrue("$text: ${line + 1}번째 줄에 글자 픽셀 없음", columns.isNotEmpty())
            val lineCenter = (columns.first() + columns.last() + 1) / 2f
            assertEquals("$text: ${line + 1}번째 줄이 가운데가 아님", pixels.width / 2f, lineCenter, 4f)
        }
    }

    @Test
    fun longConfirmText_isCenteredAndNotClipped() {
        showDialog("설정으로 이동")
        assertCenteredAndNotClipped("설정으로 이동")
        assertCenteredAndNotClipped("취소")
    }

    /** 여백을 줄여도 폭 360dp에서 여러 줄이 되는 긴 문구 — 줄마다 가운데 정렬 */
    @Test
    fun multiLineConfirmText_isCenteredAndNotClipped() {
        val text = "알림 설정 화면으로 이동하기"
        showDialog(text)
        assertCenteredAndNotClipped(text)
    }

    /** 수정 전에는 폭 360dp에서 글꼴 1.0이면 한 줄, 1.1이면 두 줄이었다 → 1.1로 실행해야 회귀를 잡는다 */
    @Test
    fun longConfirmText_isOneLineAndSameHeightAsCancel() {
        val configuration = composeRule.activity.resources.configuration
        assumeTrue("글꼴 1.3 이하·폭 360dp 이상에서만 확인", configuration.fontScale <= 1.3f && configuration.screenWidthDp >= 360)
        showDialog("설정으로 이동")

        assertEquals("줄 수", 1, layoutOf("설정으로 이동").lineCount)
        val cancel = boundsOf(hasClickAction() and hasText("취소"))
        val confirm = boundsOf(hasClickAction() and hasText("설정으로 이동"))
        assertEquals("버튼 높이", cancel.height, confirm.height, 0f)
        assertEquals("버튼 위쪽 위치", cancel.top, confirm.top, 0f)
    }

    @Test
    fun shortConfirmText_isCentered() {
        showDialog("삭제")
        assertCenteredAndNotClipped("삭제")
        assertCenteredAndNotClipped("취소")
    }

    @Test
    fun singleButton_isCentered() {
        showDialog("확인", isSingleBtn = true)
        assertCenteredAndNotClipped("확인")
    }
}
