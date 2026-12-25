package com.a32b.plant.core.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.a32b.plant.presentation.auth.ui.SignInScreen
import com.a32b.plant.presentation.community.ui.CommunityActivityScreen
import com.a32b.plant.presentation.community.ui.CommunityDetailScreen
import com.a32b.plant.presentation.community.ui.CommunityListScreen
import com.a32b.plant.presentation.community.ui.CommunityPostScreen
import com.a32b.plant.presentation.core.component.BottomBarScaffold
import com.a32b.plant.presentation.core.component.BottomBarState
import com.a32b.plant.presentation.core.component.WidthLimitedScreen
import com.a32b.plant.presentation.feedback.ui.BugReportScreen
import com.a32b.plant.presentation.feedback.ui.ImprovementSuggestionScreen
import com.a32b.plant.presentation.home.ui.HomeScreen
import com.a32b.plant.presentation.shop.ui.ShopScreen
import com.a32b.plant.presentation.goalPresets.ui.GoalPresetsScreen
import com.a32b.plant.presentation.mypage.ui.AccountManageScreen
import com.a32b.plant.presentation.mypage.ui.BlockedUsersScreen
import com.a32b.plant.presentation.mypage.ui.FeedbackMenuScreen
import com.a32b.plant.presentation.mypage.ui.MyPageScreen
import com.a32b.plant.presentation.mypage.ui.OpenSourceLicenseScreen
import com.a32b.plant.presentation.mypage.ui.TermsAndPoliciesScreen
import com.a32b.plant.presentation.pot.ui.NewBornTreeScreen
import com.a32b.plant.presentation.pot.ui.PotListScreen
import com.a32b.plant.presentation.report.ReportScreen
import com.a32b.plant.presentation.splash.SplashViewModel
import com.a32b.plant.presentation.studyPlanDetail.ui.StudyPlanDetailScreen
import com.a32b.plant.presentation.studying.ui.StudyResultScreen
import com.a32b.plant.presentation.studying.ui.StudyingScreen

private const val NAV_TRANSITION_DURATION_MS = 400
private const val TAB_FADE_DURATION_MS = 200

/** 출발·도착 화면이 모두 하단바 탭 화면인 전환인지 (#674) */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isBetweenBottomTabs(): Boolean =
    initialState.destination.isBottomTab() && targetState.destination.isBottomTab()

@Composable
internal fun PlantAppNavigation(navController: NavHostController, viewModel: SplashViewModel, bottomBarState: BottomBarState) {

    val splashUiState by viewModel.uiState.collectAsState()
    val destination by viewModel.destination.collectAsState()
    destination?.let { startRoute ->
        PlantNavHost(
            navController = navController,
            startDestination = startRoute,
            shouldDiscardBackStack = viewModel::onNavHostStarting
        ) {

            widthLimitedComposable<Routes.HomeMain>(bottomBarState) {
                HomeScreen(
                    navController,
                    isSplashFinished = splashUiState.isFirstScreenReady && splashUiState.isSplashExitFinished
                )
            }
            widthLimitedComposable<Routes.Mypage>(bottomBarState) { MyPageScreen(navController) }
            widthLimitedComposable<Routes.FeedbackMenu>(bottomBarState) { FeedbackMenuScreen(navController) }
            widthLimitedComposable<Routes.TermsAndPolicies>(bottomBarState) { TermsAndPoliciesScreen(navController) }
            widthLimitedComposable<Routes.AccountManage>(bottomBarState) { AccountManageScreen(navController) }
            widthLimitedComposable<Routes.OpenSourceLicense>(bottomBarState) { OpenSourceLicenseScreen(navController) }
            widthLimitedComposable<Routes.BlockedUsers>(bottomBarState) { BlockedUsersScreen(navController) }

            widthLimitedComposable<Routes.CommunityList>(bottomBarState) {
                CommunityListScreen(navController)
            }

            widthLimitedComposable<Routes.CommunityPost>(bottomBarState) { CommunityPostScreen(navController) }

            widthLimitedComposable<Routes.CommunityDetail>(bottomBarState) {
                CommunityDetailScreen(navController)
            }

            widthLimitedComposable<Routes.Studying>(bottomBarState) { StudyingScreen(navController) }
            widthLimitedComposable<Routes.StudyResult>(bottomBarState) { StudyResultScreen(navController) }
            // 배경색이 화면 전체를 채워야 해서 폭 제한은 화면 안의 카드에만 둔다 (#613)
            composable<Routes.SignIn> { SignInScreen(navController) }
            widthLimitedComposable<Routes.NewBornTree>(bottomBarState) { NewBornTreeScreen(navController) }
            widthLimitedComposable<Routes.StudyPlanDetail>(bottomBarState) { StudyPlanDetailScreen(navController = navController) }
            widthLimitedComposable<Routes.GoalPresets>(bottomBarState) { GoalPresetsScreen(navController) }

            widthLimitedComposable<Routes.PotList>(bottomBarState) { PotListScreen(navController = navController) }
            widthLimitedComposable<Routes.Report>(bottomBarState) { ReportScreen(navController) }
            widthLimitedComposable<Routes.CommunityActivity>(bottomBarState) { CommunityActivityScreen(navController) }
            widthLimitedComposable<Routes.BugReport>(bottomBarState) { BugReportScreen(navController) }
            widthLimitedComposable<Routes.ImprovementSuggestion>(bottomBarState) { ImprovementSuggestionScreen(navController) }
            widthLimitedComposable<Routes.Shop>(bottomBarState) { ShopScreen(navController) }
        }
    }
}

/**
 * 넓은 화면에서 내용 폭을 제한하고(#613), 하단바 여백·배경도 함께 처리하는 화면([BottomBarAwareScreen], #1022)
 * 새 화면은 배경을 화면 전체에 칠해야 하는 경우가 아니면 이 함수로 등록한다.
 * composable로 직접 등록하는 화면은 배경을 화면 전체에 칠해야 전환 중 하단바가 비치지 않는다
 */
private inline fun <reified T : Routes> NavGraphBuilder.widthLimitedComposable(
    bottomBarState: BottomBarState,
    noinline content: @Composable () -> Unit
) {
    composable<T> { entry ->
        BottomBarAwareScreen(destination = entry.destination, bottomBarState = bottomBarState) {
            WidthLimitedScreen(content)
        }
    }
}

/**
 * NavHost 뒤에 있는 하단바([BottomBarScaffold])를 탭 화면은 보여 주고, 나머지 화면은 배경으로 덮는다 (#1022)
 * 배경은 폭 제한 바깥에서 칠해야 넓은 화면의 양옆으로도 하단바가 비치지 않는다
 */
@Composable
internal fun BottomBarAwareScreen(destination: NavDestination, bottomBarState: BottomBarState, content: @Composable () -> Unit) {
    val isBottomTab = destination.isBottomTab()
    if (isBottomTab) {
        DisposableEffect(destination, bottomBarState) {
            bottomBarState.shownTabs += destination
            onDispose { bottomBarState.shownTabs -= destination }
        }
    }
    val modifier = if (isBottomTab) Modifier.windowInsetsPadding(bottomBarState.insets) else Modifier.background(MaterialTheme.colorScheme.background)
    Box(modifier = Modifier.fillMaxSize().then(modifier)) { content() }
}

/**
 * 앱 화면 전환 설정을 담은 NavHost. 전환 테스트가 같은 설정을 쓰도록 화면 목록([PlantAppNavigation])과 나눈다 (#879)
 *
 * [shouldDiscardBackStack]: NavHost를 만들기 직전에 한 번 불러, true면 저장된 백스택을 버리고 [startDestination]부터 시작한다 (#626).
 * 저장 당시 로그인한 뒤의 화면(로그인 화면이 아닌 화면)이었는지를 넘긴다. 저장된 화면 정보가 없으면(일반 실행 등) null
 */
@Composable
internal fun PlantNavHost(
    navController: NavHostController,
    startDestination: Routes,
    shouldDiscardBackStack: (wasSignedInScreen: Boolean?) -> Boolean = { false },
    builder: NavGraphBuilder.() -> Unit
) {
    // NavHost를 만들기 전에는 저장된 백스택 내용을 볼 수 없어 화면 종류를 따로 저장해 둔다
    var isSignedInScreen by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // 이동한 뒤에 버리면 이전 화면이 먼저 만들어져 잠깐 보이거나 필요 없는 조회를 시작할 수 있으므로 NavHost보다 앞에서 처리한다
    remember(navController) {
        shouldDiscardBackStack(isSignedInScreen).also { if (it) navController.discardRestoredBackStack() }
    }
    val currentEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(currentEntry) {
        currentEntry?.let { isSignedInScreen = !it.destination.hasRoute<Routes.SignIn>() }
    }

    NavHost(navController = navController,
        startDestination = startDestination,
        // 빼지 말 것: 전환이 막 끝나는 순간 다른 화면으로 이동하면 NavHost가 이전 화면을 먼저 비우고 크기 변화 효과를 붙여,
        // 새 화면이 왼쪽 위부터 펼쳐진다. 크기를 항상 전체로 고정하면 화면이 비어도 크기가 변하지 않는다 (#879)
        modifier = Modifier.fillMaxSize(),
        // 뒤로가기 제스처(Predictive Back)는 끈 거리만큼 pop 전환을 진행시키므로,
        // 왼쪽 가장자리 제스처 방향(왼쪽 → 오른쪽)과 같은 가로 slide로 통일해 버튼·하단바·제스처 복귀가 같은 전환으로 보이게 한다 (#389)
        // - 이동: 새 화면이 오른쪽에서 들어오고 이전 화면은 왼쪽으로 나감
        // - 복귀: 반대 방향. popBackStack, 뒤로가기 제스처, popUpTo + launchSingleTop으로 이미 있는 화면으로 돌아가는 이동 (하단바 홈 탭은 아래 예외로 페이드)
        //   (popUpTo 뒤에 다른 화면으로 navigate하면 이동 전환이 된다. 예: 공부 화면의 popUpTo(0) 후 홈 이동)
        // - 한계: NavHost는 제스처를 시작한 가장자리를 전환에 넘기지 않아, 오른쪽 가장자리 제스처에서도 화면이 오른쪽으로 밀린다 (손가락과 반대 방향)
        // - 예외: 출발·도착이 모두 탭 화면이면 짧은 페이드 (#674)
        //   하단바 탭 이동은 popUpTo(HomeMain) 후 navigate라 홈 탭만 복귀 방향이 돼 슬라이드 방향이 탭 순서와 맞지 않는다.
        //   탭 화면에서 뒤로가기로 홈에 돌아가는 것도 탭 ↔ 탭이라 페이드. 상세 화면이 끼면 출발·도착 중 하나가 탭이 아니라 슬라이드 그대로
        enterTransition = {
            if (isBetweenBottomTabs()) fadeIn(tween(TAB_FADE_DURATION_MS))
            else slideIntoContainer(SlideDirection.Start, tween(NAV_TRANSITION_DURATION_MS))
        },
        exitTransition = {
            if (isBetweenBottomTabs()) fadeOut(tween(TAB_FADE_DURATION_MS))
            else slideOutOfContainer(SlideDirection.Start, tween(NAV_TRANSITION_DURATION_MS))
        },
        popEnterTransition = {
            if (isBetweenBottomTabs()) fadeIn(tween(TAB_FADE_DURATION_MS))
            else slideIntoContainer(SlideDirection.End, tween(NAV_TRANSITION_DURATION_MS))
        },
        popExitTransition = {
            if (isBetweenBottomTabs()) fadeOut(tween(TAB_FADE_DURATION_MS))
            else slideOutOfContainer(SlideDirection.End, tween(NAV_TRANSITION_DURATION_MS))
        },
        builder = builder
    )
}
