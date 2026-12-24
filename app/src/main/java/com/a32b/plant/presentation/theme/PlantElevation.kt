package com.a32b.plant.presentation.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 그림자 높이 공통 값 (#677). 화면에서 그림자 높이를 숫자로 직접 쓰지 않고 이 값을 쓴다.
 *
 * 다크 모드는 그림자 없이 배경색으로 높이를 구분한다 (Theme.kt의 DarkColorScheme 참고, #676)
 */
object PlantElevation {
    /** 그림자 없음. 다이얼로그는 뒤의 어두운 막으로 구분되므로 이 값을 쓴다 */
    val none: Dp = 0.dp

    /** 화면 위에 놓인 카드·칩·버튼·메뉴. 라이트에서만 그림자가 있다 */
    val card: Dp
        @Composable
        @ReadOnlyComposable
        get() = if (LocalIsDarkTheme.current) none else 2.dp

    /**
     * 카드 위에 겹쳐 뜨는 메뉴의 테두리. 다크에서만 있다
     *
     * 다크는 메뉴 배경(2E3B2E)이 화분 상세의 기록 카드와 같은 색이라, 그림자가 없으면 메뉴 경계가 보이지 않는다
     */
    val menuBorder: BorderStroke?
        @Composable
        @ReadOnlyComposable
        get() = if (LocalIsDarkTheme.current) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null
}
