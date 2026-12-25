package com.a32b.plant.presentation.home.viewmodel

import com.a32b.plant.core.util.ServerDateTracker
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.ItemRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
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
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.createStudySessionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 대표 화분 전환 및 저장 1초 지연 단위 테스트 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelPotSwitchTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val potA = Pot.EMPTY.copy(id = "pot-a", name = "화분 A", potLevel = 1)
    private val potB = Pot.EMPTY.copy(id = "pot-b", name = "화분 B", potLevel = 2)
    private val potC = Pot.EMPTY.copy(id = "pot-c", name = "화분 C", potLevel = 3)

    private class Env(
        val viewModel: HomeViewModel,
        val users: FakeUserRepository,
        val pots: MutableStateFlow<List<Pot>>,
        val potRepo: FakePotRepository,
        val events: MutableList<HomeEvent>
    )

    private fun TestScope.createEnv(
        initialUser: User? = User.create().copy(uid = "uid-1", lastSelectedPotId = "pot-a"),
        pots: List<Pot> = listOf(potA, potB, potC),
        potsFailure: Result.Failure? = null
    ): Env {
        val potList = MutableStateFlow(pots)
        val potRepo = FakePotRepository(
            cachedPot = pots.firstOrNull(),
            pots = potList,
            todayStudyLogsResult = Result.Success(emptyList())
        ).apply { this.potsFailure = potsFailure }
        val userRepo = FakeUserRepository(initialUser)
        val studyingRepo = FakeStudyingRepository(unseenStudyRewards = flowOf(emptyList()))
        val ensureUser = EnsureCurrentUserUseCase(userRepo, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val viewModel = HomeViewModel(
            getActivePotUseCase = GetActivePotUseCase(),
            getPotListUseCase = GetPotListUseCase(potRepo),
            userRepository = userRepo,
            ensureCurrentUserUseCase = ensureUser,
            getTodayTotalStudyTimeUseCase = GetTodayTotalStudyTimeUseCase(potRepo),
            studyingRepository = studyingRepo,
            getRecoverySessionUseCase = GetRecoverySessionUseCase(studyingRepo, ensureUser),
            recoverStudySessionUseCase = RecoverStudySessionUseCase(
                FinishStudyingUseCase(studyingRepo, ensureUser),
                studyingRepo
            ),
            openBonusBoxUseCase = OpenBonusBoxUseCase(object : ItemRepository {
                override suspend fun openBonusBoxes(boxCount: Int, requestId: String) = error("Unused")
            }, ensureUser),
            checkLevelUpConditionUseCase = CheckLevelUpConditionUseCase(),
            levelUpPotUseCase = LevelUpPotUseCase(potRepo, ensureUser),
            studySessionController = createStudySessionController(scope = backgroundScope),
            networkMonitor = object : NetworkMonitor {
                override fun isOnline() = true
                override fun observeIsOnline() = flowOf(true)
            },
            serverDateTracker = ServerDateTracker(FakeDeviceClock()),
            appCheckTokenPrefetcher = {},
            deviceClock = FakeDeviceClock()
        )
        val events = mutableListOf<HomeEvent>()
        backgroundScope.launch(dispatcher) { viewModel.events.collect { events += it } }
        return Env(viewModel, userRepo, potList, potRepo, events)
    }

    @Test
    fun 화분_목록을_받지_못하면_화분_없음과_구분하고_다시_시도하면_대표_화분을_보여_준다() = runTest(dispatcher) {
        val env = createEnv(potsFailure = Result.Failure(AppError.Permission()))
        assertTrue(env.viewModel.isPotLoadFailed.value)
        assertFalse(env.viewModel.isLoading.value)

        env.viewModel.retryLoadPots()
        runCurrent()
        assertTrue(env.viewModel.isPotLoadFailed.value)
        assertFalse(env.viewModel.isLoading.value)

        env.potRepo.potsFailure = null
        env.viewModel.retryLoadPots()
        runCurrent()

        assertFalse(env.viewModel.isPotLoadFailed.value)
        assertFalse(env.viewModel.isLoading.value)
        assertEquals("pot-a", env.viewModel.displayPot.value.id)
        assertTrue(env.events.isEmpty())
    }

    @Test
    fun 화분이_정말_없으면_실패가_아니다() = runTest(dispatcher) {
        val env = createEnv(pots = emptyList())

        assertFalse(env.viewModel.isPotLoadFailed.value)
        assertEquals(Pot.EMPTY, env.viewModel.displayPot.value)
    }

    @Test
    fun B로_넘긴_뒤_1초_전에는_저장되지_않는다() = runTest(dispatcher) {
        val env = createEnv()
        assertEquals("pot-a", env.viewModel.displayPot.value.id)

        env.viewModel.confirmPotChange(potB)
        advanceTimeBy(999L)
        runCurrent()

        assertTrue(env.users.savedLastPotIds.isEmpty())
    }

    @Test
    fun A_표시_중_B를_거쳐_1초_안에_A로_돌아오면_1초_뒤_A만_저장된다() = runTest(dispatcher) {
        val env = createEnv()
        assertEquals("pot-a", env.viewModel.displayPot.value.id)

        env.viewModel.confirmPotChange(potB)
        advanceTimeBy(400L)
        runCurrent()

        env.viewModel.confirmPotChange(potA)
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(listOf("pot-a"), env.users.savedLastPotIds)
    }

    @Test
    fun A에서_B로_1초_경과_후_C로_1초_경과하면_B와_C가_순서대로_저장된다() = runTest(dispatcher) {
        val env = createEnv()
        assertEquals("pot-a", env.viewModel.displayPot.value.id)

        env.viewModel.confirmPotChange(potB)
        advanceTimeBy(1_000L)
        runCurrent()

        env.viewModel.confirmPotChange(potC)
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(listOf("pot-b", "pot-c"), env.users.savedLastPotIds)
    }

    @Test
    fun 저장이_거부돼도_화면_선택을_유지하고_같은_화분을_다시_고르면_다시_저장한다() = runTest(dispatcher) {
        val env = createEnv()
        env.users.updateLastSelectedPotResult = Result.Failure(AppError.Custom("거부"))

        env.viewModel.confirmPotChange(potB)
        advanceTimeBy(1_000L)
        runCurrent()
        // 화분 목록이 다시 와도 저장된 값(pot-a)으로 돌아가지 않는다 (#582)
        env.pots.value = listOf(potA, potB.copy(name = "화분 B2"), potC)
        runCurrent()

        assertEquals("pot-b", env.viewModel.displayPot.value.id)
        assertEquals("화분 B2", env.viewModel.displayPot.value.name)
        assertTrue(env.events.isEmpty())

        env.viewModel.confirmPotChange(potB)
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(listOf("pot-b", "pot-b"), env.users.savedLastPotIds)
    }
}
