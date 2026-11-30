package com.a32b.plant.presentation.home.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * 홈 카드 진행 바 위 줄: 왼쪽 "업그레이드 진행도", 오른쪽 진행 값 ("45% (1시간 48분/4시간)", "최고 레벨" 등)
 *
 * 작은 화면·큰 글꼴에서 두 글자가 붙고 진행 값이 글자 중간에서 두 줄로 쪼개졌다 (#843)
 * - 제목 + 최소 간격([MIN_GAP]) + 값이 한 줄에 들어가면 예전 Row(SpaceBetween)처럼 양 끝에 둔다
 * - 안 들어가면 값을 통째로 다음 줄 끝(LTR 오른쪽, RTL 왼쪽)으로 내린다 (진행 바 끝 위에 그대로 오도록)
 * - 값 혼자서도 한 줄보다 길면 한 줄로 둔 채 폭에 맞게 비율로 줄여 그린다 (쪼개지 않음)
 *
 * FlowRow를 쓰지 않는 이유: 카드 최소 높이는 intrinsic(minIntrinsicHeight)으로 계산되는데 (#376),
 * FlowRow는 배치할 때는 자식을 재서 줄을 나누고, intrinsic 높이를 낼 때는 자식의 minIntrinsicWidth로 줄을 나눠
 * (foundation-layout 1.11.2 FlowLayout.kt) 두 결과가 같다는 보장이 없다
 * → 여기서는 배치와 intrinsic 높이를 같은 판단([ProgressHeaderLine])으로 계산한다
 */
@Composable
internal fun LevelUpProgressHeader(
    progressText: String,
    modifier: Modifier = Modifier
) {
    Layout(
        modifier = modifier,
        content = {
            Text(
                text = LEVEL_UP_PROGRESS_LABEL,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondary
            )
            // 한 줄 고정: 줄바꿈 판단은 위 Layout이 하고, 긴 값은 줄여 그린다
            Text(
                text = progressText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondary,
                maxLines = 1,
                softWrap = false
            )
        },
        measurePolicy = ProgressHeaderMeasurePolicy
    )
}

internal const val LEVEL_UP_PROGRESS_LABEL = "업그레이드 진행도"

// 제목과 값 사이 최소 간격 — 폭이 넉넉하면 양 끝 정렬이라 실제 간격은 더 벌어진다
private val MIN_GAP = 8.dp

/**
 * 한 줄로 둘지와 값을 얼마나 줄일지
 * - [labelWidth]·[valueWidth]: 한 줄로 그렸을 때의 폭 (maxIntrinsicWidth)
 * - [valueScale]: 값 혼자서도 [availableWidth]보다 길 때만 1보다 작다
 */
private class ProgressHeaderLine(labelWidth: Int, valueWidth: Int, gap: Int, availableWidth: Int) {
    val oneLine = labelWidth + gap + valueWidth <= availableWidth
    val valueScale = if (oneLine || valueWidth <= availableWidth) 1f else availableWidth.toFloat() / valueWidth
}

private object ProgressHeaderMeasurePolicy : MeasurePolicy {

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val (labelMeasurable, valueMeasurable) = measurables
        val gap = MIN_GAP.roundToPx()
        val valueWidth = valueMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val labelWidth = labelMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        // 폭 제한이 없으면 한 줄에 다 들어가는 폭을 쓴다 (카드는 fillMaxWidth라 실제 화면에서는 항상 제한 있음)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else labelWidth + gap + valueWidth
        val line = ProgressHeaderLine(labelWidth, valueWidth, gap, width)
        // 값은 한 줄 그대로의 폭으로 잰다 (줄이는 경우에도 원래 크기로 재고 그릴 때 줄임)
        val value = valueMeasurable.measure(Constraints(maxWidth = valueWidth))

        return if (line.oneLine) {
            val label = labelMeasurable.measure(Constraints(maxWidth = (width - gap - value.width).coerceAtLeast(0)))
            val height = maxOf(label.height, value.height).coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(width, height) {
                label.placeRelative(0, 0)
                value.placeRelative(width - value.width, 0)
            }
        } else {
            val label = labelMeasurable.measure(Constraints(maxWidth = width))
            val scaledValueWidth = ceil(value.width * line.valueScale).toInt()
            val scaledValueHeight = ceil(value.height * line.valueScale).toInt()
            val height = (label.height + scaledValueHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(width, height) {
                label.placeRelative(0, 0)
                if (line.valueScale < 1f) {
                    // 왼쪽 위를 기준으로 줄여 줄 끝(LTR 오른쪽, RTL 왼쪽)에 맞춘다
                    // placeRelative는 RTL에서 줄이기 전 폭으로 위치를 뒤집어 값이 줄 밖으로 밀리므로 방향별 위치를 직접 정한다
                    val x = if (layoutDirection == LayoutDirection.Ltr) width - scaledValueWidth else 0
                    value.placeWithLayer(x, label.height) {
                        scaleX = line.valueScale
                        scaleY = line.valueScale
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                } else {
                    value.placeRelative(width - value.width, label.height)
                }
            }
        }
    }

    // 카드 최소 높이 계산용 (#376): measure와 같은 판단으로 높이를 돌려준다
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width)

    // 한 줄에 다 들어가는 폭
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val (label, value) = measurables
        return label.maxIntrinsicWidth(height) + MIN_GAP.roundToPx() + value.maxIntrinsicWidth(height)
    }

    // 가장 좁게: 제목이 줄바꿈된 폭 (값은 줄여 그리므로 폭을 요구하지 않음)
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables[0].minIntrinsicWidth(height)

    private fun IntrinsicMeasureScope.intrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val (label, value) = measurables
        val gap = MIN_GAP.roundToPx()
        val valueWidth = value.maxIntrinsicWidth(Constraints.Infinity)
        val labelWidth = label.maxIntrinsicWidth(Constraints.Infinity)
        val line = ProgressHeaderLine(labelWidth, valueWidth, gap, width)
        val valueHeight = value.minIntrinsicHeight(valueWidth)
        return if (line.oneLine) {
            maxOf(label.minIntrinsicHeight((width - gap - valueWidth).coerceAtLeast(0)), valueHeight)
        } else {
            label.minIntrinsicHeight(width) + ceil(valueHeight * line.valueScale).toInt()
        }
    }
}
