package com.a32b.plant.presentation.splash

import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.di.CurrentUser
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.UserSnapshot
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.appversion.CheckAppVersionUseCase
import com.a32b.plant.domain.usecase.auth.CheckAutoLoginUseCase
import com.a32b.plant.domain.usecase.auth.SignOutUseCase
import com.a32b.plant.domain.usecase.mypage.ObserveDarkModeUseCase
import com.a32b.plant.fake.FakeAppConfigRepository
import com.a32b.plant.fake.FakeAuthRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 자동 로그인 결과에 따라 저장된 백스택을 버릴지와 세션 만료 안내가 한 번만 나가는지 확인한다 (#626) */
@OptIn(ExperimentalCoroutinesApi::class)
class SplashViewModelBackStackTest {
    private val auth = FakeAuthRepository()
    // 기본값(emptyFlow)은 바로 끝나 다크모드 재구독이 가상 시간에서 끝없이 반복되므로, 실제처럼 끝나지 않는 구독으로 둔다
    private val users = FakeUserRepository(darkModeFlow = flow { emit(false); awaitCancellation() })

    private val savedUser = User.create().copy(uid = "uid-1", isFirstLogin = false)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        CurrentUser.clear()
        auth.uid = "uid-1"
        auth.uidAtLaunch = "uid-1"
    }

    @After
    fun tearDown() {
        CurrentUser.clear()
        Dispatchers.resetMain()
    }

    private fun createViewModel() = SplashViewModel(
        CheckAutoLoginUseCase(auth, users, SignOutUseCase(auth, users)),
        ObserveDarkModeUseCase(users),
        CheckAppVersionUseCase(FakeAppConfigRepository())
    )

    private fun TestScope.collectReasons(viewModel: SplashViewModel): List<SessionExpiredReason> {
        val reasons = mutableListOf<SessionExpiredReason>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.event.collect { reasons += (it as SplashEvent.ShowSessionExpired).reason }
        }
        return reasons
    }

    private fun lookupReturns(user: User?, isFromServer: Boolean) {
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(user, isFromServer)) }
    }

    @Test
    fun loggedInKeepsBackStack() = runTest {
        lookupReturns(savedUser, isFromServer = true)
        val viewModel = createViewModel()
        val reasons = collectReasons(viewModel)

        assertFalse(viewModel.onNavHostStarting(wasSignedInScreen = true))
        assertEquals(Routes.HomeMain, viewModel.destination.value)
        assertTrue(reasons.isEmpty())
    }

    // 오프라인이면 캐시로 로그인이 유지된다
    @Test
    fun offlineLoginWithCacheKeepsBackStack() = runTest {
        lookupReturns(savedUser, isFromServer = false)
        val viewModel = createViewModel()
        val reasons = collectReasons(viewModel)

        assertFalse(viewModel.onNavHostStarting(wasSignedInScreen = true))
        assertTrue(reasons.isEmpty())
    }

    @Test
    fun duplicateLoginDiscardsBackStackAndNotifiesOnce() = runTest {
        users.expiredSessionReason = SessionExpiredReason.DUPLICATE_LOGIN
        val viewModel = createViewModel()
        val reasons = collectReasons(viewModel)

        assertTrue(viewModel.onNavHostStarting(wasSignedInScreen = true))
        assertEquals(Routes.SignIn, viewModel.destination.value)
        assertEquals(listOf(SessionExpiredReason.DUPLICATE_LOGIN), reasons)
    }

    @Test
    fun missingUserDiscardsBackStackAndNotifiesOnce() = runTest {
        lookupReturns(null, isFromServer = true)
        val viewModel = createViewModel()
        val reasons = collectReasons(viewModel)

        assertTrue(viewModel.onNavHostStarting(wasSignedInScreen = true))
        assertEquals(listOf(SessionExpiredReason.USER_NOT_FOUND), reasons)
    }

    @Test
    fun lookupFailureDiscardsBackStackAndNotifiesOnce() = runTest {
        users.getUserPreferringServerResult = { Result.Failure(AppError.Unknown()) }
        val viewModel = createViewModel()
        val reasons = collectReasons(viewModel)

        assertTrue(viewModel.onNavHostStarting(wasSignedInScreen = true))
        assertEquals(listOf(SessionExpiredReason.USER_NOT_FOUND), reasons)
    }

    // 일반 실행이거나 로그인 화면에서 프로세스가 종료된 경우
    @Test
    fun notLoggedInWithoutSignedInScreenDoesNotNotify() = runTest {
        lookupReturns(null, isFromServer = true)
        val viewModel = createViewModel()
        val reasons = collectReasons(viewModel)

        assertFalse(viewModel.onNavHostStarting(wasSignedInScreen = false))
        assertTrue(reasons.isEmpty())
    }

    // 로그인 화면에서 시작해 로그인한 뒤 화면이 다시 만들어지는 경우 (destination은 SignIn 그대로)
    @Test
    fun recreationAfterSignInKeepsBackStack() = runTest {
        lookupReturns(null, isFromServer = true)
        val viewModel = createViewModel()
        val reasons = collectReasons(viewModel)
        viewModel.onNavHostStarting(wasSignedInScreen = false)

        assertFalse(viewModel.onNavHostStarting(wasSignedInScreen = true))
        assertEquals(Routes.SignIn, viewModel.destination.value)
        assertTrue(reasons.isEmpty())
    }
}
