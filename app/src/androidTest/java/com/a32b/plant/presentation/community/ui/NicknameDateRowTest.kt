package com.a32b.plant.presentation.community.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommentUser
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 글 상세의 닉네임 + 날짜 줄 (#880)
 * - 폭 300dp = 360dp 화면 - 카드 바깥 여백 10dp씩 - 목록 좌우 여백 20dp씩 (CommunityDetailScreen)
 * - 댓글: 날짜·아이콘은 항상 다 보이고, 자리가 모자라면 닉네임만 말줄임
 * - 글 머리: 한 줄에 안 들어가면 날짜가 통째로 다음 줄
 */
@RunWith(AndroidJUnit4::class)
class NicknameDateRowTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** [density]가 null이면 기기 밀도 */
    private fun forEachFont(density: Float? = null, content: @Composable () -> Unit, check: (Float) -> Unit) {
        var fontScale by mutableStateOf(FONT_SCALES.first())
        composeRule.setContent {
            key(fontScale) {
                CompositionLocalProvider(LocalDensity provides Density(density ?: LocalDensity.current.density, fontScale)) {
                    PlantTheme(darkTheme = false) {
                        Box(Modifier.requiredWidth(300.dp).testTag(TAG)) { content() }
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

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first()
    }

    private fun boundsOf(text: String): DpRect =
        composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun assertWholeInOneLine(label: String, text: String) {
        val r = layoutOf(text)
        assertEquals("$label [$text]: 줄 수", 1, r.lineCount)
        assertFalse("$label [$text]: 줄 수 제한에 걸려 잘림", r.multiParagraph.didExceedMaxLines)
        assertEquals("$label [$text]: 배치되지 않은 글자", text.length, r.getLineEnd(0, visibleEnd = true))
    }

    @Composable
    private fun CommentOf(nickname: String) {
        CommentRow(
            listState = rememberLazyListState(),
            itemIndex = 0,
            comment = Comment("c1", CommentUser("u1", nickname, "0"), "댓글 내용", "", CREATED_AT, 0, isHidden = false, isPending = false),
            isOwner = false,
            isEditing = false,
            editingText = "",
            onEditTextChange = {},
            onEditStart = {},
            onEditSubmit = {},
            onEditCancel = {},
            onDeleteClick = {}
        )
    }

    /** 남의 댓글(신고·차단 아이콘 있음) + 닉네임 10자: 날짜는 한 줄에 다 보이고 아이콘은 줄 안에 제 크기로 있음 */
    @Test
    fun comment_longNickname_dateAndIconsKeepTheirSpace() {
        val date = TimeFormatter.formatShortDateTime(CREATED_AT)
        forEachFont(content = { CommentOf(LONG_NICKNAME) }) { scale ->
            val label = "글꼴 $scale"
            assertWholeInOneLine(label, date)
            assertEquals("$label: 닉네임 줄 수", 1, layoutOf(LONG_NICKNAME).lineCount)
            val row = composeRule.onNodeWithTag(TAG).getUnclippedBoundsInRoot()
            val nickname = boundsOf(LONG_NICKNAME)
            assertTrue("$label: 닉네임이 보이지 않음 $nickname", (nickname.right - nickname.left) >= 24.dp)
            assertTrue("$label: 날짜가 닉네임 오른쪽 같은 줄", boundsOf(date).left >= nickname.right && boundsOf(date).top < nickname.bottom)
            for (icon in listOf("신고", "사용자 차단")) {
                val b = composeRule.onNodeWithContentDescription(icon).getUnclippedBoundsInRoot()
                assertEquals("$label [$icon]: 너비", 28f, (b.right - b.left).value, 1f)
                assertTrue("$label [$icon]: 줄 밖", b.right.value <= row.right.value + 0.5f)
            }
            // 기본 글꼴에서는 한글 10자도 말줄임 없이 다 보인다
            if (scale == 1f) assertFalse("$label: 닉네임 말줄임", layoutOf(LONG_NICKNAME).isLineEllipsized(0))
        }
    }

    @Test
    fun comment_shortNickname_notEllipsized() {
        forEachFont(content = { CommentOf("새싹") }) { scale ->
            assertFalse("글꼴 $scale", layoutOf("새싹").isLineEllipsized(0))
        }
    }

    /** 닉네임 10자 + 수정됨: 닉네임은 말줄임 없이, 날짜는 닉네임 아래 줄로 통째로 내려감 */
    @Test
    fun postAuthor_longNickname_dateMovesToNextLine() {
        forEachFont(content = { PostAuthorRow(LONG_NICKNAME, "0", EDITED_DATE) }) { scale ->
            val label = "글꼴 $scale"
            assertWholeInOneLine(label, LONG_NICKNAME)
            assertTrue("$label: 날짜가 다음 줄", boundsOf(EDITED_DATE).top >= boundsOf(LONG_NICKNAME).bottom)
            if (scale == 1f) assertWholeInOneLine(label, EDITED_DATE)
        }
    }

    private fun assertDateAtEndOfSameLine(nickname: String, date: String, density: Float? = null) {
        forEachFont(density, content = { PostAuthorRow(nickname, "0", date) }) { scale ->
            if (scale != 1f) return@forEachFont
            val row = composeRule.onNodeWithTag(TAG).getUnclippedBoundsInRoot()
            assertWholeInOneLine("닉네임", nickname)
            assertWholeInOneLine("날짜", date)
            assertTrue("같은 줄", boundsOf(date).top < boundsOf(nickname).bottom)
            assertEquals("오른쪽 끝", row.right.value, boundsOf(date).right.value, 1f)
        }
    }

    /** 짧은 닉네임·글꼴 1.0: 수정 전처럼 날짜가 같은 줄 오른쪽 끝 */
    @Test
    fun postAuthor_shortNickname_dateAtEndOfSameLine() = assertDateAtEndOfSameLine("새싹", EDITED_DATE)

    /**
     * 닉네임 10자라도 "(수정됨)"이 없으면 글꼴 1.0에서 한 줄
     * 남는 폭이 밀도에 따라 달라(글자 폭 px 반올림), 플립3(3.0)에서는 사이에 여백 6dp를 넣어도 한 줄에 들어간다
     * → 여백 6dp가 들어가지 않는 밀도 2.0으로 확인한다
     */
    @Test
    fun postAuthor_longNickname_uneditedDateStaysOnSameLine() = assertDateAtEndOfSameLine(LONG_NICKNAME, DATE, density = 2f)

    private companion object {
        const val TAG = "row"
        const val LONG_NICKNAME = "가나다라마바사아자차"
        const val DATE = "2026년 12월 23일 14:05"
        const val EDITED_DATE = "$DATE (수정됨)"
        const val CREATED_AT = 1_798_000_000_000L
        val FONT_SCALES = listOf(1f, 1.3f, 1.5f, 2f)
    }
}
