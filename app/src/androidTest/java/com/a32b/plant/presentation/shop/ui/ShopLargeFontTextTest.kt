package com.a32b.plant.presentation.shop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.presentation.core.component.LimitedEditionText
import com.a32b.plant.presentation.core.component.LimitedSaleEndText
import com.a32b.plant.presentation.shop.viewmodel.ShopPotUiState
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 글꼴·화면 크기를 키웠을 때 상점 글자 잘림 (#981, #985)
 *
 * - 화면 폭은 Box 폭으로, 화면 밀도·글꼴 배율은 LocalDensity로 바꿔 확인한다
 *   (테스트의 fontScale도 기기와 같은 비선형 배율을 쓴다 → "2배"로 계산하지 않는다)
 * - 줄 수·보이는 글자 수·줄인 크기는 onTextLayout으로 받은, 실제로 그린 배치로 확인한다
 */
@RunWith(AndroidJUnit4::class)
class ShopLargeFontTextTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class Combo(val screenWidth: Dp, val density: Float, val fontScale: Float, val claimed: Boolean = false)

    private var layout: TextLayoutResult? = null

    /** 조합마다 새로 그려(key) [check]를 부른다 */
    private fun forEachCombo(combos: List<Combo>, content: @Composable (Combo) -> Unit, check: (Combo, TextLayoutResult) -> Unit) {
        var current by mutableStateOf(combos.first())
        composeRule.setContent {
            key(current) {
                CompositionLocalProvider(LocalDensity provides Density(current.density, current.fontScale)) {
                    PlantTheme(darkTheme = false) { content(current) }
                }
            }
        }
        for (combo in combos) {
            composeRule.runOnIdle {
                if (combo != current) layout = null
                current = combo
            }
            composeRule.waitForIdle()
            check(combo, requireNotNull(layout) { "$combo: 배치 결과 없음" })
        }
    }

    private fun assertFullyVisibleInOneLine(c: Combo, text: String, result: TextLayoutResult) {
        assertEquals("$c: 줄 수", 1, result.lineCount)
        assertEquals("$c: 보이는 글자 수", text.length, result.getLineEnd(0, visibleEnd = true))
    }

    // ---------- 무료 골드 버튼 ----------

    @Composable
    private fun DailyGoldFrame(c: Combo) {
        Box(modifier = Modifier.requiredWidth(c.screenWidth - BODY_PADDING)) {
            DailyGoldCard(isClaimedToday = c.claimed, onClaimClick = {}, onButtonTextLayout = { layout = it })
        }
    }

    private fun Combo.goldText() = if (claimed) CLAIMED_TEXT else CLAIM_TEXT

    /** 모든 조합: 받기 전·받은 뒤 문구가 한 줄로 다 보이고, 버튼 가운데에 있으며 위아래 가장자리에 닿지 않는다 */
    @Test
    fun dailyGoldButton_oneLineCentered() {
        val combos = COMBOS.flatMap { listOf(it, it.copy(claimed = true)) }
        forEachCombo(combos, { DailyGoldFrame(it) }) { c, result ->
            assertFullyVisibleInOneLine(c, c.goldText(), result)
            val text = composeRule.onNodeWithText(c.goldText(), useUnmergedTree = true).getUnclippedBoundsInRoot()
            val button = composeRule.onNode(hasClickAction()).getUnclippedBoundsInRoot()
            assertEquals("$c: 가로 가운데", (button.left + button.right).value / 2, (text.left + text.right).value / 2, TOLERANCE_DP)
            assertEquals("$c: 세로 가운데", (button.top + button.bottom).value / 2, (text.top + text.bottom).value / 2, TOLERANCE_DP)
            assertTrue("$c: 위 가장자리 ${text.top}/${button.top}", text.top > button.top)
            assertTrue("$c: 아래 가장자리 ${text.bottom}/${button.bottom}", text.bottom < button.bottom)
        }
    }

    /** 회귀 방지: 기본 글꼴에서는 원래 크기(15sp)·버튼 높이 42dp 그대로 */
    @Test
    fun dailyGoldButton_defaultFont_unchanged() {
        val combos = COMBOS.filter { it.fontScale == 1.0f }.flatMap { listOf(it, it.copy(claimed = true)) }
        forEachCombo(combos, { DailyGoldFrame(it) }) { c, result ->
            assertEquals("$c: 글자 크기", 15f, result.layoutInput.style.fontSize.value, 0.01f)
            val heightPx = composeRule.onNode(hasClickAction()).fetchSemanticsNode().size.height
            assertEquals("$c: 버튼 높이(px)", with(Density(c.density)) { 42.dp.roundToPx() }, heightPx)
        }
    }

    // ---------- 한정판 날짜 ----------

    /** 모든 조합: 3열 칸 폭에서 판매 마지막 날이 한 줄로 끝까지 보인다 */
    @Test
    fun limitedSaleEnd_fullyVisible() {
        val saleEndsAt = requireNotNull(PotType.entries.first { it.isLimited }.saleEndsAtMillis)
        forEachCombo(COMBOS, { c ->
            Box(modifier = Modifier.requiredWidth((c.screenWidth - BODY_PADDING - SECTION_PADDING - GRID_GAP * 2) / 3)) {
                LimitedSaleEndText(saleEndsAtMillis = saleEndsAt, onTextLayout = { layout = it })
            }
        }) { c, result ->
            assertFullyVisibleInOneLine(c, LimitedEditionText.saleEnd(saleEndsAt), result)
        }
    }

    // ---------- 화분 이름 (#985) ----------

    /** 상점 화분 목록 한 줄: 화면과 같은 폭의 칸에 [pots]를 나란히 그린다. [measured]의 이름 배치만 받는다 */
    @Composable
    private fun PotRow(c: Combo, pots: List<PotType>, measured: PotType, owned: Set<PotType> = emptySet()) {
        Row(
            modifier = Modifier.requiredWidth(c.screenWidth - BODY_PADDING - SECTION_PADDING),
            horizontalArrangement = Arrangement.spacedBy(GRID_GAP)
        ) {
            pots.forEach { type ->
                Box(modifier = Modifier.weight(1f)) {
                    PotCell(
                        pot = ShopPotUiState(type, price = requireNotNull(type.price), isOwned = type in owned, hasEnoughGold = true),
                        reserveSaleEndLine = true,
                        onClick = {},
                        onNameTextLayout = { if (type == measured) layout = it }
                    )
                }
            }
        }
    }

    private fun assertNameFullyVisible(pot: PotType, sizeOf: (Combo) -> Float?) {
        forEachCombo(COMBOS, { PotRow(it, List(3) { pot }, pot) }) { c, result ->
            assertFullyVisibleInOneLine(c, pot.displayName, result)
            assertFalse("$c: 말줄임", result.isLineEllipsized(0))
            sizeOf(c)?.let { assertEquals("$c: 글자 크기", it, result.layoutInput.style.fontSize.value, 0.01f) }
        }
    }

    /** 모든 조합: 짧은 이름은 줄이지 않고 원래 크기(12sp)로 다 보인다 */
    @Test
    fun potName_short_keepsSize() = assertNameFullyVisible(PotType.CACTUS1) { POT_NAME_SP }

    @Test
    fun potName_bamboo_keepsSize() = assertNameFullyVisible(PotType.BAMBOO1) { POT_NAME_SP }

    /** 모든 조합: 해바라기가 다 보인다. 글꼴 1.3까지는 원래 크기 그대로 */
    @Test
    fun potName_sunflower_fullyVisible() =
        assertNameFullyVisible(PotType.SUNFLOWER1) { c -> POT_NAME_SP.takeIf { c.fontScale <= 1.3f } }

    /** 모든 조합: 가장 긴 이름도 다 보인다. 기본 글꼴에서는 원래 크기 그대로 */
    @Test
    fun potName_xmas_fullyVisible() =
        assertNameFullyVisible(PotType.XMAS1) { c -> POT_NAME_SP.takeIf { c.fontScale == 1.0f } }

    /** 이름을 줄인 칸·안 줄인 칸·이미 가진 칸의 가격 버튼("보유 중") 위치와 높이가 같다 */
    @Test
    fun potRow_priceButtonsAligned() {
        val pots = listOf(PotType.CACTUS1, PotType.SUNFLOWER1, PotType.XMAS1)
        // 가진 화분 없음 / 줄인 이름을 가짐 / 안 줄인 이름을 가짐
        val ownedCases = listOf(emptySet(), setOf(PotType.XMAS1), setOf(PotType.CACTUS1))
        var owned by mutableStateOf(ownedCases.first())
        forEachCombo(COMBOS, { PotRow(it, pots, PotType.XMAS1, owned) }) { c, _ ->
            for (case in ownedCases) {
                composeRule.runOnIdle { owned = case }
                composeRule.waitForIdle()
                val bounds = pots.map { type ->
                    val label = if (type in case) "${type.displayName} 화분, 보유 중" else "${type.displayName} 화분 사기"
                    composeRule.onNodeWithContentDescription(label, substring = true).getUnclippedBoundsInRoot()
                }
                bounds.drop(1).forEachIndexed { i, b ->
                    val message = "$c, 보유 $case: ${pots[i + 1].displayName}"
                    assertEquals("$message 위", bounds[0].top.value, b.top.value, TOLERANCE_DP)
                    assertEquals("$message 아래", bounds[0].bottom.value, b.bottom.value, TOLERANCE_DP)
                }
            }
        }
    }

    /** 최소 크기로 줄여도 넘치면 말줄임한다. 그만큼 긴 이름이 아직 없어 칸을 좁혀서 확인한다 */
    @Test
    fun potName_tooLong_ellipsized() {
        forEachCombo(listOf(Combo(NARROW_CELL, density = 3.375f, fontScale = 2.0f)), { c ->
            Box(modifier = Modifier.requiredWidth(c.screenWidth)) {
                PotCell(
                    pot = ShopPotUiState(PotType.XMAS1, price = 5000, isOwned = true, hasEnoughGold = true),
                    reserveSaleEndLine = true,
                    onClick = {},
                    onNameTextLayout = { layout = it }
                )
            }
        }) { c, result ->
            assertEquals("$c: 줄 수", 1, result.lineCount)
            assertTrue("$c: 말줄임", result.isLineEllipsized(0))
        }
    }

    private companion object {
        const val CLAIM_TEXT = "눌러서 100골드 받기"
        const val CLAIMED_TEXT = "오늘은 이미 받았어요"
        // 상점 본문 좌우 여백 16dp×2, 섹션 상자 안쪽 여백 10dp×2, 칸 사이 간격 8dp (ShopScreen)
        val BODY_PADDING = 32.dp
        val SECTION_PADDING = 20.dp
        val GRID_GAP = 8.dp
        // 화분 이름 원래 크기 (titleSmall)
        const val POT_NAME_SP = 12f
        val NARROW_CELL = 56.dp
        // (화면 폭, 밀도): 1080px 기기의 dpi 540·450·420, 720px 기기의 dpi 320·360
        // 이슈 조건은 320dp(1080px, dpi 540)·글꼴 2.0, 회귀 확인 조건은 384dp(dpi 450)·글꼴 1.3
        val SCREENS = listOf(320.dp to 3.375f, 384.dp to 2.8125f, 411.dp to 2.625f, 360.dp to 2f, 320.dp to 2.25f)
        val COMBOS = SCREENS.flatMap { (w, d) -> listOf(1.0f, 1.3f, 1.5f, 2.0f).map { f -> Combo(w, d, f) } }
        // px 반올림 오차 허용
        const val TOLERANCE_DP = 1f
    }
}
