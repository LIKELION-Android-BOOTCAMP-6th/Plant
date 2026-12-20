package com.a32b.plant.presentation.home.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.presentation.core.component.PotGrowthImage
import com.a32b.plant.presentation.theme.PlantTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 화분 이미지 칸 최대 크기 (#476) */
private val POT_IMAGE_MAX_SIZE = 170.dp

/** 간격 모드에서 화분 이미지 칸 최소 크기 (#476) */
private val POT_IMAGE_COMPACT_MIN_SIZE = 70.dp

/** 양옆 화분의 크기·투명도 (가운데 화분 대비) */
private const val SIDE_POT_SCALE = 0.7f
private const val SIDE_POT_ALPHA = 0.35f

/**
 * 가운데와 양옆 화분 중심 사이 거리 (이미지 칸 높이 대비)
 * 이미지 칸 높이에 비례하므로 간격 모드에서 화분이 작아지면 같이 가까워지고, 넓은 화면에서도 더 멀어지지 않는다
 */
private const val SIDE_POT_SPACING_RATIO = 0.72f

/** 양옆 화분을 누르는 영역의 폭이자 최소 높이 */
private val SIDE_POT_TOUCH_SIZE = 48.dp

/** 이미지 칸 중심에서 화분 그림 맨 아래까지 (이미지 칸 높이 대비). 가장 크게 그려진 Lv6 PNG의 아래쪽(약 95%)을 재서 정함 */
private const val POT_BOTTOM_FROM_CENTER_RATIO = 0.452f

/** 위치 표시와 "오늘 학습 시간" 사이의 최대 간격 */
private val INDICATOR_MAX_BOTTOM_GAP = 8.dp

/** 이 개수까지는 점, 넘으면 숫자로 위치를 표시한다 */
private const val MAX_DOT_COUNT = 5

/** 화분을 넘기는 시간 */
private const val MOVE_DURATION_MILLIS = 200

/** 그림 칸 폭의 이 비율 이상 밀면 화분이 넘어간다 (#884) */
private const val SWIPE_THRESHOLD_RATIO = 0.25f

/**
 * 화분 사이 거리의 이 비율 이상 밀면 폭 기준에 못 미쳐도 넘어간다
 * 간격 모드에서 화분이 작아지면 거리도 짧아져, 옆 화분이 가운데까지 왔는데 놓으면 되돌아가는 일을 막는다
 */
private const val SWIPE_THRESHOLD_SPACING_RATIO = 0.85f

/** 이어서 누를 때 쌓이는 위치의 한계. 화분을 좌우 2칸까지만 그리므로 빈자리가 크게 보이지 않게 막는다 */
private const val MAX_OFFSET = 1.5f

internal const val POT_INDICATOR_TEST_TAG = "pot_indicator"

/**
 * [centerIndex]번째 화분에서 [step]칸 떨어진 화분. 없으면 null
 * - 3개 이상이면 끝에서 반대쪽 끝으로 이어진다
 * - 2개면 이어지지 않는다 (양쪽에 같은 화분이 나와 3개처럼 보이지 않게, #956)
 */
internal fun potAtStep(pots: List<Pot>, centerIndex: Int, step: Int): Pot? = when {
    centerIndex !in pots.indices -> null
    pots.size <= 2 -> pots.getOrNull(centerIndex + step)
    else -> pots[(centerIndex + step).mod(pots.size)]
}

/**
 * 민 거리로 넘길 방향을 정한다: 왼쪽으로 밀면 다음(1), 오른쪽으로 밀면 이전(-1), 덜 밀었으면 그대로(0) (#884)
 * 기준은 그림 칸 폭([areaWidth])과 화분 사이 거리([spacing])로 구한 값 중 작은 쪽
 */
internal fun swipeStep(dragX: Float, areaWidth: Int, spacing: Float): Int {
    val threshold = minOf(areaWidth * SWIPE_THRESHOLD_RATIO, spacing * SWIPE_THRESHOLD_SPACING_RATIO)
    return when {
        threshold <= 0f -> 0
        dragX <= -threshold -> 1
        dragX >= threshold -> -1
        else -> 0
    }
}

/**
 * 화분 넘기기 움직임 상태 (#956)
 * 가운데에 올 화분은 넘기기로 정한 순간 바로 바꾸고, 그림 위치([offset])만 뒤따라 0으로 움직인다.
 */
@Stable
internal class PotCarouselState(initialPotId: String, private val scope: CoroutineScope) {
    /** 가운데 화분 (움직이는 중이면 가운데로 오고 있는 화분) */
    var centerPotId by mutableStateOf(initialPotId)
        private set

    /** 넘길 때마다 1씩 바뀌는 번호. 움직이는 동안 같은 그림을 이어서 쓰려고 key로 쓴다 */
    var centerPage by mutableIntStateOf(0)
        private set

    /** 가운데 화분이 제자리에서 벗어난 정도. 1이면 한 칸 오른쪽, -1이면 한 칸 왼쪽 */
    var offset by mutableFloatStateOf(0f)
        private set

    private var moveJob: Job? = null

    fun dragTo(newOffset: Float) {
        moveJob?.cancel()
        offset = newOffset
    }

    /** [step]칸 떨어진 [pot]을 가운데로 가져온다 */
    fun moveTo(pot: Pot, step: Int) {
        moveJob?.cancel()
        centerPotId = pot.id
        centerPage += step
        // 가운데 기준이 바뀌었으므로 화면에 보이던 자리에서 이어서 움직이게 옮긴다
        offset = (offset + step).coerceIn(-MAX_OFFSET, MAX_OFFSET)
        settle()
    }

    /** 가운데 화분을 제자리로 움직인다 */
    fun settle() {
        moveJob?.cancel()
        if (offset == 0f) return
        moveJob = scope.launch {
            animate(offset, 0f, animationSpec = tween(MOVE_DURATION_MILLIS)) { value, _ -> offset = value }
        }
    }

    /** 밀기·누르기가 아닌 이유(화분 변경 창, 목록 변경)로 대표 화분이 바뀌면 움직임 없이 맞춘다 */
    fun syncTo(potId: String) {
        if (potId == centerPotId) return
        moveJob?.cancel()
        centerPotId = potId
        offset = 0f
    }
}

/**
 * 일반 모드와 간격 모드는 서로 다른 카드를 쓰므로, 모드가 바뀌어도 움직임이 이어지게 홈에서는 HomeBodyLayout 밖에서 만들어 함께 쓴다
 */
@Composable
internal fun rememberPotCarouselState(displayPotId: String): PotCarouselState {
    val scope = rememberCoroutineScope()
    val state = remember { PotCarouselState(displayPotId, scope) }
    LaunchedEffect(displayPotId) { state.syncTo(displayPotId) }
    return state
}

/**
 * 홈 카드의 화분 그림 영역: 가운데 화분 + 양옆의 이전·다음 화분 + 위치 표시 (#956)
 * MainPlantCard 안에 들어가므로 HorizontalPager·LazyRow·BoxWithConstraints를 쓰지 않는다 (MainPlantCard 주석, #376)
 * 카드 최소 높이는 가운데 화분의 이미지 칸만으로 정해진다: 누르는 영역과 위치 표시는 matchParentSize로 겹쳐 둔다
 * @param bottomSpace 이 영역 아래에 비어 있는 간격. 위치 표시를 이 자리까지 내려 그릴 수 있다
 */
@Composable
internal fun PotCarousel(
    displayPot: Pot,
    pots: List<Pot>,
    state: PotCarouselState,
    onSelectPot: (Pot) -> Unit,
    compact: Boolean,
    bottomSpace: Dp,
    modifier: Modifier = Modifier
) {
    val imageMinSize = if (compact) POT_IMAGE_COMPACT_MIN_SIZE else POT_IMAGE_MAX_SIZE
    // 기준 화분이 목록에서 사라졌으면(완료·삭제) 대표 화분을 기준으로 다시 계산한다
    fun findCenterIndex() = pots.indexOfFirst { it.id == state.centerPotId }.takeIf { it >= 0 }
        ?: pots.indexOfFirst { it.id == displayPot.id }
    val centerIndex = findCenterIndex()
    val canSwitchPot = centerIndex >= 0 && pots.size > 1

    // 제스처를 새로 시작하지 않고 최신 값을 쓰게 한다 (화분이 바뀌어도 이어서 밀 수 있게)
    val moveByStep by rememberUpdatedState { step: Int ->
        // 다시 그려지기 전에 이어서 눌러도 한 칸씩 넘어가게, 가운데 화분을 이 순간 다시 찾는다
        val target = if (step == 0) null else potAtStep(pots, findCenterIndex(), step)
        if (target == null) {
            state.settle()
        } else {
            state.moveTo(target, step)
            onSelectPot(target)
        }
    }

    Box(
        modifier = modifier.then(
            if (canSwitchPot) {
                Modifier.pointerInput(state, imageMinSize) {
                    var isDragging = false
                    var dragX = 0f
                    var startOffset = 0f
                    try {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                dragX = 0f
                                startOffset = state.offset
                            },
                            onDragCancel = {
                                isDragging = false
                                state.settle()
                            },
                            onDragEnd = {
                                isDragging = false
                                val spacing = potSpacingPx(size.width, potImageHeightPx(size.height, imageMinSize))
                                moveByStep(swipeStep(dragX, size.width, spacing))
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                dragX += dragAmount
                                val spacing = potSpacingPx(size.width, potImageHeightPx(size.height, imageMinSize))
                                if (spacing > 0f) {
                                    // 한 번에 한 칸까지만 따라간다 (움직이는 중에 잡았으면 그 자리부터)
                                    state.dragTo(
                                        (startOffset + dragX / spacing)
                                            .coerceIn(minOf(-1f, startOffset), maxOf(1f, startOffset))
                                    )
                                }
                            }
                        )
                    } finally {
                        // 미는 중에 제스처가 없어져도(화분이 1개로 줄거나 카드가 없어짐) 그림이 중간에 남지 않게 한다
                        if (isDragging) state.settle()
                    }
                }
            } else {
                Modifier
            }
        ),
        contentAlignment = Alignment.Center
    ) {
        // 좌우 2칸까지 그린다: 2칸 떨어진 화분은 멈춰 있을 때 투명하고, 넘길 때 나타나거나 사라진다
        for (step in -2..2) {
            val pot = if (step == 0) {
                // 같은 화분이면 레벨·이름이 카드의 다른 글자와 같은 값이 되게 displayPot을 쓴다
                pots.getOrNull(centerIndex)?.takeIf { it.id != displayPot.id } ?: displayPot
            } else {
                potAtStep(pots, centerIndex, step) ?: continue
            }
            key(state.centerPage + step) {
                // 화분 이미지는 Lv6까지 같은 배율로 넣으려고 480x480 캔버스 가운데에 작게 그려져 있다 (화분 테두리 폭 196px = 캔버스의 약 41%, #474)
                // 그래서 칸을 170dp로 키워 화분 폭이 약 69dp로 보이게 한다 (#476, 420dpi 실기기 캡처에서 182px ÷ 2.625)
                // 간격 모드 최소 높이: 40dp면 화분 폭이 약 16dp밖에 안 돼 70dp(화분 폭 약 29dp)로 키운다 (#476)
                // → 예전 Lv0 이미지(화분 폭 = 이미지의 약 72%)를 40dp 칸에 그렸을 때와 같은 폭을 기준으로 삼음
                // → 대신 세로가 아주 짧은 화면에서는 그만큼(최대 30dp) 바깥 스크롤이 더 생긴다 (HomeBodyLayout 4번 참고)
                PotGrowthImage(
                    potType = pot.potType,
                    level = pot.potLevel,
                    size = POT_IMAGE_MAX_SIZE.value.toInt(),
                    modifier = Modifier
                        .potSlot { step + state.offset }
                        .then(
                            when {
                                // 양옆 화분은 아래의 누르는 영역이 이름과 함께 읽는다
                                step != 0 -> Modifier.clearAndSetSemantics { }
                                canSwitchPot -> Modifier.semantics {
                                    stateDescription = "${pots.size}개 중 ${centerIndex + 1}번째"
                                }
                                else -> Modifier
                            }
                        )
                        .shrinkableImageHeight(min = imageMinSize, max = POT_IMAGE_MAX_SIZE)
                )
            }
        }

        if (canSwitchPot) {
            Box(modifier = Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                potAtStep(pots, centerIndex, -1)?.let { pot ->
                    SidePotButton("이전 화분", pot, step = -1, imageMinSize) { moveByStep(-1) }
                }
                potAtStep(pots, centerIndex, 1)?.let { pot ->
                    SidePotButton("다음 화분", pot, step = 1, imageMinSize) { moveByStep(1) }
                }
                PotIndicator(
                    count = pots.size,
                    index = centerIndex,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .indicatorPosition(imageMinSize, bottomSpace)
                )
            }
        }
    }
}

/** 양옆 화분을 누르는 영역 (그림은 따로 그린다). 그림이 움직이는 동안에도 제자리에 있어 이어서 누를 수 있다 */
@Composable
private fun BoxScope.SidePotButton(label: String, pot: Pot, step: Int, imageMinSize: Dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .layout { measurable, constraints ->
                val imageHeight = potImageHeightPx(constraints.maxHeight, imageMinSize)
                val width = SIDE_POT_TOUCH_SIZE.roundToPx()
                val height = maxOf(width, (imageHeight * SIDE_POT_SCALE).roundToInt())
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) {
                    placeable.place((step * potSpacingPx(constraints.maxWidth, imageHeight)).roundToInt(), 0)
                }
            }
            // 누르면 화분이 바로 움직이므로 물결 효과는 뺀다 (화분이 떠난 빈자리에 회색 자국이 남아 보임)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$label, ${pot.name.ifEmpty { "이름 없는 화분" }}" }
    )
}

/** 몇 번째 화분인지 보여주는 점 또는 숫자. TalkBack은 가운데 화분의 상태 설명으로 읽으므로 여기서는 읽지 않는다 */
@Composable
private fun PotIndicator(count: Int, index: Int, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.tertiary
    Box(modifier = modifier.clearAndSetSemantics { testTag = POT_INDICATOR_TEST_TAG }) {
        if (count <= MAX_DOT_COUNT) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(count) { i ->
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(if (i == index) color else color.copy(alpha = 0.35f), CircleShape)
                    )
                }
            }
        } else {
            Text(
                text = "${index + 1} / $count",
                // 화분 아래 좁은 자리에 겹쳐 그리므로, 글꼴을 키워도 화분과 겹치지 않게 dp로 고정한다
                style = with(LocalDensity.current) {
                    MaterialTheme.typography.labelSmall.copy(fontSize = 11.dp.toSp(), lineHeight = 14.dp.toSp())
                },
                color = color,
                maxLines = 1
            )
        }
    }
}

/** [position]칸 떨어진 자리에 그린다. 그리기 단계에서만 값을 읽어, 움직이는 동안 크기를 다시 재지 않는다 */
private fun Modifier.potSlot(position: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val spacing = potSpacingPx(constraints.maxWidth, placeable.height)
        placeable.placeWithLayer(0, 0) {
            val current = position()
            val distance = abs(current)
            val scale = lerp(1f, SIDE_POT_SCALE, distance.coerceAtMost(1f))
            translationX = current * spacing
            scaleX = scale
            scaleY = scale
            alpha = if (distance <= 1f) {
                lerp(1f, SIDE_POT_ALPHA, distance)
            } else {
                lerp(SIDE_POT_ALPHA, 0f, (distance - 1f).coerceAtMost(1f))
            }
        }
    }
}

/** 화분 그림 아래쪽에 둔다. 가장 큰 화분(Lv6)과 겹칠 만큼 자리가 모자라면 그리지 않는다 */
private fun Modifier.indicatorPosition(imageMinSize: Dp, bottomSpace: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(placeable.width, placeable.height) {
        val areaHeight = constraints.maxHeight
        val potBottom = areaHeight / 2f + potImageHeightPx(areaHeight, imageMinSize) * POT_BOTTOM_FROM_CENTER_RATIO
        val bottom = areaHeight + bottomSpace.toPx()
        val freeSpace = bottom - potBottom - placeable.height
        if (freeSpace >= 0f) {
            val gap = (freeSpace / 2).coerceAtMost(INDICATOR_MAX_BOTTOM_GAP.toPx())
            placeable.place(0, (bottom - gap - placeable.height).roundToInt())
        }
    }
}

/** 화분 이미지 칸 높이. shrinkableImageHeight와 같은 계산 */
private fun Density.potImageHeightPx(areaHeight: Int, minSize: Dp): Int =
    areaHeight.coerceIn(minSize.roundToPx(), POT_IMAGE_MAX_SIZE.roundToPx())

/** 가운데와 양옆 화분 중심 사이 거리. 좁은 화면에서는 누르는 영역이 그림 영역을 벗어나지 않는 데까지만 벌린다 */
private fun Density.potSpacingPx(areaWidth: Int, imageHeight: Int): Float =
    minOf(areaWidth / 2f - SIDE_POT_TOUCH_SIZE.toPx() / 2, imageHeight * SIDE_POT_SPACING_RATIO).coerceAtLeast(0f)

@Preview(showBackground = true, name = "화분 3개 - 작은 기기 320dp", widthDp = 320, heightDp = 520)
@Preview(showBackground = true, name = "화분 3개 - 일반 360dp", widthDp = 360, heightDp = 520)
@Preview(showBackground = true, name = "화분 3개 - 펼친 폴드 (본문 최대 폭 480dp)", widthDp = 480, heightDp = 560)
@Composable
private fun PotCarouselDotsPreview() {
    PotCarouselPreviewCard(potCount = 3, darkTheme = false, compact = false)
}

@Preview(showBackground = true, name = "화분 8개 - 다크 360dp", widthDp = 360, heightDp = 520)
@Composable
private fun PotCarouselNumberPreview() {
    PotCarouselPreviewCard(potCount = 8, darkTheme = true, compact = false)
}

@Preview(showBackground = true, name = "화분 2개 - 간격 모드 360dp", widthDp = 360, heightDp = 400)
@Composable
private fun PotCarouselCompactPreview() {
    PotCarouselPreviewCard(potCount = 2, darkTheme = false, compact = true)
}

@Composable
private fun PotCarouselPreviewCard(potCount: Int, darkTheme: Boolean, compact: Boolean) {
    val pots = List(potCount) { i -> Pot.EMPTY.copy(id = "pot-$i", name = "화분 ${i + 1}", tagName = "어학", potLevel = (6 - i).coerceAtLeast(0)) }
    PlantTheme(darkTheme = darkTheme) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            MainPlantCard(
                displayPot = pots.first(),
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
        }
    }
}
