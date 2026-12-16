package com.a32b.plant.presentation.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.usecase.item.OpenBonusBoxUseCase
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 보유 상한 9,999개(#886)일 때 홈에서 개수가 보이는 곳
 * - 홈 아이템 칸: 배지는 99개를 넘으면 "99+"로 보이고(글자는 clearAndSetSemantics로 지워져 테스트가 읽을 수 없음),
 *   칸 설명(TalkBack)은 실제 개수 "정성 9999개"를 읽는다
 * - 박스 열기 창: "보유한 박스: 9999개"가 한 줄로 보이고 한 번에 열 수 있는 개수 안내가 함께 보인다
 *   Dialog 안에는 테스트의 LocalDensity 덮어쓰기가 닿지 않아 기기 글꼴 크기에서만 확인한다
 * - 레벨업 창의 "9999 / 5개"는 LevelUpDialogTest의 큰 글꼴 테스트가 확인한다
 */
@RunWith(AndroidJUnit4::class)
class ItemCountLimitDisplayTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val limitItem = Item(
        heart = LIMIT, sun = LIMIT, water = LIMIT, fertilizer = LIMIT, nutrient = LIMIT, box = LIMIT
    )

    @Test
    fun homeTilesReadActualCountAtLimit() {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                // 섹션 폭 320dp: 안쪽 폭 296dp에서 칸 폭 약 46dp로 최소 폭(42dp)보다 넓어 가로 스크롤은 없다
                Box(modifier = Modifier.requiredWidth(320.dp)) {
                    HomeItemBoxSection(item = limitItem, onItemClick = {})
                }
            }
        }

        // 홈에 칸이 있는 6종 (ItemType에는 박스에서 나오는 골드 항목도 있다)
        listOf(ItemType.HEART, ItemType.SUN, ItemType.WATER, ItemType.FERTILIZER, ItemType.NUTRIENT, ItemType.BOX)
            .forEach { type ->
                composeRule.onNodeWithContentDescription("${type.kor} ${LIMIT}개").assertExists()
            }
    }

    @Test
    fun bonusBoxDialogShowsFourDigitCountOnOneLine() {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                BonusBoxOpenDialog(
                    ownedCount = LIMIT,
                    maxCount = MAX_OPEN_COUNT,
                    isOpening = false,
                    onDismiss = {},
                    onConfirm = {}
                )
            }
        }

        val owned = composeRule.onNodeWithText("보유한 박스: ${LIMIT}개")
        // 줄 수 제한이 없는 글자라 잘리지는 않는다. 한 줄이면 숫자 중간에서 줄이 넘어가지도 않는다
        assertEquals(1, owned.textLayout().lineCount)
        composeRule.onNodeWithText("한 번에 최대 ${MAX_OPEN_COUNT}개까지 열 수 있어요").assertExists()
    }

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)
        assertFalse("글자 배치 결과를 얻을 수 없음", action == null)
        action!!.action!!.invoke(results)
        return results.single()
    }

    private companion object {
        // functions/calculations.js ITEM_COUNT_LIMIT
        const val LIMIT = 9999
        const val MAX_OPEN_COUNT = OpenBonusBoxUseCase.MAX_OPEN_COUNT
    }
}
