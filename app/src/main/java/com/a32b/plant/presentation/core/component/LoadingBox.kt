package com.a32b.plant.presentation.core.component

import android.annotation.SuppressLint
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.a32b.plant.R

// 덮개 투명도: M3 BottomSheetDefaults.ScrimColor와 같은 값 (material3 1.4.0 ScrimTokens.ContainerOpacity)
internal const val LOADING_SCRIM_ALPHA = 0.32f

/**
 * 화면·다이얼로그 안을 덮는 반투명 로딩 덮개.
 *
 * 덮개는 터치만 막는다. TalkBack의 두 번 탭은 터치를 거치지 않으므로, 덮개 아래 내용에는
 * [hideFromAccessibilityWhileLoading]을 같은 조건으로 함께 붙인다 (#767)
 *
 * [message]는 화면에 그리지 않고 TalkBack에만 알리는 진행 안내다. 무엇을 하는 중인지 구분해 줄 화면에서만 따로 넘긴다 (#768)
 *
 * [modifier] 기본값은 lint 권고(Modifier)와 다르게 fillMaxSize로 둔다. 바꾸면 LoadingBox()가 화면 전체의 터치를 막지 못한다 (#630)
 */
@SuppressLint("ModifierParameter")
@Composable
fun LoadingBox(
    modifier: Modifier = Modifier.fillMaxSize(),
    message: String = stringResource(R.string.loading_in_progress)
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = LOADING_SCRIM_ALPHA))
            .pointerInput(Unit){ detectTapGestures {  } }, //백그라운드 클릭 불가하게 처리
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.announceLoading(message),
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/**
 * 로딩 표시(스피너)가 나타나면 TalkBack이 [message]를 읽게 한다. 화면에는 보이지 않는다 (#768)
 *
 * liveRegion: 포커스가 오지 않아도 로딩 표시가 뜬 것을 알리게 한다.
 * paneTitle은 확인 창이 닫히며 덮개가 뜨는 삭제 흐름에서 대부분 읽히지 않아 쓰지 않았다 (에뮬레이터 API 33 TalkBack 14.2로 비교, #768)
 *
 * 버튼 자리에 스피너를 보여줄 때는 버튼 안에 넣지 말고 버튼 위에 겹쳐 그린다.
 * 버튼 글자를 지우고 스피너만 버튼 안에 넣었더니, 버튼 가장자리를 짚어도 아무것도 읽지 않았다 (같은 환경에서 비교, #1001)
 */
fun Modifier.announceLoading(message: String): Modifier = semantics {
    liveRegion = LiveRegionMode.Polite
    contentDescription = message
}

/**
 * [LoadingBox]가 떠 있는 동안([isLoading]) 덮개 아래 내용을 접근성 트리에서 빼서, TalkBack이 포커스를 주거나 실행하지 못하게 한다 (#767).
 * 덮개 자체가 아니라 덮개 아래 내용(덮개의 형제)에 붙인다. 하드웨어 키보드 포커스는 막지 않는다.
 */
fun Modifier.hideFromAccessibilityWhileLoading(isLoading: Boolean): Modifier =
    if (isLoading) this.clearAndSetSemantics { } else this
