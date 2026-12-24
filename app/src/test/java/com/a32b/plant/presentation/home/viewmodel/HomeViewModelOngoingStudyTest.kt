package com.a32b.plant.presentation.home.viewmodel

import com.a32b.plant.core.util.ServerDateTracker
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.ItemRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.item.OpenBonusBoxUseCase
import com.a32b.plant.domain.usecase.pot.CheckLevelUpConditionUseCase
import com.a32b.plant.domain.usecase.pot.GetActivePotUseCase
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.pot.GetTodayTotalStudyTimeUseCase
import com.a32b.plant.domain.usecase.pot.LevelUpPotUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studying.FinishStudyingUseCase
import com.a32b.plant.domain.usecase.studying.GetRecoverySessionUseCase
import com.a32b.plant.domain.usecase.studying.RecoverStudySessionUseCase
import com.a32b.plant.fake.FakeDeviceClock
import com.a32b.plant.fake.FakePotRepository
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeStudyingTimerLauncher
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.createStudySessionController
import com.a32b.plant.presentation.studying.session.StudySessionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 학습이 진행 중일 때 홈이 타이머를 끄지 않고, 복구 창 대신 돌아갈 학습을 보여주는지 확인한다 (#883) */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelOngoingStudyTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val clock = FakeDeviceClock()
    private val timer = FakeStudyingTimerLauncher()
    private val studying = FakeStudyingRepository(unseenStudyRewards = flowOf(emptyList()))
    private val session = StudyingSession(
        userId = "uid-1", tag = "토익", title = "영어", potId = "pot-1", time = 60_000L, log = null,
        startedAt = clock.wallClockMs() - 60_000L, isPaused = true, status = StudyingSessionStatus.STUDYING,
        sessionId = "session-1", completed = emptyList(), tagId = "tag-1", level = "Lv.1", potType = PotType.DEFAULT_ID
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        studying.readLocalSessionResult = Result.Success(session)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.create(): Pair<HomeViewModel, StudySessionController> {
        val users = FakeUserRepository(User.create().copy(uid = "uid-1"))
        val pots = FakePotRepository(
            pots = MutableStateFlow(emptyList()),
            todayStudyLogsResult = Result.Success(emptyList())
        )
        val ensureUser = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val controller = createStudySessionController(studying, users, timer = timer, clock = clock, scope = backgroundScope)
        val viewModel = HomeViewModel(
            getActivePotUseCase = GetActivePotUseCase(),
            getPotListUseCase = GetPotListUseCase(pots),
            userRepository = users,
            ensureCurrentUserUseCase = ensureUser,
            getTodayTotalStudyTimeUseCase = GetTodayTotalStudyTimeUseCase(pots),
            studyingRepository = studying,
            getRecoverySessionUseCase = GetRecoverySessionUseCase(studying, ensureUser),
            recoverStudySessionUseCase = RecoverStudySessionUseCase(FinishStudyingUseCase(studying, ensureUser), studying),
            openBonusBoxUseCase = OpenBonusBoxUseCase(object : ItemRepository {
                override suspend fun openBonusBoxes(boxCount: Int, requestId: String) = error("Unused")
            }, ensureUser),
            checkLevelUpConditionUseCase = CheckLevelUpConditionUseCase(),
            levelUpPotUseCase = LevelUpPotUseCase(pots, ensureUser),
            studySessionController = controller,
            networkMonitor = object : NetworkMonitor {
                override fun isOnline() = true
                override fun observeIsOnline() = flowOf(true)
            },
            serverDateTracker = ServerDateTracker(clock),
            appCheckTokenPrefetcher = {},
            deviceClock = clock
        )
        return viewModel to controller
    }

    @Test
    fun 타이머가_도는_중이면_끄지_않고_복구_창_대신_진행_중인_학습을_보여준다() = runTest(dispatcher) {
        val (viewModel, controller) = create()
        controller.open(session)
        controller.start()

        viewModel.onHomeResumed()

        assertTrue(controller.isRunning)
        assertNull(viewModel.recoverySession.value)
        assertEquals(OngoingStudyUiState("영어", "00:01:00", isPaused = false), viewModel.ongoingStudy.value)
    }

    @Test
    fun 홈에_있는_동안_알림에서_일시정지해도_진행_중인_학습으로_남는다() = runTest(dispatcher) {
        val (viewModel, controller) = create()
        controller.open(session)
        controller.start()

        controller.pause()
        viewModel.onHomeResumed()

        assertEquals(true, viewModel.ongoingStudy.value?.isPaused)
        assertNull(viewModel.recoverySession.value)
    }

    @Test
    fun 일시정지한_채_앱을_다시_켜면_복구_창을_띄우고_알림에서_재개하면_닫는다() = runTest(dispatcher) {
        val (viewModel, controller) = create()
        controller.open(session)

        viewModel.onHomeResumed()
        assertNotNull(viewModel.recoverySession.value)
        assertNull(viewModel.ongoingStudy.value)

        controller.resumeFromNotification()
        assertNull(viewModel.recoverySession.value)
        assertNotNull(viewModel.ongoingStudy.value)
    }

    @Test
    fun 알림을_눌러_학습_화면으로_가는_중에는_복구_창을_띄우지_않는다() = runTest(dispatcher) {
        val (viewModel, controller) = create()
        controller.requestOpen()
        viewModel.onHomeResumed()
        assertNull(viewModel.recoverySession.value)

        // 갈 세션이 없어 요청을 내리고 다시 부르면 미뤄 둔 확인을 한다
        controller.onOpenRequestHandled()
        viewModel.onHomeResumed()
        assertNotNull(viewModel.recoverySession.value)
    }

    @Test
    fun 복구_창에서_폐기하면_일시정지_알림도_지운다() = runTest(dispatcher) {
        val (viewModel, controller) = create()
        controller.open(session)
        controller.start()
        controller.close()
        timer.pausedTimeMs = 60_000L
        viewModel.onHomeResumed()

        viewModel.discardSession()

        assertNull(viewModel.recoverySession.value)
        assertNull(timer.pausedTimeMs)
    }
}
