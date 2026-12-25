package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 넓은 화면에서 한 화면의 내용이 차지하는 최대 폭 (#613) */
internal val SCREEN_MAX_WIDTH = 600.dp

/**
 * 태블릿·펼친 폴더블처럼 넓은 화면에서 [content]를 최대 [SCREEN_MAX_WIDTH] 폭으로 가운데에 놓는다 (#613)
 *
 * Android 16부터 가장 짧은 변이 600dp 이상인 화면에서는 세로 고정이 무시되어 앱이 가로로도 열린다.
 * 폭이 [SCREEN_MAX_WIDTH] 이하인 화면(일반 폰)에서는 제한이 걸리지 않아 그대로 전체 폭을 쓴다
 */
@Composable
internal fun WidthLimitedScreen(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // widthIn이 먼저 와야 최대 폭이 적용된다
        Box(modifier = Modifier.widthIn(max = SCREEN_MAX_WIDTH).fillMaxSize()) { content() }
    }
}
