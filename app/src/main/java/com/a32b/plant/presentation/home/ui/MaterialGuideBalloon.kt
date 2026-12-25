package com.a32b.plant.presentation.home.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.a32b.plant.R
import com.a32b.plant.presentation.theme.PlantElevation
import com.a32b.plant.presentation.theme.PlantTheme

/** "?" 버튼 설명과 말풍선 제목으로 TalkBack이 읽는 문구 */
internal const val MATERIAL_GUIDE_LABEL = "재료 안내"

/** 재료 얻는 방법 (이름, 설명). 기준: functions/calculations.js 학습 보상, functions/index.js 출석·박스, functions/shop.js 상점 */
private val MATERIAL_SOURCES = listOf(
    "공부" to "한 번에 1시간 이상 공부하면 받아요. 오래 공부할수록 받는 종류가 늘어나요.",
    "출석 체크" to "정해진 출석 횟수를 채우면 받아요.",
    "보너스 박스" to "공부하면 받고, 열면 재료나 골드가 나와요.",
    "상점" to "골드로 살 수 있어요."
)

/**
 * 홈 보유 아이템 칸 오른쪽 위 "?" 버튼. 누르면 재료 얻는 방법을 말풍선으로 보여 준다 (#845)
 *
 * 말풍선은 별도 창(Popup)이라 홈 본문 크기 계산(HomeBodyLayout)에 들어가지 않는다.
 * 열림 상태는 저장하지 않는다: HomeBodyLayout이 일반·간격 모드 내용을 따로 만들어,
 * 저장하면 회전 뒤 화면에 놓이지 않은 쪽의 말풍선이 되살아날 수 있다
 */
@Composable
internal fun MaterialGuideButton(modifier: Modifier = Modifier) {
    var isShown by remember { mutableStateOf(false) }
    // 말풍선이 쓸 수 있는 높이를 정하려고 버튼의 창 안 위치를 기억한다
    var top by remember { mutableFloatStateOf(0f) }
    var bottom by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .size(MATERIAL_GUIDE_BUTTON_SIZE)
            .onGloballyPositioned {
                val bounds = it.boundsInWindow()
                top = bounds.top
                bottom = bounds.bottom
            }
            .clip(CircleShape)
            .clickable(role = Role.Button) { isShown = true }
            .semantics { contentDescription = MATERIAL_GUIDE_LABEL },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_help),
            contentDescription = null,
            // 화분 카드의 오늘 학습 시간과 같은 색
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(GUIDE_ICON_SIZE)
        )
        if (isShown) {
            MaterialGuidePopup(anchorTop = top, anchorBottom = bottom, onDismiss = { isShown = false })
        }
    }
}

/** 버튼 위·아래 중 넓은 쪽에 띄우고, 그 공간보다 길면(큰 글꼴·작은 화면) 말풍선 안에서 스크롤한다 */
@Composable
private fun MaterialGuidePopup(anchorTop: Float, anchorBottom: Float, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.safeDrawing
    val spaceAbove = anchorTop - insets.getTop(density)
    val spaceBelow = window.height - insets.getBottom(density) - anchorBottom
    val isAbove = spaceAbove >= spaceBelow

    val maxHeight = with(density) { maxOf(spaceAbove, spaceBelow, 0f).toDp() }
    val width = with(density) { window.width.toDp() - 32.dp }.coerceAtMost(320.dp)
    val endOffset = with(density) { BALLOON_END_OFFSET.roundToPx() }

    Popup(
        popupPositionProvider = remember(isAbove, endOffset) { BalloonPositionProvider(isAbove, endOffset) },
        onDismissRequest = onDismiss,
        // 포커스를 받아야 뒤로가기·바깥 누름이 홈으로 가지 않고 말풍선만 닫는다
        properties = PopupProperties(focusable = true)
    ) {
        MaterialGuideBalloon(
            isTailAtBottom = isAbove,
            modifier = Modifier
                .width(width)
                .heightIn(max = maxHeight)
                .semantics {
                    paneTitle = MATERIAL_GUIDE_LABEL
                    dismiss {
                        onDismiss()
                        true
                    }
                }
        )
    }
}

/** 말풍선 본체. internal: 글꼴을 키운 모습을 UI 테스트에서 창 없이 직접 그려 보려고 열어 둠 (MaterialGuideBalloonTest) */
@Composable
internal fun MaterialGuideBalloon(isTailAtBottom: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = remember(isTailAtBottom) { BalloonShape(isTailAtBottom) },
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = PlantElevation.card
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 꼬리 자리는 글자가 들어가지 않게 비운다
                .padding(top = if (isTailAtBottom) 0.dp else TAIL_HEIGHT, bottom = if (isTailAtBottom) TAIL_HEIGHT else 0.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "재료는 화분을 레벨업할 때 써요.\n레벨마다 필요한 재료가 달라요.",
                style = MaterialTheme.typography.bodySmall
            )
            val nameStyle = MaterialTheme.typography.titleSmall.toSpanStyle()
            MATERIAL_SOURCES.forEach { (name, description) ->
                Text(
                    text = buildAnnotatedString {
                        withStyle(nameStyle) { append("$name: ") }
                        append(description)
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/** 말풍선 오른쪽 끝을 버튼 오른쪽 끝보다 [endOffset]만큼 밖에 두고, 버튼 바로 위나 아래에 붙인다 */
private class BalloonPositionProvider(
    private val isAbove: Boolean,
    private val endOffset: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset = IntOffset(
        x = (anchorBounds.right + endOffset - popupContentSize.width).coerceAtLeast(0),
        y = if (isAbove) anchorBounds.top - popupContentSize.height else anchorBounds.bottom
    )
}

/** 둥근 사각형에 "?" 아이콘을 가리키는 꼬리를 붙인 모양 */
private class BalloonShape(private val isTailAtBottom: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        with(density) {
            val tail = TAIL_HEIGHT.toPx()
            val halfWidth = TAIL_HALF_WIDTH.toPx()
            val tailX = size.width - (BALLOON_END_OFFSET + MATERIAL_GUIDE_BUTTON_SIZE / 2).toPx()
            val bodyTop = if (isTailAtBottom) 0f else tail
            val bodyBottom = if (isTailAtBottom) size.height - tail else size.height
            val body = Path().apply {
                addRoundRect(RoundRect(0f, bodyTop, size.width, bodyBottom, CornerRadius(12.dp.toPx())))
            }
            val base = if (isTailAtBottom) bodyBottom else bodyTop
            val tip = if (isTailAtBottom) size.height else 0f
            val triangle = Path().apply {
                moveTo(tailX - halfWidth, base)
                lineTo(tailX, tip)
                lineTo(tailX + halfWidth, base)
                close()
            }
            Outline.Generic(Path.combine(PathOperation.Union, body, triangle))
        }
}

/** "?" 버튼 지름. 아이템 줄은 이만큼 아래에서 시작한다 (HomeItemBoxSection) */
internal val MATERIAL_GUIDE_BUTTON_SIZE = 24.dp
private val GUIDE_ICON_SIZE = 18.dp

/** 버튼 오른쪽 끝에서 말풍선 오른쪽 끝까지. 아이템 칸의 좌우 안쪽 여백(12dp)과 같아 말풍선 끝이 칸 끝에 맞는다 */
private val BALLOON_END_OFFSET = 12.dp
private val TAIL_HEIGHT = 7.dp
private val TAIL_HALF_WIDTH = 7.dp

@Preview(name = "재료 말풍선", widthDp = 320)
@Composable
private fun MaterialGuideBalloonPreview() {
    PlantTheme { MaterialGuideBalloon(isTailAtBottom = true) }
}

@Preview(name = "재료 말풍선 - 다크, 꼬리 위", widthDp = 320)
@Composable
private fun MaterialGuideBalloonDarkPreview() {
    PlantTheme(darkTheme = true) { MaterialGuideBalloon(isTailAtBottom = false) }
}
