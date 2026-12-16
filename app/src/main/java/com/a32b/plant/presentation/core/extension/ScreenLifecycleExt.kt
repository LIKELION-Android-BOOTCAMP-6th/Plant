package com.a32b.plant.presentation.core.extension

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

/**
 * 이 화면이 지금 보이는 상태(STARTED 이상)인지 — 홈 버튼·화면 끄기로 안 보이게 되면(ON_STOP) false가 된다
 *
 * 화면이 안 보이는 동안에도 켜질 수 있는 다이얼로그(타이머·서비스 값으로 켜지는 안내)를 감쌀 때 쓴다 (#919).
 * 앱 밖에서 켜진 다이얼로그 창이 돌아온 뒤에도 크기 0x0으로 남아 화면만 어두워진 일이 있었고(Galaxy S9+, Android 10, 원인 미확정),
 * 화면이 보이는 동안 새로 만든 창은 정상이었다. 그래서 창을 화면이 다시 보일 때 만든다.
 *
 * ```
 * val isScreenStarted = isScreenStarted()
 * if (uiState.isNoticeShown && isScreenStarted) ConfirmDialog(...)
 * ```
 *
 * 다이얼로그가 떠 있는 채로 화면이 안 보이게 되면 창만 닫혔다가 돌아올 때 다시 만들어진다. onDismiss는 불리지 않아 표시 상태는 그대로다.
 *
 * 쓸 때 주의:
 * - 화면 함수 본문에서 부른다. Compose `Dialog` 안의 [LocalLifecycleOwner]는 화면이 아니라 Activity다
 * - NavHost에서 다른 화면으로 나가는 전환 중인 화면도 false다 (navigation 2.9.8 `updateBackStackLifecycle` 주석 기준, 직접 확인하지 않음)
 * - 창이 다시 만들어지면 창 안에서 `remember`로 들고 있던 값(스크롤 위치 등)은 처음부터 다시 시작한다. 유지할 값은 ViewModel에 둔다
 */
@Composable
fun isScreenStarted(): Boolean {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return state.isAtLeast(Lifecycle.State.STARTED)
}
