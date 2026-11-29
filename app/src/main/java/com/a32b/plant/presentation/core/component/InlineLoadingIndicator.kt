package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// 이 시간 안에 로딩이 끝나면(화면에서 빠지면) 아무것도 그리지 않는다 — 캐시에서 금방 오는 전환에서 깜빡이지 않게 (#827)
internal const val INLINE_LOADING_SHOW_DELAY_MS = 300L

/**
 * 덮개 없는 로딩 표시 (#827). 목록·내용을 다시 불러올 뿐이라 화면을 막을 필요가 없는 곳에 쓴다.
 *
 * - 배경이 없고 터치를 받지 않는다 → 아래 화면을 그대로 누를 수 있다
 * - 화면에 들어온 뒤 [showDelayMillis]가 지나야 보인다. 지연은 이 컴포저블이 화면에 있는 동안 한 번만 센다
 *   (로딩 상태가 이어지는 동안 계속 그려 두면, 검색어를 이어 입력해도 지연이 처음부터 다시 시작되지 않는다)
 * - [modifier]가 차지하는 자리의 가운데에 그린다. 표시 전에도 같은 자리를 차지하므로 보일 때 화면이 밀리지 않는다
 *
 * 삭제·저장처럼 끝날 때까지 막아야 하는 작업은 [LoadingBox]를 쓴다.
 */
@Composable
fun InlineLoadingIndicator(
    modifier: Modifier = Modifier,
    showDelayMillis: Long = INLINE_LOADING_SHOW_DELAY_MS
) {
    var isShown by remember { mutableStateOf(showDelayMillis <= 0L) }
    if (!isShown) {
        LaunchedEffect(Unit) {
            delay(showDelayMillis)
            isShown = true
        }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (isShown) {
            CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp
            )
        }
    }
}
