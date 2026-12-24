package com.a32b.plant.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

// 같은 역할 색이라도 라이트와 다크에서 글자·배경 조합을 다르게 써야 하는 곳의 공용 색 (#676)
// 라이트에서는 모두 넘겨받은 값이나 스타일에 지정된 색을 그대로 쓴다

/**
 * primary 배경 위 글자색. Text의 color에 넘긴다.
 *
 * Type.kt 스타일의 글자색(onSurface)은 다크에서 밝은 색이라 다크 primary(9EBB6D) 위 대비가 약 1.9:1이다 → 다크만 onPrimary(검정)
 *
 * @param isPrimary 지금 배경이 primary인지. 비활성 버튼·고르지 않은 칩이면 false로 넘겨 스타일 색을 그대로 쓴다
 */
@Composable
@ReadOnlyComposable
fun textColorOnPrimary(isPrimary: Boolean = true): Color =
    if (isPrimary && LocalIsDarkTheme.current) MaterialTheme.colorScheme.onPrimary else Color.Unspecified

/**
 * 글자 수·고르지 않은 탭처럼 흐리게 보일 글자색.
 *
 * 라이트는 outline 그대로. 다크 outline(5F705F)은 화면 배경 위 글자 대비가 약 3.5:1이라 서브 폰트 색을 쓴다
 */
@Composable
@ReadOnlyComposable
fun subtleTextColor(): Color =
    if (LocalIsDarkTheme.current) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.outline

/**
 * 닫기·학습 종료처럼 강조하지 않는 버튼의 배경색. 다크는 취소 버튼과 같은 outline을 쓴다.
 *
 * @param light 라이트에서 쓸 색. 다크에서 이 역할들(surface·surfaceVariant·secondaryContainer)은 화면·다이얼로그 배경과 비슷하게 어두워 버튼이 묻힌다
 */
@Composable
@ReadOnlyComposable
fun neutralButtonColor(light: Color): Color =
    if (LocalIsDarkTheme.current) MaterialTheme.colorScheme.outline else light
