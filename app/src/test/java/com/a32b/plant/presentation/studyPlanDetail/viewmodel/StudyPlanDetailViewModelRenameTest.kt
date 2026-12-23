package com.a32b.plant.presentation.studyPlanDetail.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.a32b.plant.core.util.NETWORK_SLOW_MESSAGE
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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

/** 화분 이름을 바꾼 결과에 맞는 안내를 한 번만 띄우는지 확인한다 (#768) */
@OptIn(ExperimentalCoroutinesApi::class)
class StudyPlanDetailViewModelRenameTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val users = FakeUserRepository(User.create().copy(uid = "uid-1"))
    private val pots = FakePotRepository().apply {
        userPotResult = Result.Success(Pot.EMPTY.copy(id = "pot-1", name = "영어"))
    }
    private val toasts = mutableListOf<String>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** 이름 변경 창을 열고 [newName]으로 바꾼 뒤 확인한다 */
    private fun rename(newName: String, check: (StudyPlanDetailViewModel) -> Unit) = runTest(dispatcher) {
        val ensureUser = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val logs = FakeStudyLogRepository()
        val viewModel = StudyPlanDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("potId" to "pot-1")),
            getPotDetailUseCase = GetPotDetailUseCase(pots),
            getStudyLogsUseCase = GetStudyLogsUseCase(logs),
            updatePotNameUseCase = UpdatePotNameUseCase(pots, ensureUser),
            deleteStudyLogUseCase = DeleteStudyLogUseCase(logs, ensureUser),
            deleteEntirePotUseCase = DeleteEntirePotUseCase(pots, ensureUser),
            completeStudyPlanUseCase = CompleteStudyPlanUseCase(pots, ensureUser),
            restoreCompletedPotUseCase = RestoreCompletedPotUseCase(pots, ensureUser),
            ensureCurrentUserUseCase = ensureUser,
            studySessionController = createStudySessionController(
                repository = FakeStudyingRepository(), users = users, clock = FakeDeviceClock(), scope = backgroundScope
            )
        )
        backgroundScope.launch {
            viewModel.event.collect { toasts += (it as StudyPlanDetailEvent.ShowToast).message }
        }
        viewModel.setEditDialogShown(true)

        viewModel.updatePotName(newName)

        assertFalse(viewModel.isRenaming.value)
        check(viewModel)
    }

    @Test
    fun `저장되면 창을 닫고 저장했다고 안내한다`() = rename("수학") { vm ->
        assertEquals(listOf(Triple("uid-1", "pot-1", "수학")), pots.updates)
        assertFalse(vm.isEditDialogShown.value)
        assertEquals(listOf("화분 이름을 저장했어요."), toasts)
    }

    @Test
    fun `이름이 그대로면 보내지 않고 저장했다고 안내한다`() = rename("영어 ") { vm ->
        assertTrue(pots.updates.isEmpty())
        assertFalse(vm.isEditDialogShown.value)
        assertEquals(listOf("화분 이름을 저장했어요."), toasts)
    }

    @Test
    fun `오프라인이면 창을 닫고 네트워크 안내만 한다`() {
        pots.updatePotNameResult = Result.Success(SaveResult.Pending)
        rename("수학") { vm ->
            assertFalse(vm.isEditDialogShown.value)
            assertEquals(listOf(NETWORK_SLOW_MESSAGE), toasts)
        }
    }

    @Test
    fun `실패하면 창을 그대로 두고 실패 안내만 한다`() {
        pots.updatePotNameResult = Result.Failure(AppError.Permission())
        rename("수학") { vm ->
            assertTrue(vm.isEditDialogShown.value)
            assertEquals(listOf(AppError.Permission().message), toasts)
        }
    }
}
