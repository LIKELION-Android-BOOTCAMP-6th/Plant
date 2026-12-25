package com.a32b.plant.presentation.studying.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.StudyingUsersSnapshot
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studying.ClaimDailyNotificationGuideUseCase
import com.a32b.plant.domain.usecase.studying.FinishStudyingUseCase
import com.a32b.plant.domain.usecase.studying.GetRecoverySessionUseCase
import com.a32b.plant.domain.usecase.studying.GetStudyingGoalDraftUseCase
import com.a32b.plant.domain.usecase.studying.GetStudyingUsersUseCase
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUserCountUseCase
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase
import com.a32b.plant.domain.usecase.studying.SaveStudyingGoalDraftUseCase
import com.a32b.plant.fake.FakeDeviceClock
import com.a32b.plant.fake.FakePotRepository
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.createStudySessionController
import com.a32b.plant.presentation.core.type.StudyingGoalCheckMode
import com.a32b.plant.presentation.studying.session.StudySessionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 학습 화면이 공통 관리자의 상태 변화를 화면 상태에 맞게 반영하는지 확인한다 (#883)
 * Main은 실제 앱(Main.immediate)처럼 상태가 바뀔 때마다 바로 수집하도록 UnconfinedTestDispatcher를 쓴다.
 * StandardTestDispatcher는 이어진 상태 변화가 하나로 합쳐져 중간 상태에서 생기는 문제를 놓친다
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StudyingViewModelSessionTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val clock = FakeDeviceClock()
    private val users = FakeUserRepository(User.create().copy(uid = "uid-1"))
    private val repo = FakeStudyingRepository(studyingUsers = flowOf(emptyList())).apply {
        repeat(5) { countResults.add(Result.Success(0L)) }
    }
    private lateinit var controller: StudySessionController
    private lateinit var viewModel: StudyingViewModel

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** 공부 중인 화면에서 [block]을 실행한다. 공부 중 목록 갱신이 끝없이 도므로 마지막에 화면을 정리한다 */
    private fun studying(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        val session = StudyingSession(
            userId = "uid-1", tag = "토익", title = "영어", potId = "pot-1", time = 60_000L, log = listOf("단어"),
            startedAt = clock.wallClockMs() - 60_000L, isPaused = true, status = StudyingSessionStatus.STUDYING,
            sessionId = "session-1", completed = listOf(false), tagId = "tag-1", level = "1", potType = PotType.DEFAULT_ID
        )
        repo.readLocalSessionResult = Result.Success(session)
        controller = createStudySessionController(repository = repo, users = users, clock = clock, scope = backgroundScope)
        controller.open(session)
        controller.start()
        val ensureUser = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        viewModel = StudyingViewModel(
            repository = repo,
            studySessionController = controller,
            finishStudyingUseCase = FinishStudyingUseCase(repo, ensureUser),
            getRecoverySessionUseCase = GetRecoverySessionUseCase(repo, ensureUser),
            userRepository = users,
            potRepository = FakePotRepository(),
            ensureCurrentUserUseCase = ensureUser,
            saveStudyingGoalDraftUseCase = SaveStudyingGoalDraftUseCase(repo, ensureUser),
            getStudyingGoalDraftUseCase = GetStudyingGoalDraftUseCase(repo, ensureUser),
            observeStudyingUsersUseCase = ObserveStudyingUsersUseCase(repo),
            observeStudyingUserCountUseCase = ObserveStudyingUserCountUseCase(repo),
            getStudyingUsersUseCase = GetStudyingUsersUseCase(repo),
            claimDailyNotificationGuideUseCase = ClaimDailyNotificationGuideUseCase(repo),
            savedStateHandle = SavedStateHandle(
                mapOf("potId" to "pot-1", "tagId" to "tag-1", "tagName" to "토익", "title" to "영어", "level" to "1")
            )
        )
        try {
            // 마지막 tick 뒤에 시간이 더 흘러, 일시정지할 때 시간 반영이 먼저 전달되는 상태로 만든다
            clock.advance(5_000L)
            controller.tick()
            clock.advance(100L)
            assertTrue(viewModel.uiState.value.isStudying)
            block()
        } finally {
            // 취소만 하면 다른 스레드에서 돌던 코루틴이 Main을 되돌린 뒤에 끝날 수 있고, 그때 Main을 찾다 난 예외가
            // 뒤이어 도는 테스트의 실패로 잡힐 수 있다 → 모두 끝날 때까지 기다린다
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
        }
    }

    /** 확인 창이 열린 사이 알림에서 재개했다가 다시 일시정지 */
    private suspend fun resumeAndPauseFromNotification() {
        controller.resumeFromNotification()
        clock.advance(3_000L)
        controller.tick()
        clock.advance(100L)
        controller.pause()
    }

    @Test
    fun 종료_확인_창을_열면_멈추고_취소하면_다시_돈다() = studying {
        viewModel.onChangeGoalCheckMode(StudyingGoalCheckMode.FINISH)
        assertFalse(controller.isRunning)

        viewModel.onChangeGoalCheckMode(null)

        assertTrue(controller.isRunning)
        assertTrue(viewModel.uiState.value.isStudying)
    }

    @Test
    fun 종료_확인_창에서_목표를_고치고_취소해도_다시_돈다() = studying {
        viewModel.onChangeGoalCheckMode(StudyingGoalCheckMode.FINISH)
        viewModel.onStartEditing(0)
        viewModel.onGoalInputDialogChange(false)

        viewModel.onChangeGoalCheckMode(null)

        assertTrue(controller.isRunning)
    }

    @Test
    fun 종료_확인_창이_열린_사이_알림에서_재개하고_멈췄으면_취소해도_멈춰_있다() = studying {
        viewModel.onChangeGoalCheckMode(StudyingGoalCheckMode.FINISH)
        resumeAndPauseFromNotification()

        viewModel.onChangeGoalCheckMode(null)

        assertFalse(controller.isRunning)
    }

    @Test
    fun 목표를_고치는_사이_알림에서_재개하고_멈췄으면_취소해도_멈춰_있다() = studying {
        viewModel.onChangeGoalCheckMode(StudyingGoalCheckMode.FINISH)
        viewModel.onStartEditing(0)
        resumeAndPauseFromNotification()
        viewModel.onGoalInputDialogChange(false)

        viewModel.onChangeGoalCheckMode(null)

        assertFalse(controller.isRunning)
    }

    @Test
    fun 다른_화면에서_이미_끝낸_세션이면_종료를_눌렀을_때_홈으로_보낸다() = studying {
        assertEquals(listOf<StudyingEvent>(StudyingEvent.NavigateToHome), eventsOfFinishAfter { controller.close() })
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun 로그아웃으로_세션이_정리됐으면_화면_이동은_MainActivity에_맡긴다() = studying {
        assertEquals(emptyList<StudyingEvent>(), eventsOfFinishAfter { users.endUserSession() })
    }

    // --- 함께 공부 중인 사람이 없을 때 안내 (#1028) ---

    private fun studyingUser(uid: String) = StudyingUser(uid, "닉네임-$uid", "0", "자격증", 60_000L, System.currentTimeMillis())

    /** 목록 수집은 Dispatchers.IO에서 돌아 실제 시간으로 기다린다 */
    private suspend fun awaitState(condition: (StudyingUiState) -> Boolean): StudyingUiState =
        withContext(Dispatchers.Default) { withTimeout(5_000L) { viewModel.uiState.first(condition) } }

    private fun studyingWith(
        snapshots: MutableSharedFlow<StudyingUsersSnapshot>,
        block: suspend TestScope.() -> Unit
    ) {
        repo.studyingUsersSnapshots = snapshots
        studying(block)
    }

    private fun snapshots() = MutableSharedFlow<StudyingUsersSnapshot>(replay = 1)

    @Test
    fun 목록을_받기_전에는_혼자라고_안내하지_않는다() = studyingWith(snapshots()) {
        assertFalse(viewModel.uiState.value.isStudyingAlone)
    }

    @Test
    fun 서버에서_확인한_목록에_나뿐이거나_비어_있으면_혼자라고_안내한다() {
        val source = snapshots()
        studyingWith(source) {
            source.emit(StudyingUsersSnapshot(listOf(studyingUser("uid-1")), isFromServer = true))
            assertTrue(awaitState { it.studyingUsers.size == 1 }.isStudyingAlone)

            source.emit(StudyingUsersSnapshot(emptyList(), isFromServer = true))
            assertTrue(awaitState { it.studyingUsers.isEmpty() }.isStudyingAlone)
        }
    }

    @Test
    fun 서버에서_확인하지_못한_목록이면_비어_있어도_혼자라고_안내하지_않는다() {
        val source = snapshots()
        studyingWith(source) {
            source.emit(StudyingUsersSnapshot(listOf(studyingUser("uid-1")), isFromServer = false))
            assertFalse(awaitState { it.studyingUsers.size == 1 }.isStudyingAlone)

            source.emit(StudyingUsersSnapshot(emptyList(), isFromServer = false))
            assertFalse(awaitState { it.studyingUsers.isEmpty() }.isStudyingAlone)

            // 연결되어 같은 빈 목록을 서버에서 확인하면 안내한다
            source.emit(StudyingUsersSnapshot(emptyList(), isFromServer = true))
            awaitState { it.isStudyingAlone }
        }
    }

    @Test
    fun 다른_사람이_들어오면_안내를_내리고_모두_나가면_다시_안내한다() {
        val source = snapshots()
        studyingWith(source) {
            source.emit(StudyingUsersSnapshot(listOf(studyingUser("uid-1")), isFromServer = true))
            awaitState { it.isStudyingAlone }

            source.emit(StudyingUsersSnapshot(listOf(studyingUser("uid-1"), studyingUser("uid-2")), isFromServer = true))
            assertFalse(awaitState { it.hasOtherStudyingUsers }.isStudyingAlone)

            source.emit(StudyingUsersSnapshot(listOf(studyingUser("uid-1")), isFromServer = true))
            assertFalse(awaitState { it.isStudyingAlone }.hasOtherStudyingUsers)
        }
    }

    private fun TestScope.eventsOfFinishAfter(closeSession: () -> Unit): List<StudyingEvent> {
        val events = mutableListOf<StudyingEvent>()
        backgroundScope.launch { viewModel.event.collect { events += it } }
        closeSession()
        viewModel.onIsStudyFinishChange()
        return events
    }
}
