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

/** 화분 이름 변경·학습 기록 삭제·화분 삭제 결과에 맞는 안내를 한 번만 하는지 확인한다 (#768) */
@OptIn(ExperimentalCoroutinesApi::class)
class StudyPlanDetailViewModelNoticeTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val users = FakeUserRepository(User.create().copy(uid = "uid-1"))
    private val pots = FakePotRepository().apply {
        userPotResult = Result.Success(Pot.EMPTY.copy(id = "pot-1", name = "영어"))
    }
    private val logs = FakeStudyLogRepository()
    private val toasts = mutableListOf<String>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun runVmTest(block: (StudyPlanDetailViewModel) -> Unit) = runTest(dispatcher) {
        val ensureUser = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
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
                repository = FakeStudyingRepository().apply { readLocalSessionResult = Result.Success(null) }, users = users, clock = FakeDeviceClock(), scope = backgroundScope
            )
        )
        backgroundScope.launch {
            viewModel.event.collect { toasts += (it as StudyPlanDetailEvent.ShowToast).message }
        }
        block(viewModel)
    }

    /** 이름 변경 창을 열고 [newName]으로 바꾼 뒤 확인한다 */
    private fun rename(newName: String, check: (StudyPlanDetailViewModel) -> Unit) = runVmTest { vm ->
        vm.setEditDialogShown(true)
        vm.updatePotName(newName)

        assertFalse(vm.isRenaming.value)
        check(vm)
    }

    /** 기록 삭제 창을 열고 [result]로 끝난 뒤 확인한다 */
    private fun deleteLog(result: Result<SaveResult>, check: (StudyPlanDetailViewModel) -> Unit) = runVmTest { vm ->
        logs.deleteStudyLogResult = result
        vm.showDeleteDialog("log-1")
        vm.confirmDelete()

        assertEquals(listOf(Triple("uid-1", "pot-1", "log-1")), logs.deletedLogs)
        assertFalse(vm.isWriting.value)
        check(vm)
    }

    @Test
    fun `학습 기록을 받지 못하면 기록 없음과 구분하고, 다시 시도하면 불러온다`() {
        logs.logsFailure = Result.Failure(AppError.Permission())
        runVmTest { vm ->
            assertFalse(vm.isLoading.value)
            assertEquals(StudyLogsLoadState.FAILED, vm.studyLogsLoadState.value)

            logs.logsFailure = null
            vm.retryStudyLogs()

            assertEquals(StudyLogsLoadState.LOADED, vm.studyLogsLoadState.value)
            assertTrue(toasts.isEmpty())
        }
    }

    @Test
    fun `이름이 저장되면 창을 닫고 저장했다고 안내한다`() = rename("수학") { vm ->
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
    fun `이름 저장이 오프라인이면 창을 닫고 네트워크 안내만 한다`() {
        pots.updatePotNameResult = Result.Success(SaveResult.Pending)
        rename("수학") { vm ->
            assertFalse(vm.isEditDialogShown.value)
            assertEquals(listOf(NETWORK_SLOW_MESSAGE), toasts)
        }
    }

    @Test
    fun `이름 저장에 실패하면 창을 그대로 두고 실패 안내만 한다`() {
        pots.updatePotNameResult = Result.Failure(AppError.Permission())
        rename("수학") { vm ->
            assertTrue(vm.isEditDialogShown.value)
            assertEquals(listOf(AppError.Permission().message), toasts)
        }
    }

    @Test
    fun `기록을 삭제하면 창을 닫고 삭제했다고 안내한다`() = deleteLog(Result.Success(SaveResult.Saved)) { vm ->
        assertFalse(vm.isDeleteDialogShown.value)
        assertEquals(listOf("학습 기록을 삭제했어요."), toasts)
    }

    @Test
    fun `기록 삭제가 오프라인이면 창을 닫고 네트워크 안내만 한다`() = deleteLog(Result.Success(SaveResult.Pending)) { vm ->
        assertFalse(vm.isDeleteDialogShown.value)
        assertEquals(listOf(NETWORK_SLOW_MESSAGE), toasts)
    }

    @Test
    fun `기록 삭제에 실패하면 창을 그대로 두고 실패 안내만 한다`() = deleteLog(Result.Failure(AppError.Permission())) { vm ->
        assertTrue(vm.isDeleteDialogShown.value)
        assertEquals(listOf(AppError.Permission().message), toasts)
    }

    // 화분을 삭제하면 화면이 닫혀 이벤트를 받을 수 없으므로 안내를 콜백으로 넘긴다
    @Test
    fun `화분을 삭제하면 결과에 맞는 안내를 콜백으로만 넘긴다`() = runVmTest { vm ->
        val messages = mutableListOf<String>()
        pots.deleteEntirePotResult = Result.Success(SaveResult.Saved)
        vm.confirmDeleteEntirePot { messages += it }
        pots.deleteEntirePotResult = Result.Success(SaveResult.Pending)
        vm.confirmDeleteEntirePot { messages += it }

        assertEquals(listOf("화분을 삭제했어요.", NETWORK_SLOW_MESSAGE), messages)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun `화분 삭제에 실패하면 화면을 닫지 않고 실패 안내만 한다`() = runVmTest { vm ->
        pots.deleteEntirePotResult = Result.Failure(AppError.Permission())
        vm.setPotDeleteDialogShown(true)
        vm.confirmDeleteEntirePot { error("콜백이 불리면 화면이 닫힌다") }

        assertTrue(vm.isPotDeleteDialogShown.value)
        assertEquals(listOf(AppError.Permission().message), toasts)
    }
}
