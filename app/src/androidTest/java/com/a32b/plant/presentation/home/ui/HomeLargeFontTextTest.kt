package com.a32b.plant.presentation.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.presentation.core.component.FitOneLineText
import com.a32b.plant.presentation.theme.PlantTheme
import com.a32b.plant.presentation.theme.homeItemLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 글꼴·화면 크기를 키웠을 때 홈 글자 잘림 (#876)
 *
 * - 화면 폭은 Box 폭으로, 글꼴 배율은 LocalDensity의 fontScale로 바꿔 확인한다
 *   (테스트의 fontScale도 기기와 같은 비선형 배율을 쓴다 → "2배"로 계산하지 않는다)
 * - 화면 폭: 427dp(1440px ÷ 3.375), 411dp(1080px ÷ 2.625), 360dp, 320dp(1080px ÷ 3.375)
 *   이슈 기기 S9+는 density 540(÷160 = 3.375)만 적혀 있고 해상도는 없다. 기본 해상도 FHD+(1080px)면 320dp, WQHD+(1440px)면 427dp (어느 쪽인지 미확인)
 * - 아이템 이름: 칸 폭이 가장 긴 이름 줄 폭 이상인지 (이름 Text는 칸 설명과 겹치지 않게 semantics를 비워 글자 배치를 직접 받을 수 없음)
 * - 닉네임: " 정원"은 항상 화면 안·닉네임 오른쪽. 줄이기·말줄임은 같은 설정의 FitOneLineText로 따로 확인
 *   (semantics의 GetTextLayoutResult는 style을 원래 style(줄이기 전 크기)로 돌려줘서 줄인 크기를 알 수 없음)
 * - 화분 이름: 한 줄(넘치면 말줄임). 화분 없음 문구: 줄바꿈해 다 보임
 * - "화분 변경"·"공부 기록": 한 줄, 반 폭에 들어가면 가로·아니면 위아래
 */
@RunWith(AndroidJUnit4::class)
class HomeLargeFontTextTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class Combo(val screenWidth: Dp, val fontScale: Float, val text: String = "", val widthRatio: Float = 1f)

    /** 조합마다 새로 그려(key) [check]를 부른다 */
    private fun forEachCombo(combos: List<Combo>, content: @Composable (Combo) -> Unit, check: (Combo) -> Unit) {
        var current by mutableStateOf(combos.first())
        composeRule.setContent {
            key(current) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, current.fontScale)) {
                    PlantTheme(darkTheme = false) { content(current) }
                }
            }
        }
        for (combo in combos) {
            composeRule.runOnIdle { current = combo }
            composeRule.waitForIdle()
            check(combo)
        }
    }

    private fun allCombos(texts: List<String> = listOf("")): List<Combo> =
        SCREEN_WIDTHS.flatMap { w -> FONT_SCALES.flatMap { f -> texts.map { t -> Combo(w, f, t) } } }

    private fun Combo.label() = "화면 $screenWidth, 글꼴 $fontScale, \"$text\""

    /** semantics로 받은 글자 배치 (style은 원래 style로 돌려주므로 자동 크기를 쓰지 않는 글자에만 쓴다) */
    private fun layoutOf(text: String): TextLayoutResult {
        val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.first()
    }

    private fun textBounds(text: String): DpRect =
        composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun frameBounds(): DpRect = composeRule.onNodeWithTag(FRAME_TAG).getUnclippedBoundsInRoot()

    // ---------- 아이템 이름 ----------

    /** 그린 글꼴 배율에서 가장 긴 이름 줄("영양제"·"보너스" 등)을 한 줄로 그린 폭 (dp) */
    private var longestLabelDp = 0f

    @Composable
    private fun ItemBoxFrame(c: Combo) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val style = MaterialTheme.typography.homeItemLabel
        longestLabelDp = LABEL_LINES.maxOf { line ->
            with(density) { measurer.measure(line, style, maxLines = 1, softWrap = false).size.width.toDp().value }
        }
        Box(modifier = Modifier.testTag(FRAME_TAG).requiredWidth(c.screenWidth - BODY_PADDING)) {
            HomeItemBoxSection(item = Item(heart = 0, sun = 0, water = 0, fertilizer = 0, nutrient = 0, box = 0), onItemClick = {})
        }
    }

    private fun tileBounds(type: ItemType) =
        composeRule.onNodeWithContentDescription("${type.kor} 0개").getUnclippedBoundsInRoot()

    /** 모든 조합: 모든 칸이 가장 긴 이름 줄보다 넓다 → 이름이 말줄임되지 않음 */
    @Test
    fun itemTile_alwaysWiderThanLongestLabel() {
        forEachCombo(allCombos(), { ItemBoxFrame(it) }) { c ->
            ITEM_TYPES.forEach { type ->
                val b = tileBounds(type)
                val width = (b.right - b.left).value
                assertTrue("${c.label()}, ${type.kor}: 칸 $width dp < 이름 $longestLabelDp dp", width >= longestLabelDp - TOLERANCE_DP)
            }
        }
    }

    /** 회귀 방지: 기본 글꼴 411dp·360dp에서는 6칸이 화면 안에 다 들어가고(스크롤 없음) 칸 폭이 6등분 폭과 같다 */
    @Test
    fun defaultFont_sixTilesFitWithoutScroll() {
        forEachCombo(listOf(Combo(411.dp, 1.0f), Combo(360.dp, 1.0f)), { ItemBoxFrame(it) }) { c ->
            val first = tileBounds(ItemType.HEART)
            val last = tileBounds(ItemType.BOX)
            assertTrue("${c.label()}: 마지막 칸이 화면 밖 ${last.right}/${frameBounds().right}", last.right.value <= frameBounds().right.value + TOLERANCE_DP)
            // 6등분 폭 = (아이템박스 폭 - 좌우 안쪽 여백 - 칸 사이 간격 5개) / 6. 칸 하나의 폭으로 비교한다 (px 내림 오차가 칸마다 쌓이지 않게)
            val frame = frameBounds()
            val fitWidth = ((frame.right - frame.left) - ITEM_BOX_HORIZONTAL_PADDING - ITEM_GAP * (ITEM_TYPES.size - 1)) / ITEM_TYPES.size
            assertEquals("${c.label()}: 칸 폭", fitWidth.value, (first.right - first.left).value, TOLERANCE_DP)
        }
    }

    /**
     * 이슈 조건(320dp·글꼴 2.0): 칸이 이름 폭만큼 넓어져 6칸이 화면을 넘고 가로 스크롤로 넘긴다
     * 수정을 확인하는 건 칸 폭 검사다. 마지막 칸이 화면 밖인 건 수정 전에도 같다 (6×42 + 간격 20 = 272dp > 칸 자리 264dp)
     */
    @Test
    fun issueCondition_tilesWidenAndScroll() {
        forEachCombo(listOf(Combo(320.dp, 2.0f)), { ItemBoxFrame(it) }) {
            val b = tileBounds(ItemType.NUTRIENT)
            assertTrue("칸이 최소 폭(42dp)보다 넓어져야 함", (b.right - b.left).value > 42f + TOLERANCE_DP)
            assertTrue("마지막 칸이 화면 밖으로 이어져야 함", tileBounds(ItemType.BOX).right.value > frameBounds().right.value)
        }
    }

    // ---------- 닉네임 ----------

    @Composable
    private fun TopBarFrame(c: Combo) {
        Box(modifier = Modifier.testTag(FRAME_TAG).requiredWidth(c.screenWidth)) {
            HomeTopBar(userName = c.text, isAttendanceCompleted = false, onShopClick = {}, onAttendanceClick = {})
        }
    }

    /** 모든 조합: " 정원"은 닉네임 오른쪽·화면 안 */
    @Test
    fun topBar_gardenAlwaysVisible() {
        forEachCombo(allCombos(NICKNAMES), { TopBarFrame(it) }) { c ->
            val garden = textBounds(GARDEN)
            val nick = textBounds(c.text)
            assertTrue("${c.label()}: \" 정원\"이 화면 밖", garden.right.value <= frameBounds().right.value + TOLERANCE_DP)
            assertTrue("${c.label()}: \" 정원\"이 닉네임과 겹침", garden.left.value >= nick.right.value - TOLERANCE_DP)
        }
    }

    /**
     * 회귀 방지: 들어가는 닉네임은 원래 크기 그대로 (노드 폭 = 22sp로 잰 폭, 자동 크기를 켜지 않음)
     * px로 비교한다: 자동 크기가 한 단계(0.25sp) 작아지면 폭 차이가 1dp보다 작을 수 있다
     */
    @Test
    fun topBar_fittingNickname_keepsOriginalSize() {
        val combos = listOf(Combo(411.dp, 1.0f, "tester"), Combo(360.dp, 1.0f, "정원사"), Combo(427.dp, 2.0f, "tes"))
        var originalWidthPx = 0
        var densityValue = 1f
        forEachCombo(combos, { c ->
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val style = MaterialTheme.typography.displayLarge
            originalWidthPx = measurer.measure(c.text, style, maxLines = 1).size.width
            densityValue = density.density
            TopBarFrame(c)
        }) { c ->
            val nick = textBounds(c.text)
            val nodeWidthPx = (nick.right - nick.left).value * densityValue
            // dp ↔ px 변환의 소수 오차만 허용 (0.5px)
            assertEquals("${c.label()}: 닉네임 폭(px)", originalWidthPx.toFloat(), nodeWidthPx, 0.5f)
        }
    }

    // 닉네임과 같은 설정(displayLarge, 최소 16sp = HomeScreen NICKNAME_MIN_FONT_SIZE, 말줄임)의 FitOneLineText
    private var nicknameLayout: TextLayoutResult? = null

    /**
     * 칸 폭 = 원래 크기(22sp)로 잰 글자 폭 × [Combo.widthRatio]
     * (테스트의 fontScale은 비선형이라 폭을 dp로 정해 두면 넘치는지가 기기마다 달라진다)
     */
    @Composable
    private fun NicknameTextFrame(c: Combo) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val fullWidth = with(density) {
            measurer.measure(c.text, MaterialTheme.typography.displayLarge, maxLines = 1).size.width.toDp()
        }
        Box(modifier = Modifier.requiredWidth(fullWidth * c.widthRatio)) {
            FitOneLineText(
                text = c.text,
                style = MaterialTheme.typography.displayLarge,
                minFontSize = 16.sp,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { nicknameLayout = it }
            )
        }
    }

    /**
     * 칸 폭별: 들어가면 22sp·말줄임 없음, 조금 넘치면 16~22sp로 줄여 말줄임 없음, 많이 넘치면 16sp에서 말줄임
     * 글꼴 2.0에서 16sp·22sp는 28dp·35dp(비선형)라 약 0.8배 → 0.9배 칸은 줄이면 들어가고, 0.5배 칸은 최소 크기로도 넘친다
     */
    @Test
    fun nicknameText_shrinksBeforeEllipsis() {
        val combos = listOf(
            Combo(0.dp, 2.0f, "tes", widthRatio = 1.2f),  // 들어감
            Combo(0.dp, 2.0f, "tester", widthRatio = 0.9f),  // 조금 넘침 → 줄여서 다 보임
            Combo(0.dp, 2.0f, "가나다라마바사아자차", widthRatio = 0.5f)  // 많이 넘침 → 최소 크기에서 말줄임
        )
        forEachCombo(combos, { NicknameTextFrame(it) }) { c ->
            val r = requireNotNull(nicknameLayout)
            val size = r.layoutInput.style.fontSize.value
            when (c.text) {
                "tes" -> {
                    assertEquals("${c.label()}: 크기", 22f, size, 0.01f)
                    assertFalse("${c.label()}: 말줄임", r.isLineEllipsized(0))
                }
                "tester" -> {
                    assertTrue("${c.label()}: 크기 $size", size < 22f && size >= 16f)
                    assertFalse("${c.label()}: 말줄임", r.isLineEllipsized(0))
                }
                else -> {
                    assertEquals("${c.label()}: 크기", 16f, size, 0.01f)
                    assertTrue("${c.label()}: 말줄임", r.isLineEllipsized(0))
                }
            }
        }
    }

    // ---------- 화분 이름·반 폭 버튼 ----------

    @Composable
    private fun CardFrame(c: Combo, hasNoPot: Boolean = false) {
        Box(
            modifier = Modifier
                .testTag(FRAME_TAG)
                .requiredWidth(c.screenWidth - BODY_PADDING)
                // 카드 최소 높이(minIntrinsicHeight, #376)로 그려 intrinsic 계산이 실제 배치와 맞는지 함께 확인
                .height(IntrinsicSize.Min)
        ) {
            MainPlantCard(
                displayPot = Pot.EMPTY.copy(id = "pot", tagName = "자격증", name = c.text, potLevel = 2),
                hasNoPot = hasNoPot,
                todayStudyTime = "1시간 20분",
                levelUpProgress = 0.4f,
                levelUpProgressText = "40% (2시간/5시간)",
                levelUpReady = false,
                isLoading = false,
                onStartClick = {},
                onLevelUpClick = {},
                onChangeOrMakeClick = {},
                onRecordClick = {}
            )
        }
    }

    /**
     * 모든 조합: 화분 이름은 한 줄
     * 15자 이름이 넘치는 조합 중 320dp 기본 글꼴과 427dp 글꼴 2.0에서 말줄임을 확인한다
     */
    @Test
    fun potName_alwaysOneLine() {
        forEachCombo(allCombos(POT_NAMES), { CardFrame(it) }) { c ->
            val layout = layoutOf(c.text)
            assertEquals("${c.label()}: 줄 수", 1, layout.lineCount)
            if (c.text == LONGEST_POT_NAME && (c.screenWidth == 320.dp && c.fontScale == 1.0f || c.screenWidth == 427.dp && c.fontScale == 2.0f)) {
                assertTrue("${c.label()}: 말줄임", layout.isLineEllipsized(0))
            }
        }
    }

    /**
     * 모든 조합: 화분 없음 문구는 잘리지 않고 다 보인다 (화분 이름과 달리 줄바꿈)
     * 이슈 조건(320dp·글꼴 2.0)에서는 한 줄을 넘어 실제로 줄바꿈된다
     */
    @Test
    fun noPotText_fullyVisible() {
        forEachCombo(allCombos(), { CardFrame(it, hasNoPot = true) }) { c ->
            val layout = layoutOf(NO_POT_TEXT)
            assertEquals("${c.label()}: 보이는 글자 수", NO_POT_TEXT.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
            if (c.screenWidth == 320.dp && c.fontScale == 2.0f) {
                assertTrue("${c.label()}: 줄 수 ${layout.lineCount}", layout.lineCount >= 2)
            }
        }
    }

    /**
     * 모든 조합: "화분 변경"·"공부 기록"은 한 줄
     * - 가로면 두 버튼 위쪽이 같고 겹치지 않음, 위아래면 "공부 기록"이 "화분 변경" 아래
     * - 최소 높이 카드(IntrinsicSize.Min) 안에 "공부 기록"이 들어감 (intrinsic 높이가 실제 배치와 맞음)
     */
    @Test
    fun halfWidthButtons_oneLine_sideBySideOrStacked() {
        forEachCombo(allCombos(listOf("정보처리기사")), { CardFrame(it) }) { c ->
            BUTTON_LABELS.forEach { label ->
                assertEquals("${c.label()}, $label: 줄 수", 1, layoutOf(label).lineCount)
            }
            val change = textBounds(BUTTON_LABELS[0])
            val record = textBounds(BUTTON_LABELS[1])
            val sideBySide = kotlin.math.abs(change.top.value - record.top.value) < TOLERANCE_DP
            if (sideBySide) {
                assertTrue("${c.label()}: 가로 버튼 글자 겹침", record.left.value >= change.right.value)
            } else {
                assertTrue("${c.label()}: 위아래 버튼 글자 겹침", record.top.value >= change.bottom.value)
            }
            assertTrue("${c.label()}: \"공부 기록\"이 카드 밖 ${record.bottom}/${frameBounds().bottom}", record.bottom.value <= frameBounds().bottom.value + TOLERANCE_DP)
        }
    }

    /** 회귀 방지: 기본 글꼴은 가로, 이슈 조건(320dp·글꼴 2.0)은 위아래 */
    @Test
    fun halfWidthButtons_layoutByCondition() {
        val combos = listOf(Combo(411.dp, 1.0f, "정보처리기사"), Combo(360.dp, 1.0f, "정보처리기사"), Combo(320.dp, 2.0f, "정보처리기사"))
        forEachCombo(combos, { CardFrame(it) }) { c ->
            val change = textBounds(BUTTON_LABELS[0])
            val record = textBounds(BUTTON_LABELS[1])
            val sideBySide = kotlin.math.abs(change.top.value - record.top.value) < TOLERANCE_DP
            assertEquals("${c.label()}: 가로 배치", c.fontScale == 1.0f, sideBySide)
        }
    }

    private companion object {
        const val FRAME_TAG = "home_large_font_frame"
        const val GARDEN = " 정원"
        // 홈 본문 좌우 여백 16dp×2 (HomeScreen의 HomeBodyLayout padding)
        val BODY_PADDING = 32.dp
        // 아이템박스 좌우 안쪽 여백 12dp×2, 칸 사이 간격 4dp (HomeScreen의 HomeItemBoxSection padding, ITEM_GAP)
        val ITEM_BOX_HORIZONTAL_PADDING = 24.dp
        val ITEM_GAP = 4.dp
        val SCREEN_WIDTHS = listOf(427.dp, 411.dp, 360.dp, 320.dp)
        val FONT_SCALES = listOf(1.0f, 1.3f, 1.5f, 2.0f)
        val ITEM_TYPES = listOf(ItemType.HEART, ItemType.SUN, ItemType.WATER, ItemType.FERTILIZER, ItemType.NUTRIENT, ItemType.BOX)
        // homeItemLabelLines: 보너스 박스만 띄어쓰기에서 나눔
        val LABEL_LINES = ITEM_TYPES.flatMap { if (it == ItemType.BOX) it.kor.split(" ") else listOf(it.kor) }
        // 닉네임 최대 10자 (NicknameRule.MAX_LENGTH): 짧은 영문, 이슈 사례와 비슷한 영문, 10자 영문, 10자 한글
        val NICKNAMES = listOf("tes", "tester", "testuser01", "가나다라마바사아자차")
        // 화분 이름 최대 15자 (PotNameRule.MAX_LENGTH)
        const val LONGEST_POT_NAME = "가나다라마바사아자차카타파하가"
        val POT_NAMES = listOf("정보처리기사", LONGEST_POT_NAME)
        const val NO_POT_TEXT = "공부 화분이 없어요"
        val BUTTON_LABELS = listOf("화분 변경", "공부 기록")
        // px 반올림 오차 허용
        const val TOLERANCE_DP = 1f
    }
}
