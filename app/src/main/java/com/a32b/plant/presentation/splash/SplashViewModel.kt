package com.a32b.plant.presentation.splash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.a32b.plant.BuildConfig
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.domain.model.AppVersionCheckResult
import com.a32b.plant.domain.model.AutoLoginResult
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.appversion.CheckAppVersionUseCase
import com.a32b.plant.domain.usecase.auth.CheckAutoLoginUseCase
import com.a32b.plant.domain.usecase.mypage.ObserveDarkModeUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SplashUiState(
    val isLoading: Boolean = true,
    val isDarkMode: Boolean = false,
    val isFirstScreenReady: Boolean = false,
    val isSplashExitFinished: Boolean = false,
    /** 최소 지원 버전보다 낮아 업데이트 안내만 보여주는 상태 (#662). true면 첫 화면(로그인·홈)을 만들지 않는다 */
    val isUpdateRequired: Boolean = false,
    /** 업데이트 안내 문구 (config/app의 message). null이면 화면의 기본 문구 */
    val updateMessage: String? = null
)

sealed class SplashEvent {
    /**
     * 자동 로그인에서 발견한 세션 만료 안내. 앱 화면이 없는 동안 감지된 만료(#509), 세션을 시작하기 전 SDK 로그아웃(#842),
     * 로그인한 뒤의 화면으로 돌아오던 중 그 밖의 이유로 로그인 화면으로 가게 된 경우(#626)
     */
    data class ShowSessionExpired(val reason: SessionExpiredReason) : SplashEvent()

    /** 로그인 화면에 띄워 둔 세션 만료 안내를 닫는다. 안내가 떠 있던 채 저장됐는데 자동 로그인에 성공해 홈으로 시작한 경우 (#626) */
    data object DismissSessionExpired : SplashEvent()
}

@HiltViewModel
class SplashViewModel @Inject constructor(
    private val checkAutoLoginUseCase: CheckAutoLoginUseCase,
    private val observeDarkModeUseCase: ObserveDarkModeUseCase,
    private val checkAppVersionUseCase: CheckAppVersionUseCase
    ) : ViewModel() {


    private val _destination = MutableStateFlow<Routes?>(null)
    val destination = _destination.asStateFlow()

    private val _uiState = MutableStateFlow(SplashUiState())
    val uiState = _uiState.asStateFlow()

    // 수집하는 곳은 MainActivity 한 곳만 둔다. 여러 곳에서 수집하면 이벤트를 나눠 가져간다.
    private val _event = Channel<SplashEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    private var isNavHostStarted = false
    private var isSessionExpiredSent = false

    init {
        observeDarkMode()
        checkAppVersionThenLogin()
        limitSplashExitWait()
    }

    // 최소 지원 버전 확인을 로그인 확인보다 먼저 한다 (#662)
    // 업데이트가 필요하면 로그인 확인(자동 로그인·세션 만료 처리)을 하지 않고 안내만 보여준다
    private fun checkAppVersionThenLogin() {
        viewModelScope.launch {
            when (val result = checkAppVersionUseCase(BuildConfig.VERSION_CODE.toLong())) {
                AppVersionCheckResult.UpToDate -> checkAuthLogin()
                is AppVersionCheckResult.UpdateRequired -> {
                    _uiState.update { it.copy(isUpdateRequired = true, updateMessage = result.message) }
                    onFirstScreenReady()
                }
            }
        }
    }

    private fun observeDarkMode() {
        viewModelScope.launch {
            observeDarkModeUseCase().collect { isDarkMode ->
                _uiState.update { it.copy(isDarkMode = isDarkMode, isLoading = false) }
            }
        }
    }

    /** 첫 화면에 표시할 데이터가 준비되어 스플래시를 끝내도 될 때 호출 */
    fun onFirstScreenReady() {
        _uiState.update { it.copy(isFirstScreenReady = true) }
    }

    /** 스플래시가 끝났다고 볼 수 있을 때 호출 (Android 12 이하와 신호가 오지 않는 경우에는 대체 시점에 호출) */
    fun onSplashExitFinished() {
        _uiState.update { it.copy(isSplashExitFinished = true) }
    }

    // 제거 신호가 오지 않아도 홈의 다이얼로그가 계속 막히지 않도록 대기 시간을 제한
    // (스플래시 도중 Activity가 재생성되면 제거 신호가 오지 않을 수 있다)
    private fun limitSplashExitWait() {
        viewModelScope.launch {
            _uiState.first { it.isFirstScreenReady }
            delay(MAX_SPLASH_EXIT_WAIT_MILLIS)
            onSplashExitFinished()
        }
    }

    private suspend fun checkAuthLogin() {
        checkAutoLoginUseCase()
            .onSuccess { result ->
                when (result) {
                    is AutoLoginResult.LoggedIn -> startHome()
                    AutoLoginResult.NotLoggedIn -> startSignIn()
                    is AutoLoginResult.SessionExpired -> {
                        sendSessionExpired(result.reason)
                        startSignIn()
                    }
                }
            }
            .onFailure {
                startSignIn()
            }
    }

    /**
     * 자동 로그인 결과로 첫 화면을 만들기 직전에 호출. 저장된 백스택을 버려야 하면 true (#626)
     *
     * 프로세스가 종료됐다가 돌아오면 자동 로그인 결과와 상관없이 이전 화면이 복원되므로, 결과와 맞지 않으면 버린다.
     * - 로그인한 뒤의 화면이었는데 로그인 화면으로 시작: 만료 안내를 한 번 띄운다
     * - 로그인 화면이었는데 홈으로 시작 (조회 실패로 로그인 화면이 떴다가 다음에 성공한 경우 등): 남아 있던 만료 안내를 닫는다
     *
     * 첫 호출에서만 판단한다. 로그인·로그아웃한 뒤 글자 크기 변경 등으로 화면이 다시 만들어져도
     * [destination]은 처음 값 그대로라, 다시 판단하면 보던 화면을 버리게 된다
     *
     * @param wasSignedInScreen 저장된 화면이 로그인한 뒤의 화면이었는지. 저장된 화면 정보가 없으면 null
     */
    fun onNavHostStarting(wasSignedInScreen: Boolean?): Boolean {
        if (isNavHostStarted) return false
        isNavHostStarted = true
        val startsSignedIn = _destination.value != Routes.SignIn
        if (wasSignedInScreen == null || wasSignedInScreen == startsSignedIn) return false
        if (startsSignedIn) {
            _event.trySend(SplashEvent.DismissSessionExpired)
        } else if (!isSessionExpiredSent) {
            // 만료 사유 없이 로그인 화면으로 온 경우(유저 문서 없음·조회 실패·이미 로그아웃된 채로 켜짐)에도 보던 화면이 사라진 이유를 안내한다
            sendSessionExpired(SessionExpiredReason.USER_NOT_FOUND)
        }
        return true
    }

    private fun sendSessionExpired(reason: SessionExpiredReason) {
        isSessionExpiredSent = true
        _event.trySend(SplashEvent.ShowSessionExpired(reason))
    }

    private fun startSignIn() {
        _destination.value = Routes.SignIn
        onFirstScreenReady()
    }

    // 첫 화면 준비 신호는 MainActivity가 홈 초기 로딩 해제(HomeViewModel.isLoading)를 보고 보낸다 (#487)
    private fun startHome() {
        _destination.value = Routes.HomeMain

        // 응답이 없어도 스플래시에 갇히지 않도록 대기 시간을 제한
        viewModelScope.launch {
            delay(MAX_HOME_WAIT_MILLIS)
            onFirstScreenReady()
        }
    }

    private companion object {
        const val MAX_HOME_WAIT_MILLIS = 3_000L

        // 로고 애니메이션(windowSplashScreenAnimationDuration 1000ms)이 끝나기에 충분한 시간
        const val MAX_SPLASH_EXIT_WAIT_MILLIS = 2_000L
    }
}
