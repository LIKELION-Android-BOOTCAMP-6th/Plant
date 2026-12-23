package com.a32b.plant.presentation

import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.a32b.plant.R
import com.a32b.plant.core.navigation.PlantAppNavigation
import com.a32b.plant.core.navigation.isBottomTab
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.session.SessionExpiredObserver
import com.a32b.plant.domain.usecase.auth.SignOutUseCase
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.presentation.core.component.BottomBar
import com.a32b.plant.presentation.core.component.ConfirmDialog
import com.a32b.plant.presentation.core.extension.openPlayStoreDetails
import com.a32b.plant.presentation.home.viewmodel.HomeViewModel
import com.a32b.plant.presentation.splash.SplashEvent
import com.a32b.plant.presentation.splash.SplashViewModel
import com.a32b.plant.presentation.splash.UpdateRequiredDialog
import com.a32b.plant.presentation.studying.session.StudySessionController
import com.a32b.plant.presentation.studying.session.toStudyingRoute
import com.a32b.plant.presentation.theme.PlantTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: SplashViewModel by viewModels()

    @Inject
    lateinit var sessionExpiredObserver: SessionExpiredObserver

    @Inject
    lateinit var signOutUseCase: SignOutUseCase

    @Inject
    lateinit var studySessionController: StudySessionController

    // 시스템 바에 적용할 앱 다크모드 설정. null이면 아직 값을 읽기 전
    private var appDarkMode: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        if (isOpenedOverRunningApp()) {
            super.onCreate(savedInstanceState)
            finish()
            return
        }
        // applySystemBarStyle(내부의 enableEdgeToEdge)이 decorView를 만들기 때문에 먼저 호출하면 스플래시 테마(ActionBar 있음)로 창이 구성됨
        val compatSplashScreen = installSplashScreen()
        applySystemBarStyle()
        compatSplashScreen.setKeepOnScreenCondition {
            //해당 값이 트루일 동안 스플래시 유지
            val uiState = viewModel.uiState.value
            // 업데이트가 필요하면 첫 화면(destination)을 정하지 않으므로 그 조건은 보지 않는다 (#662)
            (viewModel.destination.value == null && !uiState.isUpdateRequired) ||
                uiState.isLoading || !uiState.isFirstScreenReady
        }
        // 시스템 기본 종료 효과(로고 잔상) 없이 첫 화면으로 전환
        // 라이브러리 리스너는 시스템 바 색을 테마 값으로 덮어쓰므로 플랫폼 API를 직접 사용.
        // Android 12(API 31/32)는 직접 제거하면 시스템 바 설정이 되돌아가서 시스템 기본 전환을 쓴다. (Android 11 이하는 원래 즉시 제거됨)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            this.splashScreen.setOnExitAnimationListener { splashScreenView ->
                // 로딩이 빨라도 로고 애니메이션은 끝까지 보여준 뒤 제거
                val iconStart = splashScreenView.iconAnimationStart
                val iconDuration = splashScreenView.iconAnimationDuration
                val remainingMillis = if (iconStart != null && iconDuration != null) {
                    Duration.between(Instant.now(), iconStart.plus(iconDuration)).toMillis()
                } else {
                    0L
                }
                splashScreenView.postDelayed({
                    splashScreenView.remove()
                    // remove()가 시스템 바를 스플래시 이전 값으로 되돌릴 수 있어 앱 설정으로 다시 적용
                    applySystemBarStyle()
                    viewModel.onSplashExitFinished()
                }, remainingMillis.coerceAtLeast(0L))
            }
        }

        super.onCreate(savedInstanceState)
        // 화면이 다시 만들어질 때나 최근 앱에서 다시 열 때는 처음 받은 intent가 그대로 오므로 새로 누른 것으로 보지 않는다
        val isRelaunch = savedInstanceState != null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (!isRelaunch) requestOpenStudyingIfNeeded(intent)

        // Android 12 이하는 스플래시 제거 시점을 알 수 없어 첫 화면 준비 신호만 사용한다
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) viewModel.onSplashExitFinished()

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            if (uiState.isLoading) return@setContent

            // 다크모드 값을 읽기 전에는 onCreate의 시스템 기준을 유지하고, 읽은 뒤부터 앱 설정을 따른다
            LaunchedEffect(uiState.isDarkMode) {
                appDarkMode = uiState.isDarkMode
                applySystemBarStyle()
            }

            PlantTheme(darkTheme = uiState.isDarkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // 최소 지원 버전보다 낮으면 안내만 보여주고 화면(내비게이션)은 만들지 않는다 (#662)
                    // 뒤로가기는 앱 종료 — 다이얼로그만 닫히고 앱을 쓸 수 있으면 안 된다
                    if (uiState.isUpdateRequired) {
                        // 앱을 쓸 수 없어 공부를 이어갈 수 없으므로 지금까지의 시간을 백업하고 타이머와 알림을 정리한다 (#514)
                        LaunchedEffect(Unit) { studySessionController.closeKeepingBackup() }
                        // 다이얼로그가 뜨기 전(스플래시 종료 대기 중)에도 뒤로가기는 앱 종료
                        BackHandler { finish() }
                        // 다이얼로그는 별도 창이라 스플래시 로고 위에 뜨지 않도록 스플래시가 끝난 뒤에 띄운다 (홈 다이얼로그와 같은 기준, #507)
                        if (uiState.isSplashExitFinished) {
                            UpdateRequiredDialog(
                                message = uiState.updateMessage,
                                onUpdate = { openPlayStoreDetails() },
                                onBack = { finish() }
                            )
                        }
                        return@Surface
                    }

                    val navController = rememberNavController()
                    val navBackStackEntry by navController.currentBackStackEntryAsState()

                    /** 현재 유저 정보를 못 찾을 시
                    1. 학습 타이머 서비스와 알림 정리
                    2. 로그아웃(앱 세션 클리어)
                    3. 로그인 화면으로 이동
                    4. 유저 정보 조회 실패 다이얼로그 표출
                     */
                    var sessionExpiredReasonOrdinal by rememberSaveable { mutableStateOf<Int?>(null) }
                    val sessionExpiredReason = sessionExpiredReasonOrdinal?.let { SessionExpiredReason.entries[it] }
                    val lifecycleOwner = LocalLifecycleOwner.current

                    LaunchedEffect(Unit) {
                        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            // NavHost 그래프가 설정되기 전에 navigate하면 크래시하므로 첫 화면이 생길 때까지 수집을 미룬다 (#509)
                            // 그 전에 발생한 이벤트는 Channel에 남아 있다가 수집을 시작하면 전달되므로 유실되지 않는다
                            navController.currentBackStackEntryFlow.first()
                            sessionExpiredObserver.event.collect { reason ->
                                val alreadyAtSignIn = navController.currentBackStackEntry
                                    ?.destination?.hasRoute<Routes.SignIn>() == true
                                if (alreadyAtSignIn) return@collect

                                // 아래 이동으로 학습 화면이 백스택에서 지워지면 타이머를 멈출 곳이 없으므로 이동 전에 정리 (#545)
                                // 보통은 현재 유저가 사라질 때 관리자가 먼저 정리하고, 현재 유저가 없던 상태에서 온 만료만 여기서 정리된다 (#883)
                                studySessionController.close()

                                signOutUseCase()

                                navController.navigate(Routes.SignIn) {
                                    popUpTo(0) { inclusive = true }
                                }

                                sessionExpiredReasonOrdinal = reason.ordinal
                            }
                        }
                    }

                    // 자동 로그인이 찾은 세션 만료(앱 화면이 없는 동안 감지된 만료, 세션을 시작하기 전 SDK 로그아웃(#842))와
                    // 저장된 이전 화면 대신 로그인 화면으로 시작한 경우(#626)는 이미 로그인 화면이므로
                    // 위 이벤트 처리(로그인 화면이면 건너뜀) 대신 여기서 타이머 정리와 안내만 한다 (#509)
                    // 이 컴포저블보다 먼저 보낸 이벤트는 Channel에 남아 있다가 수집을 시작하면 전달된다
                    LaunchedEffect(Unit) {
                        viewModel.event.collect { event ->
                            when (event) {
                                is SplashEvent.ShowSessionExpired -> {
                                    studySessionController.close()
                                    sessionExpiredReasonOrdinal = event.reason.ordinal
                                }
                                SplashEvent.DismissSessionExpired -> sessionExpiredReasonOrdinal = null
                            }
                        }
                    }

                    // 저장돼 있던 안내 창을 자동 로그인 결과가 나오기 전에 만들지 않도록 첫 화면이 준비된 뒤에 띄운다 (#626)
                    if (sessionExpiredReason != null && uiState.isFirstScreenReady) {
                        val (text, semiText) = when (sessionExpiredReason) {
                            SessionExpiredReason.DUPLICATE_LOGIN ->
                                "다른 기기에서 로그인되었어요." to "보안을 위해 자동 로그아웃돼요."
                            SessionExpiredReason.USER_NOT_FOUND ->
                                "로그인한 유저의 정보를 찾을 수 없어요." to "다시 로그인해 주세요."
                        }
                        ConfirmDialog(
                            text = text,
                            semiText = semiText,
                            isSingleBtn = true,
                            confirmBtnText = stringResource(R.string.common_confirm),
                            onDismiss = {},
                            onConfirm = { sessionExpiredReasonOrdinal = null }
                        )
                    }

                    // HomeMain BackStackEntry가 스택에 있을 때 HomeScreen과 동일한
                    // HomeViewModel 인스턴스를 공유해 recoverySession 상태를 관찰한다.
                    // HomeMain이 스택에 없는 경우(로그인 화면 등) null을 반환해 차단하지 않는다.
                    //
                    // [기술 부채] hiltViewModel()과 remember()가 ?.let / ?: 안에서 조건부 호출됨 —
                    // Compose Rules of Hooks 위반. homeBackStackEntry는 실제로 null → non-null
                    // 단방향 전환만 하므로 현재 nav 구조에서는 안전하게 동작하나,
                    // 근본 해결을 위해서는 RecoverySessionHolder 싱글톤 도입 필요.
                    val homeBackStackEntry = remember(navBackStackEntry) {
                        try { navController.getBackStackEntry<Routes.HomeMain>() }
                        catch (_: Exception) { null }
                    }
                    val homeViewModel = homeBackStackEntry?.let { hiltViewModel<HomeViewModel>(it) }
                    val recoverySession: StudyingSession? by (
                        homeViewModel
                            ?.recoverySession
                            ?.collectAsState()
                            ?: remember { mutableStateOf(null) }
                    )

                    // 홈 초기 로딩이 끝나 첫 화분이 화면에 반영된 뒤 스플래시를 끝내 기본 화면이 보이지 않게 한다.
                    // 홈은 화분 있음·화분 없음·조회 실패·유저 없음 모두에서 초기 로딩을 해제한다 (#487)
                    LaunchedEffect(homeViewModel) {
                        homeViewModel?.isLoading?.first { !it } ?: return@LaunchedEffect
                        withFrameNanos { }
                        viewModel.onFirstScreenReady()
                    }

                    // 알림을 눌러 열렸으면 진행 중인 학습 화면으로 보낸다 (#883)
                    // 앱을 새로 켠 경우 자동 로그인이 끝나 첫 화면이 정해진 뒤에 이동한다
                    val currentHomeViewModel by rememberUpdatedState(homeViewModel)
                    LaunchedEffect(Unit) {
                        navController.currentBackStackEntryFlow.first()
                        // 화면이 겹쳐 떠 있을 때(MainActivity가 두 개) 가려진 쪽이 요청을 먼저 처리하지 않도록 보이는 동안만 받는다
                        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            studySessionController.isOpenRequested.collect { requested ->
                                if (!requested) return@collect
                                val isSignedOut = navController.currentBackStackEntry?.destination?.hasRoute<Routes.SignIn>() == true
                                val session = if (isSignedOut) null else studySessionController.findSessionToOpen()
                                // 세션을 찾는 동안 화면이 바뀌었을 수 있으므로 지금 화면을 다시 본다
                                val destination = navController.currentBackStackEntry?.destination
                                val isAtStudying = destination?.hasRoute<Routes.Studying>() == true
                                if (session != null && !isAtStudying) navController.navigate(session.toStudyingRoute())
                                studySessionController.onOpenRequestHandled()
                                // 갈 세션이 없으면 홈이 미뤄 둔 복구 확인·출석 판단을 이어서 한다
                                if (session == null && destination?.hasRoute<Routes.HomeMain>() == true) currentHomeViewModel?.onHomeResumed()
                            }
                        }
                    }

                    val showBottomBar = navBackStackEntry?.destination?.isBottomTab() ?: false
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        bottomBar = {
                            if (showBottomBar) BottomBar(
                                navController = navController,
                                enabled = recoverySession == null
                            )
                        }
                    ) { innerPadding ->
                        // Modifier.padding()은 inset을 소비하지 않아, 하위 화면의 Scaffold나
                        // imePadding() 등이 같은 시스템 인셋(내비바 등)을 중복으로 더하게 됨.
                        // consumeWindowInsets로 여기서 소비해 하위에서 중복 적용되지 않도록 한다.
                        Box(
                            modifier = Modifier
                                .padding(innerPadding)
                                .consumeWindowInsets(innerPadding)
                        ) {
                            PlantAppNavigation(navController = navController, viewModel = viewModel)
                        }
                    }
                }

            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestOpenStudyingIfNeeded(intent)
    }

    /**
     * 이미 떠 있는 앱 위에 아이콘으로 하나 더 열린 것인지 — 새로 열린 쪽을 닫으면 보던 화면이 그대로 보인다 (#883)
     * 알림으로 연 앱에서 설정 같은 외부 화면을 띄운 채 나갔다가 아이콘을 누르면 매니페스트의 singleTop이 막지 못하고 하나 더 열린다.
     * 두 개가 되면 뒤에 남은 학습 화면의 "종료"가 앞에서 새로 시작한 다른 공부를 끝낼 수 있다
     */
    private fun isOpenedOverRunningApp(): Boolean =
        !isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)

    private fun requestOpenStudyingIfNeeded(intent: Intent) {
        if (intent.action == ACTION_OPEN_STUDYING) studySessionController.requestOpen()
    }

    /**
     * 앱 다크모드 설정을 기준으로 시스템 바 스타일을 적용 (값을 읽기 전에는 시스템 기준)
     *
     * enableEdgeToEdge는 첫 호출의 스타일을 설정 변경 때마다 다시 적용하므로,
     * 값을 넘기지 않고 appDarkMode를 읽어 첫 호출의 스타일도 최신 설정을 따르게 한다.
     */
    private fun applySystemBarStyle() {
        val detectDarkMode = { resources: Resources ->
            appDarkMode ?: (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT, detectDarkMode),
            navigationBarStyle = SystemBarStyle.auto(NAVIGATION_BAR_LIGHT_SCRIM, NAVIGATION_BAR_DARK_SCRIM, detectDarkMode)
        )
    }

    companion object {
        /** 학습 알림을 눌러 앱을 열 때의 intent action (#883) */
        const val ACTION_OPEN_STUDYING = "com.a32b.plant.action.OPEN_STUDYING"

        // enableEdgeToEdge 기본 내비게이션 바 스타일과 같은 값 (라이브러리에서 공개하지 않음)
        private val NAVIGATION_BAR_LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        private val NAVIGATION_BAR_DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
