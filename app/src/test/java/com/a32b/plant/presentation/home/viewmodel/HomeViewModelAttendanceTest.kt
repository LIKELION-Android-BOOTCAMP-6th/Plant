package com.a32b.plant.presentation.home.viewmodel

import com.a32b.plant.core.util.KST_ZONE_ID
import com.a32b.plant.core.util.ServerDateTracker
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.AttendanceDecision
import com.a32b.plant.domain.model.AttendanceReward
import com.a32b.plant.domain.model.DailyCheckThisMonth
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** 기기 날짜가 틀려도 서버 결과대로 출석판을 표시하는지 확인한다 (#882). 서버가 응답하는 시각은 항상 2026-12-20 12:00 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelAttendanceTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class Env(
        val viewModel: HomeViewModel,
        val users: FakeUserRepository,
        val tracker: ServerDateTracker,
        val clock: FakeDeviceClock,
        val events: MutableList<HomeEvent>
    ) {
        val state get() = viewModel.attendanceUiState.value

        /** 서버 응답: 실제 Repository처럼 서버 시각을 먼저 저장하고 결과를 돌려준다 */
        fun serverReturns(decision: AttendanceDecision, serverTimeMs: Long? = SERVER_NOW_MS) {
            users.checkAttendanceResult = {
                serverTimeMs?.let(tracker::onServerTime)
                Result.Success(decision)
            }
        }

        /** 응답 뒤 유저 문서 구독이 서버 값을 보내 출석판이 다시 계산되는 상황 */
        fun userDocumentUpdated(count: Int, lastCheckedDate: String) =
            users.currentUser.update { it!!.copy(monthCheck = check(count, lastCheckedDate)) }
    }

    private fun TestScope.createEnv(
        deviceNow: LocalDateTime,
        monthCheck: DailyCheckThisMonth,
        isOnline: Boolean = true
    ): Env {
        val pots = FakePotRepository(
            pots = MutableStateFlow(emptyList()),
            todayStudyLogsResult = Result.Success(emptyList())
        )
        val users = FakeUserRepository(User.create().copy(uid = "uid-1", monthCheck = monthCheck))
        val studying = FakeStudyingRepository(unseenStudyRewards = flowOf(emptyList()))
            .apply { readLocalSessionResult = Result.Success(null) } // 복구할 세션 없음
        val ensureUser = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val clock = FakeDeviceClock(deviceNow)
        val tracker = ServerDateTracker(clock)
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
            studySessionController = createStudySessionController(scope = backgroundScope),
            networkMonitor = object : NetworkMonitor {
                override fun isOnline() = isOnline
                override fun observeIsOnline() = flowOf(isOnline)
            },
            serverDateTracker = tracker,
            appCheckTokenPrefetcher = {},
            deviceClock = clock
        )
        val events = mutableListOf<HomeEvent>()
        backgroundScope.launch(dispatcher) { viewModel.events.collect { events += it } }
        return Env(viewModel, users, tracker, clock, events)
    }

    private fun assertTodayDone(state: AttendanceUiState, count: Int) {
        assertEquals("오늘 출석 완료", state.buttonText)
        assertTrue(state.isAttendanceCompleted)
        assertFalse(state.isChecking)
        assertEquals(count, state.count)
    }

    @Test
    fun 기기_날짜가_미래여도_출석_후_유저_문서가_갱신되면_완료로_남는다() = runTest(dispatcher) {
        val env = createEnv(TOMORROW, check(2, "2026-12-19"))
        env.serverReturns(AttendanceDecision.Success(newCount = 3, reward = null))

        env.viewModel.checkAttendance()
        assertTodayDone(env.state, count = 3)
        env.userDocumentUpdated(3, "2026-12-20")

        assertTodayDone(env.state, count = 3)
        assertTrue(env.events.isEmpty())
    }

    @Test
    fun 이미_출석한_응답이면_버튼을_완료로_바꾸고_안내한다() = runTest(dispatcher) {
        val env = createEnv(TOMORROW, check(3, "2026-12-20"))
        assertEquals("출석하기", env.state.buttonText) // 첫 응답 전에는 기기 날짜로 판단한다
        env.serverReturns(AttendanceDecision.AlreadyChecked)

        env.viewModel.checkAttendance()

        assertTodayDone(env.state, count = 3)
        assertEquals(listOf(HomeEvent.ShowToast(ATTENDANCE_ALREADY_CHECKED_MESSAGE)), env.events)
    }

    @Test
    fun 서버가_시각을_보내지_않아도_이미_출석한_응답이면_완료로_바꾼다() = runTest(dispatcher) {
        val env = createEnv(TOMORROW, check(3, "2026-12-20"))
        env.serverReturns(AttendanceDecision.AlreadyChecked, serverTimeMs = null)

        env.viewModel.checkAttendance()

        assertTodayDone(env.state, count = 3)
    }

    @Test
    fun 기기_날짜가_과거여도_응답_뒤에는_서버_날짜로_판단한다() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.minusDays(5).atTime(12, 0), check(2, "2026-12-19"))
        env.serverReturns(AttendanceDecision.Success(newCount = 3, reward = null))

        env.viewModel.checkAttendance()
        env.userDocumentUpdated(3, "2026-12-20")

        assertTodayDone(env.state, count = 3)
    }

    @Test
    fun 기기_날짜가_다음_달이어도_응답_뒤에는_출석판이_0칸이_되지_않는다() = runTest(dispatcher) {
        val env = createEnv(NEXT_MONTH, check(9, "2026-12-19"))
        env.serverReturns(AttendanceDecision.Success(newCount = 10, reward = null))

        env.viewModel.checkAttendance()
        env.userDocumentUpdated(10, "2026-12-20")

        assertTodayDone(env.state, count = 10)
    }

    @Test
    fun 기기_날짜가_다음_달이고_이미_출석했으면_0칸이던_출석판을_저장된_횟수로_바꾼다() = runTest(dispatcher) {
        val env = createEnv(NEXT_MONTH, check(10, "2026-12-20"))
        assertEquals(0, env.state.count)
        env.serverReturns(AttendanceDecision.AlreadyChecked)

        env.viewModel.checkAttendance()

        assertTodayDone(env.state, count = 10)
    }

    @Test
    fun 유저_문서가_아직_지난달_값이면_이미_출석한_응답에도_지난달_횟수를_보여주지_않는다() = runTest(dispatcher) {
        // 첫 요청의 응답과 유저 문서 갱신을 모두 받지 못한 채 다시 누른 상황
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(15, "2026-11-30"))
        env.serverReturns(AttendanceDecision.AlreadyChecked)

        env.viewModel.checkAttendance()
        assertTodayDone(env.state, count = 0)
        env.userDocumentUpdated(1, "2026-12-20")

        assertTodayDone(env.state, count = 1)
    }

    @Test
    fun 이번_달을_다_채운_응답이면_28칸과_이번_달_출석_완료() = runTest(dispatcher) {
        val env = createEnv(NEXT_MONTH, check(28, "2026-12-19"))
        env.serverReturns(AttendanceDecision.MonthCompleted)

        env.viewModel.checkAttendance()

        assertEquals("이번 달 출석 완료", env.state.buttonText)
        assertTrue(env.state.isAttendanceCompleted)
        assertEquals(28, env.state.count)
        assertEquals(listOf(HomeEvent.ShowToast(ATTENDANCE_MONTH_COMPLETED_MESSAGE)), env.events)
    }

    @Test
    fun 날짜가_정상이고_28회를_채웠으면_요청_없이도_이번_달_출석_완료() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(28, "2026-12-19"))

        assertEquals("이번 달 출석 완료", env.state.buttonText)
        assertTrue(env.state.isAttendanceCompleted)
        assertEquals(28, env.state.count)
    }

    @Test
    fun 보상_확인을_누르면_보상_창과_출석_창이_함께_닫힌다() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(6, "2026-12-19"))
        env.serverReturns(AttendanceDecision.Success(newCount = 7, reward = AttendanceReward.Coin(100)))
        env.viewModel.openAttendanceDialog()

        env.viewModel.checkAttendance()
        assertEquals(AttendanceReward.Coin(100), env.state.reward)
        assertTrue(env.viewModel.showAttendanceDialog.value)
        env.viewModel.dismissAttendanceReward()

        assertNull(env.state.reward)
        assertFalse(env.viewModel.showAttendanceDialog.value)
        assertTodayDone(env.state, count = 7)
    }

    @Test
    fun 보상_창을_띄운_채_자정이_지나면_확인을_눌러도_새_날의_출석_창은_남는다() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(6, "2026-12-19"))
        env.serverReturns(AttendanceDecision.Success(newCount = 7, reward = AttendanceReward.Coin(100)))
        env.viewModel.openAttendanceDialog()
        env.viewModel.checkAttendance()

        env.clock.advance(12 * 3_600_000L) // 12-21 00:00
        env.userDocumentUpdated(7, "2026-12-20")
        assertEquals("출석하기", env.state.buttonText)
        env.viewModel.dismissAttendanceReward()

        assertNull(env.state.reward)
        assertTrue(env.viewModel.showAttendanceDialog.value)
    }

    @Test
    fun 보상_없는_날은_출석_창이_완료_상태로_남는다() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"))
        env.serverReturns(AttendanceDecision.Success(newCount = 3, reward = null))
        env.viewModel.openAttendanceDialog()

        env.viewModel.checkAttendance()

        assertNull(env.state.reward)
        assertTrue(env.viewModel.showAttendanceDialog.value)
        assertTodayDone(env.state, count = 3)
    }

    @Test
    fun 오프라인이면_요청하지_않고_안내만_한다() = runTest(dispatcher) {
        // checkAttendanceResult 기본값은 호출되면 예외를 던진다
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"), isOnline = false)

        env.viewModel.checkAttendance()

        assertFalse(env.state.isAttendanceCompleted)
        assertEquals(listOf(HomeEvent.ShowToast(ATTENDANCE_OFFLINE_MESSAGE)), env.events)
    }

    @Test
    fun 응답을_받지_못하면_버튼은_그대로이고_안내한다() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"))
        env.users.checkAttendanceResult = { Result.Failure(AppError.Network()) }

        env.viewModel.checkAttendance()

        assertEquals("출석하기", env.state.buttonText)
        assertFalse(env.state.isAttendanceCompleted)
        assertFalse(env.state.isChecking)
        assertEquals(listOf(HomeEvent.ShowToast(ATTENDANCE_NETWORK_ERROR_MESSAGE)), env.events)
    }

    // 출석 창이 열릴 때 보내는 준비 요청 (#1027)

    @Test
    fun `출석 창이 자동으로 열리면 준비 요청을 한 번 보내고 화면 상태는 바꾸지 않는다`() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"))
        val stateBefore = env.state

        env.viewModel.onHomeResumed()

        assertTrue(env.viewModel.showAttendanceDialog.value)
        assertEquals(1, env.users.warmUpAttendanceCount)
        assertEquals(stateBefore, env.state)
    }

    @Test
    fun `출석 창을 직접 열면 준비 요청을 보낸다`() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"))

        env.viewModel.openAttendanceDialog()

        assertEquals(1, env.users.warmUpAttendanceCount)
    }

    @Test
    fun `오늘 이미 출석했거나 이번 달을 다 채웠으면 준비 요청을 보내지 않는다`() = runTest(dispatcher) {
        listOf(check(3, "2026-12-20"), check(28, "2026-12-19")).forEach { monthCheck ->
            val env = createEnv(SERVER_TODAY.atTime(12, 0), monthCheck)

            env.viewModel.onHomeResumed()
            env.viewModel.openAttendanceDialog()

            assertEquals(0, env.users.warmUpAttendanceCount)
        }
    }

    @Test
    fun `오프라인이면 출석 창은 열리지만 준비 요청을 보내지 않는다`() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"), isOnline = false)

        env.viewModel.openAttendanceDialog()

        assertTrue(env.viewModel.showAttendanceDialog.value)
        assertEquals(0, env.users.warmUpAttendanceCount)
        assertTrue(env.events.isEmpty())
    }

    @Test
    fun `출석 창을 닫았다가 1분 안에 다시 열면 준비 요청을 다시 보내지 않는다`() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"))
        env.viewModel.openAttendanceDialog()

        env.viewModel.closeAttendanceDialog()
        env.clock.advance(ATTENDANCE_WARM_UP_INTERVAL_MS - 1)
        env.viewModel.openAttendanceDialog()
        assertEquals(1, env.users.warmUpAttendanceCount)

        env.viewModel.closeAttendanceDialog()
        env.clock.advance(1)
        env.viewModel.openAttendanceDialog()
        assertEquals(2, env.users.warmUpAttendanceCount)
    }

    @Test
    fun `준비가 끝나기 전에 출석하기를 눌러도 기다리지 않고 출석한다`() = runTest(dispatcher) {
        val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"))
        val warmUpGate = CompletableDeferred<Unit>()
        env.users.warmUpAttendanceResult = {
            warmUpGate.await()
            Result.Success(Unit)
        }
        env.serverReturns(AttendanceDecision.Success(newCount = 3, reward = null))

        env.viewModel.openAttendanceDialog()
        assertFalse(env.state.isChecking)
        env.viewModel.checkAttendance()
        assertTodayDone(env.state, count = 3)

        // 준비 응답이 나중에 와도 출석 결과는 그대로다
        warmUpGate.complete(Unit)
        assertTodayDone(env.state, count = 3)
    }

    @Test
    fun `준비 요청이 실패해도 안내하지 않고 출석할 수 있다`() = runTest(dispatcher) {
        listOf(AppError.Network(), AppError.Server(), AppError.Auth(), AppError.UnknownUser()).forEach { error ->
            val env = createEnv(SERVER_TODAY.atTime(12, 0), check(2, "2026-12-19"))
            env.users.warmUpAttendanceResult = { Result.Failure(error) }
            env.serverReturns(AttendanceDecision.Success(newCount = 3, reward = null))

            env.viewModel.openAttendanceDialog()
            assertEquals("출석하기", env.state.buttonText)
            assertTrue(env.events.isEmpty())

            env.viewModel.checkAttendance()
            assertTodayDone(env.state, count = 3)
        }
    }

    private companion object {
        val SERVER_TODAY: LocalDate = LocalDate.of(2026, 12, 20)
        val SERVER_NOW_MS = SERVER_TODAY.atTime(12, 0).atZone(KST_ZONE_ID).toInstant().toEpochMilli()
        val TOMORROW: LocalDateTime = LocalDateTime.of(2026, 12, 21, 12, 0)
        val NEXT_MONTH: LocalDateTime = LocalDateTime.of(2027, 1, 1, 12, 0)

        fun check(count: Int, lastCheckedDate: String) =
            DailyCheckThisMonth(count = count, lastCheckedAt = null, lastCheckedDate = lastCheckedDate)
    }
}
