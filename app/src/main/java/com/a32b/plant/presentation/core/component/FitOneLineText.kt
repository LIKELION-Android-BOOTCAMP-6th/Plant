package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit

/**
 * 한 줄 글자. 폭이 모자랄 때만(글자 크기를 키운 경우 등) [minFontSize]까지 줄여 끝까지 보이게 한다 (#890)
 * 가격·날짜처럼 잘리면 다른 값으로 읽히는 글자에 쓴다 ("3,000"이 "3,00"으로 보이는 등)
 *
 * 들어갈 때는 자동 크기를 쓰지 않는다: TextAutoSize는 들어가도 기기 dpi에 따라 한 단계 작게 나올 수 있다 (PR #734)
 * 줄여도 높이는 원래 크기로 그렸을 때의 한 줄 높이([rememberOneLineTextHeight])를 지킨다: 한 줄에 놓인 칸(줄인 칸·안 줄인 칸)끼리 높이가 맞게
 *   (style.lineHeight가 아니다: 기본 줄 높이 스타일은 한 줄이면 lineHeight를 적용하지 않고 글꼴 높이로 그린다)
 * BoxWithConstraints(SubcomposeLayout)라 부모가 intrinsic 크기를 물으면 안 된다
 *
 * [overflow]: [minFontSize]까지 줄여도 넘칠 때의 처리. 기본은 잘라내기(Clip)
 *   닉네임처럼 끝이 잘려도 다른 값으로 읽히지 않는 글자는 [TextOverflow.Ellipsis]로 말줄임한다 (#876)
 *   (TextAutoSize.StepBased는 말줄임이 생기지 않는 가장 큰 크기를 고르고, 최소 크기에서도 넘치면 말줄임한다)
 * [onTextLayout]: 실제로 그린 배치 결과(줄인 크기 포함)를 받는다
 *   semantics의 GetTextLayoutResult는 style을 원래 style(줄이기 전 크기)로 돌려줘서 layoutInput.style.fontSize로는 줄인 크기를 알 수 없다 (#876)
 *   기본 null: 넘기지 않는 곳은 예전과 같은 Text 노드로 그린다
 */
@Composable
fun FitOneLineText(
    text: String,
    style: TextStyle,
    minFontSize: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null
) {
    val textMeasurer = rememberTextMeasurer()
    BoxWithConstraints(
        modifier = modifier.heightIn(min = rememberOneLineTextHeight(style)),
        contentAlignment = Alignment.CenterStart
    ) {
        val fits = !textMeasurer.measure(
            text = text,
            style = style,
            maxLines = 1,
            constraints = Constraints(maxWidth = constraints.maxWidth)
        ).hasVisualOverflow
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            overflow = overflow,
            onTextLayout = onTextLayout,
            autoSize = if (fits) null else TextAutoSize.StepBased(minFontSize = minFontSize, maxFontSize = style.fontSize)
        )
    }
}

/**
 * [style]로 "0" 한 줄을 그린 높이. 앱 글꼴에 있는 글자(숫자·한글)만 쓰면 실제 한 줄 높이와 같다.
 * 같은 줄의 다른 칸이 [FitOneLineText]와 높이를 맞출 때 쓴다
 * (예: 상점 "보유 중"이 같은 줄 가격 버튼과 높이를 맞춤)
 */
@Composable
fun rememberOneLineTextHeight(style: TextStyle): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(style, density, textMeasurer) {
        with(density) { textMeasurer.measure(text = "0", style = style, maxLines = 1).size.height.toDp() }
    }
}
