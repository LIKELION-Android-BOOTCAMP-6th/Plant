package com.a32b.plant.presentation.goalPresets.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.a32b.plant.core.util.NETWORK_SLOW_MESSAGE
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.pot.UpdatePotGoalPresetsUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakePotRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 자주 쓰는 목표 화면 상태·저장 (#895) */
@OptIn(ExperimentalCoroutinesApi::class)
class GoalPresetsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val repository = FakePotRepository()
    private val savedState = SavedStateHandle(mapOf("potId" to "pot1"))
    private val toasts = mutableListOf<String>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun pot(presets: List<String>, id: String = "pot1", isCompleted: Boolean = false) =
        Pot.EMPTY.copy(id = id, goalPresets = presets, isCompleted = isCompleted)

    private fun potsFlow(vararg presets: String) =
        MutableStateFlow(listOf(pot(listOf("남의 목표"), id = "other"), pot(presets.toList())))

    private fun runVmTest(
        pots: Flow<List<Pot>>,
        user: User? = User.create().copy(uid = "uid"),
        block: suspend (GoalPresetsViewModel) -> Unit
    ) = runTest(dispatcher) {
        repository.pots = pots
        val ensure = EnsureCurrentUserUseCase(FakeUserRepository(user), object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val viewModel = GoalPresetsViewModel(
            savedState, GetPotListUseCase(repository), UpdatePotGoalPresetsUseCase(repository, ensure), ensure
        )
        val job = launch {
            viewModel.event.collect { toasts += (it as GoalPresetsEvent.ShowToast).message }
        }
        block(viewModel)
        job.cancel()
    }

    private val savedLists get() = repository.goalPresetsUpdates.map { it.third }
    private val GoalPresetsViewModel.state get() = uiState.value

    @Test
    fun `이 화분의 목표를 보여주고 구독 값이 바뀌면 따라간다`() {
        val pots = potsFlow("가")
        runVmTest(pots) { vm ->
            assertEquals(listOf("가"), vm.state.presets)
            assertFalse(vm.isLoading.value)

            pots.value = listOf(pot(listOf("가", "나")))
            assertEquals(listOf("가", "나"), vm.state.presets)
        }
    }

    @Test
    fun `첫 값을 받기 전에는 로딩이다`() {
        val pots = MutableSharedFlow<List<Pot>>()
        runVmTest(pots) { vm ->
            assertTrue(vm.isLoading.value)
            pots.emit(listOf(pot(emptyList())))
            assertFalse(vm.isLoading.value)
            assertEquals(emptyList<String>(), vm.state.presets)
        }
    }

    @Test
    fun `화분이 없거나 받지 못하고 끝나거나 유저가 없으면 로딩을 풀고 목록은 null이다`() {
        runVmTest(MutableStateFlow(emptyList())) { assertNull(it.state.presets); assertFalse(it.isLoading.value) }
        runVmTest(emptyFlow()) { assertNull(it.state.presets); assertFalse(it.isLoading.value) }
        runVmTest(potsFlow("가"), user = null) { assertNull(it.state.presets); assertFalse(it.isLoading.value) }
    }

    @Test
    fun `추가하면 공백을 지워 맨 뒤에 저장하고 창을 닫고 안내한다`() = runVmTest(potsFlow("가")) { vm ->
        vm.onAddClick()
        assertEquals(GoalPresetEditor(null, ""), vm.state.editor)
        vm.onTextChange(" 나 ")
        vm.onSaveClick()

        assertEquals(listOf(listOf("가", "나")), savedLists)
        assertNull(vm.state.editor)
        assertFalse(vm.state.isLoading)
        assertEquals(listOf(GOAL_PRESET_SAVED_MESSAGE), toasts)
    }

    @Test
    fun `수정하면 같은 자리를 바꾼다`() = runVmTest(potsFlow("가", "나", "다")) { vm ->
        vm.onPresetClick("나")
        assertEquals(GoalPresetEditor("나", "나"), vm.state.editor)
        vm.onTextChange("라")
        vm.onSaveClick()

        assertEquals(listOf(listOf("가", "라", "다")), savedLists)
        assertEquals(listOf(GOAL_PRESET_SAVED_MESSAGE), toasts)
    }

    @Test
    fun `바꾸지 않고 저장하면 보내지 않고 닫는다`() = runVmTest(potsFlow("가")) { vm ->
        vm.onPresetClick("가")
        vm.onTextChange("가 ")
        vm.onSaveClick()

        assertTrue(savedLists.isEmpty())
        assertNull(vm.state.editor)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun `삭제하면 그 목표만 뺀 목록을 저장한다`() = runVmTest(potsFlow("가", "나")) { vm ->
        vm.onPresetClick("가")
        vm.onDeleteClick()

        assertEquals(listOf(listOf("나")), savedLists)
        assertNull(vm.state.editor)
        assertEquals(listOf(GOAL_PRESET_DELETED_MESSAGE), toasts)
    }

    @Test
    fun `빈 글과 이미 있는 목표는 안내하고 저장하지 않는다`() = runVmTest(potsFlow("가", "나")) { vm ->
        vm.onAddClick()
        vm.onTextChange("  ")
        vm.onSaveClick()
        vm.onTextChange("가 ")
        vm.onSaveClick()
        vm.onDiscardConfirm()
        vm.onPresetClick("나")
        vm.onTextChange("가")
        vm.onSaveClick()

        assertEquals(listOf(GOAL_PRESET_EMPTY_MESSAGE, GOAL_PRESET_DUPLICATE_MESSAGE, GOAL_PRESET_DUPLICATE_MESSAGE), toasts)
        assertTrue(savedLists.isEmpty())
        assertNotNull(vm.state.editor)
    }

    @Test
    fun `20개면 추가 창 대신 안내하고, 수정은 할 수 있다`() {
        val full = List(20) { "목표 $it" }
        runVmTest(potsFlow(*full.toTypedArray())) { vm ->
            vm.onAddClick()
            assertNull(vm.state.editor)
            assertEquals(listOf(GOAL_PRESET_LIMIT_MESSAGE), toasts)

            vm.onPresetClick("목표 19")
            vm.onTextChange("바꿈")
            vm.onSaveClick()
            assertEquals(full.dropLast(1) + "바꿈", savedLists.single())
        }
    }

    @Test
    fun `작성하는 사이 다른 기기에서 20개가 차면 저장하지 않고 안내한다`() {
        val pots = potsFlow("가")
        runVmTest(pots) { vm ->
            vm.onAddClick()
            vm.onTextChange("나")
            pots.value = listOf(pot(List(20) { "목표 $it" }))
            vm.onSaveClick()

            assertEquals(listOf(GOAL_PRESET_LIMIT_MESSAGE), toasts)
            assertTrue(savedLists.isEmpty())
        }
    }

    @Test
    fun `수정하던 목표가 다른 기기에서 지워졌으면 새 목표로 추가한다`() {
        val pots = potsFlow("가", "나")
        runVmTest(pots) { vm ->
            vm.onPresetClick("나")
            pots.value = listOf(pot(listOf("가")))
            vm.onSaveClick()

            assertEquals(listOf(listOf("가", "나")), savedLists)
        }
    }

    @Test
    fun `100자를 넘는 입력은 무시한다`() = runVmTest(potsFlow()) { vm ->
        vm.onAddClick()
        vm.onTextChange("가".repeat(100))
        vm.onTextChange("가".repeat(101))

        assertEquals(100, vm.state.editor?.text?.length)
    }

    @Test
    fun `닫기는 작성하거나 바꾼 글이 있을 때만 버릴지 묻는다`() = runVmTest(potsFlow("가")) { vm ->
        vm.onAddClick()
        vm.onTextChange(" ")
        vm.onCloseRequest()
        assertNull(vm.state.editor)

        vm.onPresetClick("가")
        vm.onCloseRequest()
        assertNull(vm.state.editor)

        vm.onPresetClick("가")
        vm.onTextChange("")
        vm.onCloseRequest()
        assertTrue(vm.state.isDiscardConfirmShown)
        vm.onDiscardCancel()
        assertEquals(GoalPresetEditor("가", ""), vm.state.editor)

        vm.onCloseRequest()
        vm.onDiscardConfirm()
        assertNull(vm.state.editor)
        assertFalse(vm.state.isDiscardConfirmShown)
        assertTrue(savedLists.isEmpty())
    }

    @Test
    fun `저장 중에는 다시 보내거나 고치거나 닫지 않는다`() {
        val pots = potsFlow("가")
        runVmTest(pots) { vm ->
            val gate = CompletableDeferred<Unit>()
            repository.updateGoalPresetsGate = gate
            vm.onPresetClick("가")
            vm.onTextChange("나")
            vm.onSaveClick()
            assertTrue(vm.state.isLoading)

            // 서버 응답 전에 목록이 먼저 바뀌어도 "이미 저장한 목표"로 안내하지 않는다
            pots.value = listOf(pot(listOf("나")))
            vm.onSaveClick()
            vm.onDeleteClick()
            assertTrue(toasts.isEmpty())
            vm.onTextChange("다")
            vm.onCloseRequest()
            assertEquals(GoalPresetEditor("가", "나"), vm.state.editor)
            assertFalse(vm.state.isDiscardConfirmShown)

            gate.complete(Unit)
            assertEquals(1, savedLists.size)
            assertNull(vm.state.editor)
            assertFalse(vm.state.isLoading)
        }
    }

    @Test
    fun `오프라인이면 창을 닫고 안내하고, 실패하면 창을 그대로 둔다`() = runVmTest(potsFlow("가")) { vm ->
        repository.updateGoalPresetsResult = Result.Success(SaveResult.Pending)
        vm.onAddClick()
        vm.onTextChange("나")
        vm.onSaveClick()
        assertNull(vm.state.editor)

        repository.updateGoalPresetsResult = Result.Failure(AppError.Permission())
        vm.onAddClick()
        vm.onTextChange("다")
        vm.onSaveClick()
        assertEquals("다", vm.state.editor?.text)
        assertFalse(vm.state.isLoading)
        assertEquals(listOf(NETWORK_SLOW_MESSAGE, AppError.Permission().message), toasts)
    }

    @Test
    fun `완료된 화분은 목표를 눌러도 수정 창을 열지 않는다`() =
        runVmTest(MutableStateFlow(listOf(pot(listOf("가"), isCompleted = true)))) { vm ->
            assertTrue(vm.state.isReadOnly)
            vm.onPresetClick("가")
            assertNull(vm.state.editor)
        }

    @Test
    fun `입력 창을 연 사이 다른 기기에서 완료·삭제하면 보내지 않고 안내하며 글은 남는다`() {
        val pots = potsFlow("가")
        runVmTest(pots) { vm ->
            vm.onPresetClick("가")
            vm.onTextChange("나")
            pots.value = listOf(pot(listOf("가"), isCompleted = true))
            vm.onSaveClick()
            vm.onDeleteClick()
            pots.value = emptyList()
            vm.onSaveClick()

            assertEquals(
                listOf(GOAL_PRESET_READ_ONLY_MESSAGE, GOAL_PRESET_READ_ONLY_MESSAGE, GOAL_PRESET_POT_MISSING_MESSAGE),
                toasts
            )
            assertTrue(savedLists.isEmpty())
            assertEquals("나", vm.state.editor?.text)
        }
    }

    @Test
    fun `작성 중인 글은 다시 만들어진 ViewModel에서도 남는다`() {
        runVmTest(potsFlow("가")) { vm ->
            vm.onPresetClick("가")
            vm.onTextChange("가나")
        }
        // 같은 SavedStateHandle로 다시 만든다 (시스템이 프로세스를 정리한 뒤 복원)
        runVmTest(potsFlow("가")) { vm ->
            assertEquals(GoalPresetEditor("가", "가나"), vm.state.editor)
            vm.onDiscardConfirm()
        }
        runVmTest(potsFlow("가")) { vm -> assertNull(vm.state.editor) }
    }
}
