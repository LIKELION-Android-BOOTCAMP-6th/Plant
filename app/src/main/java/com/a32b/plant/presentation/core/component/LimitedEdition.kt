package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.a32b.plant.core.util.KST_ZONE_ID
import com.a32b.plant.presentation.theme.limitedRibbonLabel
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 한정판 문구 틀 (#890). 한정판 화분을 새로 낼 때 문구를 바꾸려면 여기만 고친다
 */
object LimitedEditionText {
    /** 모서리 띠 글자 */
    const val RIBBON = "한정판"

    private val SALE_END_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy.MM.dd")

    /** 이름 아래 판매 마지막 날 (예: "2027.01.04 까지"), KST 기준 */
    fun saleEnd(saleEndsAtMillis: Long): String =
        Instant.ofEpochMilli(saleEndsAtMillis).atZone(KST_ZONE_ID).format(SALE_END_DATE_FORMATTER) + " 까지"
}

// 글자 양옆 여백 (띠 자체는 칸 끝까지 이어진다)
private val RIBBON_TEXT_PADDING = 3.dp
// 글자 위아래 여백 (띠 두께)
private val RIBBON_TEXT_VERTICAL_PADDING = 1.5.dp
// 띠를 글자 양옆으로 길게 그리는 길이. 칸 경계에서 잘려 모서리에 걸친 모양이 된다
private val RIBBON_EXTENSION = 200.dp

private val SQRT2 = sqrt(2f)

// 글자를 키워 판매 마지막 날이 칸에 안 들어갈 때 줄일 수 있는 가장 작은 크기 (sp라 글자 배율만큼 커지므로 작게 둔다)
// 6sp는 화면 폭 320dp·글꼴 2.0에서 마지막 글자가 잘렸다 (#981)
private val SALE_END_MIN_FONT_SIZE = 5.5.sp

/**
 * 한정판 표시 (#890) — 한정판 화분을 새로 낼 때 PotType의 isLimited·saleEndsAtMillis만 채우면 같은 모양으로 나온다
 * - [LimitedEditionRibbon]: 칸 왼쪽 위 모서리에 45도로 걸친 붉은 "한정판" 띠
 * - [LimitedSaleEndText]: 이름 아래 붉은 글씨 판매 마지막 날 (예: "2027.01.04 까지")
 * 문구는 [LimitedEditionText]에 모아 둔다
 */

/**
 * 칸 왼쪽 위 모서리에 45도로 걸친 붉은 "한정판" 띠
 * 칸 위에 겹쳐 쓴다: 부모 Box 안에서 Modifier.align(Alignment.TopStart)로 왼쪽 위에 놓는다
 * 그림을 덜 가리도록 글자가 들어가는 만큼만 모서리에서 떨어뜨린다 (글자 크기를 키우면 그만큼 안쪽으로 온다)
 * 자기 크기는 띠가 걸친 모서리 정사각형뿐이라, 칸의 다른 곳(가격 버튼 등)을 덮지 않는다 (TalkBack 터치 탐색이 띠에 걸리지 않게)
 */
@Composable
fun LimitedEditionRibbon(modifier: Modifier = Modifier) {
    Layout(
        content = { RibbonText(LimitedEditionText.RIBBON) },
        modifier = modifier
            // 띠의 양 끝이 칸 밖으로 나가지 않게 칸 경계에서 자른다
            .clipToBounds()
            .clearAndSetSemantics { contentDescription = LimitedEditionText.RIBBON }
    ) { measurables, constraints ->
        val placeable = measurables.single().measure(Constraints())
        // d = 모서리에서 띠 가운데 선까지의 수직 거리. 모서리에서 t만큼 떨어진 곳의 칸 안 길이는 2t이므로,
        // 띠의 모서리 쪽 가장자리(d - 높이/2)에서도 글자 폭이 들어가려면 d ≥ (폭 + 높이) / 2
        val distance = (placeable.width + placeable.height) / 2f
        // 수직 거리 d인 45도 선의 가운데 점은 (d/√2, d/√2)
        val center = distance / SQRT2
        // 띠의 바깥 가장자리(수직 거리 d + 높이/2)가 축과 만나는 점까지가 한 변 → 띠가 이 정사각형 안에서 잘린다
        val side = ceil(SQRT2 * (distance + placeable.height / 2f)).toInt()
        layout(
            side.coerceAtMost(constraints.maxWidth).coerceAtLeast(constraints.minWidth),
            side.coerceAtMost(constraints.maxHeight).coerceAtLeast(constraints.minHeight)
        ) {
            // 가운데를 기준으로 -45도 돌린다 (graphicsLayer 기본 회전 기준이 가운데)
            placeable.placeWithLayer(
                x = (center - placeable.width / 2f).roundToInt(),
                y = (center - placeable.height / 2f).roundToInt()
            ) { rotationZ = -45f }
        }
    }
}

/**
 * 판매 마지막 날 (예: "2027.01.04 까지"), 붉은 글씨
 * @param saleEndsAtMillis null(상시 판매)이면 [reserveSpace]일 때 같은 높이의 빈 줄만 둔다 (한 줄에 놓인 칸끼리 높이를 맞출 때)
 * @param onTextLayout 실제로 그린 배치 결과(줄인 크기 포함). 테스트에서만 넘긴다 (#981)
 */
@Composable
fun LimitedSaleEndText(
    saleEndsAtMillis: Long?,
    modifier: Modifier = Modifier,
    reserveSpace: Boolean = false,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null
) {
    if (saleEndsAtMillis == null && !reserveSpace) return
    // 글자를 키워 폭이 모자라면 줄여서라도 끝까지 보인다 ("2027.01."처럼 잘리면 날짜를 잘못 읽음)
    FitOneLineText(
        text = saleEndsAtMillis?.let(LimitedEditionText::saleEnd) ?: " ",
        style = MaterialTheme.typography.labelSmall,
        minFontSize = SALE_END_MIN_FONT_SIZE,
        modifier = modifier,
        color = MaterialTheme.colorScheme.error,
        onTextLayout = onTextLayout
    )
}

/** 띠 한 줄: 글자 크기만큼 재고, 붉은 띠는 양옆으로 길게 그린다 (부모가 칸 경계에서 자른다) */
@Composable
private fun RibbonText(text: String) {
    val color = MaterialTheme.colorScheme.error
    Text(
        text = text,
        modifier = Modifier
            .drawBehind {
                val extension = RIBBON_EXTENSION.toPx()
                drawRect(color = color, topLeft = Offset(-extension, 0f), size = Size(size.width + extension * 2, size.height))
            }
            .padding(horizontal = RIBBON_TEXT_PADDING, vertical = RIBBON_TEXT_VERTICAL_PADDING),
        style = MaterialTheme.typography.limitedRibbonLabel,
        color = MaterialTheme.colorScheme.onError,
        maxLines = 1,
        softWrap = false
    )
}
