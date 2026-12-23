package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics

// 덮개 투명도: M3 BottomSheetDefaults.ScrimColor와 같은 값 (material3 1.4.0 ScrimTokens.ContainerOpacity)
internal const val LOADING_SCRIM_ALPHA = 0.32f

/**
 * 화면·다이얼로그 안을 덮는 반투명 로딩 덮개.
 *
 * 덮개는 터치만 막는다. TalkBack의 두 번 탭은 터치를 거치지 않으므로, 덮개 아래 내용에는
 * [hideFromAccessibilityWhileLoading]을 같은 조건으로 함께 붙인다 (#767)
 */
@Composable
fun LoadingBox(modifier: Modifier = Modifier.fillMaxSize()){
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = LOADING_SCRIM_ALPHA))
            .pointerInput(Unit){ detectTapGestures {  } }, //백그라운드 클릭 불가하게 처리
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * [LoadingBox]가 떠 있는 동안([isLoading]) 덮개 아래 내용을 접근성 트리에서 빼서, TalkBack이 포커스를 주거나 실행하지 못하게 한다 (#767).
 * 덮개 자체가 아니라 덮개 아래 내용(덮개의 형제)에 붙인다. 하드웨어 키보드 포커스는 막지 않는다.
 */
fun Modifier.hideFromAccessibilityWhileLoading(isLoading: Boolean): Modifier =
    if (isLoading) this.clearAndSetSemantics { } else this
