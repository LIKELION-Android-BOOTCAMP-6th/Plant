package com.a32b.plant.presentation.studyPlanDetail.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.pot.CompleteStudyPlanUseCase
import com.a32b.plant.domain.usecase.pot.DeleteEntirePotUseCase
import com.a32b.plant.domain.usecase.pot.GetPotDetailUseCase
import com.a32b.plant.domain.usecase.pot.RestoreCompletedPotUseCase
import com.a32b.plant.domain.usecase.pot.UpdatePotNameUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studyLog.DeleteStudyLogUseCase
import com.a32b.plant.domain.usecase.studyLog.GetStudyLogsUseCase
import com.a32b.plant.fake.FakeDeviceClock
import com.a32b.plant.fake.FakePotRepository
import com.a32b.plant.fake.FakeStudyLogRepository
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.createStudySessionController
import com.a32b.plant.presentation.studying.session.StudySessionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/** 공부 중인 화분은 완료·삭제할 수 없고, 다른 화분은 전처럼 되는지 확인한다 — 완료·삭제하면 공부한 시간을 저장할 수 없다 (#883) */
@OptIn(ExperimentalCoroutinesApi::class)
class StudyPlanDetailViewModelOngoingPotTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val clock = FakeDeviceClock()
    private val users = FakeUserRepository(User.create().copy(uid = "uid-1"))
    private val pots = FakePotRepository().apply {
        userPotResult = Result.Success(null)
        completeStudyPlanResult = Result.Success(SaveResult.Saved)
        deleteEntirePotResult = Result.Success(SaveResult.Saved)
    }
    private val studying = FakeStudyingRepository().apply { readLocalSessionResult = Result.Success(null) }
    private val toasts = mutableListOf<StudyPlanDetailEvent>()
    private var closedCalls = 0

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.controller() =
        createStudySessionController(repository = studying, users = users, clock = clock, scope = backgroundScope)

    private fun pot1Session(time: Long = 0L) = StudyingSession(
        userId = "uid-1", tag = "토익", title = "영어", potId = "pot-1", time = time, log = emptyList(),
        startedAt = clock.wallClockMs(), isPaused = true, status = StudyingSessionStatus.STUDYING,
        sessionId = "session-1", completed = emptyList(), tagId = "tag-1", level = "1", potType = PotType.DEFAULT_ID
    )

    private fun StudySessionController.openPot1() = open(pot1Session())

    private fun TestScope.viewModel(controller: StudySessionController, potId: String): StudyPlanDetailViewModel {
        val ensureUser = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val logs = FakeStudyLogRepository()
        val viewModel = StudyPlanDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("potId" to potId)),
            getPotDetailUseCase = GetPotDetailUseCase(pots),
            getStudyLogsUseCase = GetStudyLogsUseCase(logs),
            updatePotNameUseCase = UpdatePotNameUseCase(pots, ensureUser),
            deleteStudyLogUseCase = DeleteStudyLogUseCase(logs, ensureUser),
            deleteEntirePotUseCase = DeleteEntirePotUseCase(pots, ensureUser),
            completeStudyPlanUseCase = CompleteStudyPlanUseCase(pots, ensureUser),
            restoreCompletedPotUseCase = RestoreCompletedPotUseCase(pots, ensureUser),
            ensureCurrentUserUseCase = ensureUser,
            studySessionController = controller
        )
        backgroundScope.launch { viewModel.event.collect { toasts += it } }
        return viewModel
    }

    @Test
    fun 공부_중인_화분은_완료_삭제_창을_열지_않고_안내한다() = runTest(dispatcher) {
        val viewModel = viewModel(controller().apply { openPot1() }, "pot-1")

        viewModel.setCompleteDialogShown(true)
        viewModel.setPotDeleteDialogShown(true)

        assertFalse(viewModel.isCompleteDialogShown.value)
        assertFalse(viewModel.isPotDeleteDialogShown.value)
        assertEquals(2, toasts.size)
    }

    @Test
    fun 창을_연_뒤_공부가_시작됐으면_확정해도_보내지_않고_창을_닫는다() = runTest(dispatcher) {
        val controller = controller()
        val viewModel = viewModel(controller, "pot-1")
        viewModel.setCompleteDialogShown(true)
        viewModel.setPotDeleteDialogShown(true)
        controller.openPot1()

        viewModel.completeStudyPlan { closedCalls++ }
        viewModel.confirmDeleteEntirePot { closedCalls++ }

        assertTrue(pots.completedPots.isEmpty())
        assertTrue(pots.deletedPots.isEmpty())
        assertEquals("화면을 닫지 않음", 0, closedCalls)
        assertFalse(viewModel.isCompleteDialogShown.value)
        assertFalse(viewModel.isPotDeleteDialogShown.value)
        assertEquals(2, toasts.size)
    }

    // 앱 프로세스가 정리된 뒤 화분 상세가 바로 복원됐거나, 공부 중 탈퇴에 실패한 경우 — 메모리에는 세션이 없다
    @Test
    fun 끝내지_않은_학습이_백업에만_있어도_확정하면_보내지_않고_안내한다() = runTest(dispatcher) {
        studying.readLocalSessionResult = Result.Success(pot1Session(time = 60_000L))
        val viewModel = viewModel(controller(), "pot-1")

        viewModel.completeStudyPlan { closedCalls++ }
        viewModel.confirmDeleteEntirePot { closedCalls++ }

        assertTrue(pots.completedPots.isEmpty())
        assertTrue(pots.deletedPots.isEmpty())
        assertEquals("화면을 닫지 않음", 0, closedCalls)
        assertEquals(2, toasts.size)
        assertFalse("다시 누를 수 있음", viewModel.isWriting.value)
    }

    @Test
    fun 백업이_다른_화분의_학습이면_완료_삭제할_수_있다() = runTest(dispatcher) {
        studying.readLocalSessionResult = Result.Success(pot1Session(time = 60_000L))
        val viewModel = viewModel(controller(), "pot-2")

        viewModel.completeStudyPlan { closedCalls++ }
        viewModel.confirmDeleteEntirePot { closedCalls++ }

        assertEquals(listOf("uid-1" to "pot-2"), pots.completedPots)
        assertEquals(listOf("uid-1" to "pot-2"), pots.deletedPots)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun 다른_화분은_공부_중에도_완료_삭제할_수_있다() = runTest(dispatcher) {
        val viewModel = viewModel(controller().apply { openPot1() }, "pot-2")
        viewModel.setCompleteDialogShown(true)
        assertTrue(viewModel.isCompleteDialogShown.value)

        viewModel.completeStudyPlan { closedCalls++ }
        viewModel.confirmDeleteEntirePot { closedCalls++ }

        assertEquals(listOf("uid-1" to "pot-2"), pots.completedPots)
        assertEquals(listOf("uid-1" to "pot-2"), pots.deletedPots)
        assertEquals(2, closedCalls)
        assertTrue(toasts.isEmpty())
    }
}
