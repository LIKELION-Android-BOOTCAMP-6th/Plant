package com.a32b.plant.presentation.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 홈 본문(HomeBodyLayout)이 일반 모드 ↔ 간격 모드로 바뀔 때 끝없이 다시 재지 않는지 확인 (#867)
 *
 * 실제 버그는 예측 뒤로가기로 홈에 돌아올 때 하단바가 생겨 본문 높이가 줄어드는 경로에서 났다.
 * 여기서는 그 경로 대신 본문 높이(또는 글꼴 배율)를 직접 바꿔 "일반 모드로 배치된 뒤 간격 모드로 바뀌는" 상황만 만든다.
 *
 * 모드 판별: 간격 모드에서는 일반 모드 내용도 재 보려고 만들어 두므로(배치는 안 함) "공부 기록" 글자가 2개 잡히고,
 * 일반 모드에서는 1개만 잡힌다. 화면에 배치된 것은 layoutInfo.isPlaced로 거른다 (HomeBodyLayout 주석 1번)
 */
@RunWith(AndroidJUnit4::class)
class HomeBodyLayoutModeSwitchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val pot = Pot.EMPTY.copy(id = "pot", tagName = "자격증", name = "정보처리기사", potLevel = 2)
    private val item = Item(heart = 1, sun = 2, water = 3, fertilizer = 4, nutrient = 5, box = 6)

    private var bodyHeight by mutableStateOf(NORMAL_HEIGHT)
    private var fontScale by mutableFloatStateOf(1f)

    // HomeBodyLayout이 다시 재진 횟수. 버그가 있으면 한 프레임 안에서 끝없이 늘어난다
    private var measureCount = 0

    private fun setBody(initialHeight: Dp, initialFontScale: Float = 1f, pots: List<Pot> = emptyList()) {
        bodyHeight = initialHeight
        fontScale = initialFontScale
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                PlantTheme(darkTheme = false) {
                    // HomeScreen의 본문 배치와 같은 modifier 순서 (화면 높이 = bodyHeight)
                    Box(modifier = Modifier.width(BODY_WIDTH).height(bodyHeight)) {
                        HomeBodyLayout(
                            modifier = Modifier
                                .testTag(BODY_TAG)
                                .verticalScroll(rememberScrollState())
                                .heightIn(min = bodyHeight)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .layout { measurable, constraints ->
                                    measureCount++
                                    // 끝없이 다시 재면 메인 스레드가 멈춰 테스트가 끝나지 않으므로, 여기서 끊어 실패로 만든다
                                    check(measureCount <= MEASURE_LIMIT) {
                                        "HomeBodyLayout이 ${MEASURE_LIMIT}번 넘게 다시 재졌습니다 (#867 무한 재측정)"
                                    }
                                    val placeable = measurable.measure(constraints)
                                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                                }
                        ) { compact ->
                            MainPlantCard(
                                displayPot = pot,
                                studyingPots = pots,
                                hasNoPot = false,
                                todayStudyTime = "1시간 20분",
                                levelUpProgress = 0.4f,
                                levelUpProgressText = "40% (2시간/5시간)",
                                levelUpReady = false,
                                isLoading = false,
                                onStartClick = {},
                                onLevelUpClick = {},
                                onChangeOrMakeClick = {},
                                onRecordClick = {},
                                compact = compact
                            )
                            HomeItemBoxSection(item = item, onItemClick = {}, compact = compact)
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun recordNodes(): List<SemanticsNode> =
        composeRule.onAllNodes(hasText(RECORD_TEXT), useUnmergedTree = true).fetchSemanticsNodes()

    private fun assertMode(compact: Boolean) {
        val nodes = recordNodes()
        assertEquals(
            "만들어진 \"$RECORD_TEXT\" 개수 (일반 모드 1, 간격 모드 2)",
            if (compact) 2 else 1,
            nodes.size
        )
        assertEquals("배치된 \"$RECORD_TEXT\"는 하나", 1, nodes.count { it.layoutInfo.isPlaced })
    }

    /** 배치된 "공부 기록" 버튼 아래쪽이 본문 영역을 넘지 않는지 (아이템박스는 보지 않음) */
    private fun assertRecordButtonInsideBody() {
        val body = composeRule.onNodeWithTag(BODY_TAG).getUnclippedBoundsInRoot()
        val placed = recordNodes().single { it.layoutInfo.isPlaced }
        val bottomDp = with(composeRule.density) { placed.boundsInRoot.bottom.toDp() }
        assertTrue("\"$RECORD_TEXT\" 아래쪽($bottomDp)이 본문 아래쪽(${body.bottom}) 안에 있어야 함", bottomDp <= body.bottom)
    }

    @Test
    fun 일반_모드에서_본문_높이가_줄어_간격_모드가_되어도_멈추지_않음() {
        setBody(NORMAL_HEIGHT)
        assertMode(compact = false)

        measureCount = 0
        bodyHeight = COMPACT_HEIGHT
        composeRule.waitForIdle()

        assertMode(compact = true)
        assertRecordButtonInsideBody()
    }

    @Test
    fun 간격_모드에서_본문_높이가_늘어_일반_모드가_되어도_멈추지_않음() {
        setBody(COMPACT_HEIGHT)
        assertMode(compact = true)

        measureCount = 0
        bodyHeight = NORMAL_HEIGHT
        composeRule.waitForIdle()

        assertMode(compact = false)
        assertRecordButtonInsideBody()
    }

    @Test
    fun 일반_간격_모드를_여러_번_오가도_멈추지_않음() {
        setBody(NORMAL_HEIGHT)
        repeat(3) {
            measureCount = 0
            bodyHeight = COMPACT_HEIGHT
            composeRule.waitForIdle()
            assertMode(compact = true)

            measureCount = 0
            bodyHeight = NORMAL_HEIGHT
            composeRule.waitForIdle()
            assertMode(compact = false)
        }
    }

    /** 양옆 화분과 위치 표시가 있는 카드도 같은지 (#956) */
    @Test
    fun 화분이_여러_개여도_일반_간격_모드를_오갈_때_멈추지_않음() {
        setBody(NORMAL_HEIGHT, pots = List(3) { pot.copy(id = if (it == 0) pot.id else "pot-$it") })
        repeat(3) {
            measureCount = 0
            bodyHeight = COMPACT_HEIGHT
            composeRule.waitForIdle()
            assertMode(compact = true)

            measureCount = 0
            bodyHeight = NORMAL_HEIGHT
            composeRule.waitForIdle()
            assertMode(compact = false)
        }
    }

    @Test
    fun 일반_모드에서_글꼴이_커져_간격_모드가_되어도_멈추지_않음() {
        setBody(FONT_TEST_HEIGHT)
        assertMode(compact = false)

        measureCount = 0
        fontScale = LARGE_FONT_SCALE
        composeRule.waitForIdle()

        assertMode(compact = true)
    }

    private companion object {
        const val BODY_TAG = "home_body"
        const val RECORD_TEXT = "공부 기록"
        // MainPlantCardLayoutTest와 같은 본문 폭 기준 (좌우 여백 16dp는 HomeBodyLayout modifier에서 뺀다)
        // 기기 폭이 411dp보다 좁으면 폭이 줄어 모드가 바뀌는 높이가 달라질 수 있다
        val BODY_WIDTH = 411.dp
        // 본문 기준 높이 상한(720dp)과 같은 값 → 일반 모드
        val NORMAL_HEIGHT = 720.dp
        // 일반 모드로는 화분이 다 들어가지 않는 높이 → 간격 모드
        val COMPACT_HEIGHT = 560.dp
        // 글꼴 배율 1.0에서는 일반 모드, LARGE_FONT_SCALE에서는 간격 모드가 되는 높이
        val FONT_TEST_HEIGHT = 680.dp
        const val LARGE_FONT_SCALE = 2f
        // 정상일 때는 모드가 바뀌어도 몇 번만 다시 잰다. 버그일 때는 실제 경로에서 2만 번 넘게 쟀다 (#867) → 넉넉히 잡는다
        const val MEASURE_LIMIT = 200
    }
}
