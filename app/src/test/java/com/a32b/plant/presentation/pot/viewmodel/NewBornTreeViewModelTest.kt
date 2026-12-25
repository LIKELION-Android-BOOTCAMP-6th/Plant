package com.a32b.plant.presentation.pot.viewmodel

import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.model.User
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.domain.usecase.pot.ObserveSelectablePotTypesUseCase
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.util.NETWORK_SLOW_MESSAGE
import com.a32b.plant.di.CurrentUser
import com.a32b.plant.di.UserModel
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.result.Result
import com.a32b.plant.fake.FakePotRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 새 화분 만들기: 완료 버튼 연타 (#672), 화분 종류 (#889), 실패 안내 (#1005), 화면·앱이 다시 만들어질 때 (#613) */
@OptIn(ExperimentalCoroutinesApi::class)
class NewBornTreeViewModelTest {

    private var savedState = SavedStateHandle()

    @Test
    fun `저장을 기다리는 중 다시 눌러도 화분은 한 번만 만든다`() = runPotTest { repository, viewModel ->
        val gate = CompletableDeferred<Unit>()
        repository.addPotGate = gate
        val notices = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectNotices(notices) }

        viewModel.createPot(TAG, "화분")
        viewModel.createPot(TAG, "화분")   // 저장 대기 중 (게이트 미완료)
        runCurrent()
        assertTrue(viewModel.isUploading.value)
        gate.complete(Unit)
        runCurrent()

        assertEquals(listOf(Triple(UID, TAG, "화분")), repository.addedPots)
        assertEquals(listOf(POT_CREATED_MESSAGE), notices)
        assertFalse(viewModel.isUploading.value)
    }

    @Test
    fun `저장이 실패하면 다시 눌러 재시도할 수 있다`() = runPotTest { repository, viewModel ->
        repository.addPotResult = Result.Failure(AppError.Network())
        val notices = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectNotices(notices) }

        viewModel.createPot(TAG, "화분")
        runCurrent()
        repository.addPotResult = Result.Success(SaveResult.Saved)
        viewModel.createPot(TAG, "화분")
        runCurrent()

        assertEquals(2, repository.addedPots.size)
        assertEquals(listOf(POT_CREATED_MESSAGE), notices)
    }

    @Test
    fun `오프라인이면 완료 안내 없이 네트워크 안내만 넘긴다 (#1001)`() = runPotTest { repository, viewModel ->
        repository.addPotResult = Result.Success(SaveResult.Pending)
        val notices = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectNotices(notices) }

        viewModel.createPot(TAG, "화분")
        runCurrent()

        assertEquals(listOf(NETWORK_SLOW_MESSAGE), notices)
    }

    @Test
    fun `산 종류가 없으면 기본 종류만 고를 수 있고 기본 종류로 만든다 (#889)`() = runPotTest { repository, viewModel ->
        assertEquals(listOf(PotType.DEFAULT), viewModel.selectablePotTypes.value)

        viewModel.createPot(TAG, "화분")
        runCurrent()

        assertEquals(listOf(PotType.DEFAULT), repository.addedPotTypes)
    }

    @Test
    fun `산 종류를 골라 만들 수 있다 (#889)`() = runTypeTest(listOf("xmas1", "cactus1")) { repository, viewModel, _ ->
        // PotType 순서(기본이 맨 앞)
        assertEquals(listOf(PotType.DEFAULT, PotType.CACTUS1, PotType.XMAS1), viewModel.selectablePotTypes.value)

        viewModel.selectPotType(PotType.XMAS1)
        assertEquals(PotType.XMAS1, viewModel.selectedPotType.value)
        viewModel.createPot(TAG, "트리")
        runCurrent()

        assertEquals(listOf(PotType.XMAS1), repository.addedPotTypes)
    }

    @Test
    fun `앱이 모르는 종류 id는 목록에 넣지 않는다 (#889)`() = runTypeTest(listOf("cactus9", "sunflower1")) { _, viewModel, _ ->
        assertEquals(listOf(PotType.DEFAULT, PotType.SUNFLOWER1), viewModel.selectablePotTypes.value)
    }

    @Test
    fun `고른 종류가 목록에서 빠지면 기본 종류로 돌아간다 (#889)`() = runTypeTest(listOf("bamboo1")) { repository, viewModel, users ->
        viewModel.selectPotType(PotType.BAMBOO1)
        assertEquals(PotType.BAMBOO1, viewModel.selectedPotType.value)

        users.currentUser.value = users.currentUser.value?.copy(ownedPotTypes = emptyList())
        runCurrent()

        assertEquals(PotType.DEFAULT, viewModel.selectedPotType.value)
        viewModel.createPot(TAG, "화분")
        runCurrent()
        assertEquals(listOf(PotType.DEFAULT), repository.addedPotTypes)
    }

    @Test
    fun `저장 중에는 종류를 바꿀 수 없다 (#889)`() = runTypeTest(listOf("cactus1")) { repository, viewModel, _ ->
        val gate = CompletableDeferred<Unit>()
        repository.addPotGate = gate

        viewModel.createPot(TAG, "화분")
        runCurrent()
        viewModel.selectPotType(PotType.CACTUS1)
        gate.complete(Unit)
        runCurrent()

        assertEquals(PotType.DEFAULT, viewModel.selectedPotType.value)
        assertEquals(listOf(PotType.DEFAULT), repository.addedPotTypes)
    }

    @Test
    fun `같은 이유로 연속 실패해도 실패할 때마다 안내한다 (#1005)`() = runPotTest { repository, viewModel ->
        repository.addPotResult = Result.Failure(AppError.Custom("실패"))
        val toasts = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectToasts(toasts) }

        repeat(2) {
            viewModel.createPot(TAG, "화분")
            runCurrent()
        }

        assertEquals(listOf("실패", "실패"), toasts)
    }

    @Test
    fun `다른 이유로 연속 실패하면 각각 안내한다 (#1005)`() = runPotTest { repository, viewModel ->
        val toasts = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectToasts(toasts) }

        listOf("실패 1", "실패 2").forEach { message ->
            repository.addPotResult = Result.Failure(AppError.Custom(message))
            viewModel.createPot(TAG, "화분")
            runCurrent()
        }

        assertEquals(listOf("실패 1", "실패 2"), toasts)
    }

    @Test
    fun `사용자 정보가 없으면 누를 때마다 안내하고 저장하지 않는다 (#1005)`() = runPotTest { repository, viewModel ->
        CurrentUser.clear()
        val toasts = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectToasts(toasts) }

        repeat(2) {
            viewModel.createPot(TAG, "화분")
            runCurrent()
        }

        assertEquals(List(2) { "사용자 정보가 없어요. 다시 로그인해주세요." }, toasts)
        assertTrue(repository.addedPots.isEmpty())
    }

    @Test
    fun `이미 보여 준 실패 안내는 다시 구독해도 나오지 않는다 (#1005)`() = runPotTest { repository, viewModel ->
        repository.addPotResult = Result.Failure(AppError.Custom("실패"))
        val first = mutableListOf<String>()
        val firstJob = backgroundScope.launch { viewModel.collectToasts(first) }
        viewModel.createPot(TAG, "화분")
        runCurrent()
        firstJob.cancel()
        runCurrent()

        val second = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectToasts(second) }
        runCurrent()

        assertEquals(listOf("실패"), first)
        assertEquals(emptyList<String>(), second)
    }

    @Test
    fun `실패 뒤 다시 눌러 성공하면 실패 안내를 더 보내지 않는다 (#1005)`() = runPotTest { repository, viewModel ->
        repository.addPotResult = Result.Failure(AppError.Custom("실패"))
        val toasts = mutableListOf<String>()
        val notices = mutableListOf<String>()
        // Channel은 받는 곳이 둘이면 이벤트를 나눠 가지므로 한 곳에서 받아 나눈다
        backgroundScope.launch {
            viewModel.event.collect { event ->
                when (event) {
                    is NewBornTreeEvent.ShowToast -> toasts += event.message
                    is NewBornTreeEvent.Created -> notices += event.notice
                }
            }
        }

        viewModel.createPot(TAG, "화분")
        runCurrent()
        repository.addPotResult = Result.Success(SaveResult.Saved)
        viewModel.createPot(TAG, "화분")
        runCurrent()

        assertEquals(listOf("실패"), toasts)
        assertEquals(listOf(POT_CREATED_MESSAGE), notices)
    }

    @Test
    fun `저장 중 연타한 뒤 실패하면 한 번만 안내한다 (#1005)`() = runPotTest { repository, viewModel ->
        val gate = CompletableDeferred<Unit>()
        repository.addPotGate = gate
        repository.addPotResult = Result.Failure(AppError.Custom("실패"))
        val toasts = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectToasts(toasts) }

        repeat(2) { viewModel.createPot(TAG, "화분") }
        gate.complete(Unit)
        runCurrent()

        assertEquals(1, repository.addedPots.size)
        assertEquals(listOf("실패"), toasts)
    }

    @Test
    fun `오프라인이면 실패 안내를 보내지 않는다 (#1005)`() = runPotTest { repository, viewModel ->
        repository.addPotResult = Result.Success(SaveResult.Pending)
        val toasts = mutableListOf<String>()
        backgroundScope.launch { viewModel.collectToasts(toasts) }

        viewModel.createPot(TAG, "화분")
        runCurrent()

        assertEquals(emptyList<String>(), toasts)
    }

    // 저장을 기다리는 동안 화면이 다시 만들어지면 그때는 이벤트를 받는 곳이 없다. 새 화면이 받아서 닫아야 한다
    @Test
    fun `받는 화면이 없을 때 저장이 끝나도 새 화면이 완료를 한 번 받는다 (#613)`() = runPotTest { repository, viewModel ->
        val gate = CompletableDeferred<Unit>()
        repository.addPotGate = gate
        val oldScreen = mutableListOf<NewBornTreeEvent>()
        val oldJob = backgroundScope.launch { viewModel.event.collect { oldScreen += it } }
        viewModel.createPot(TAG, "화분")
        runCurrent()
        oldJob.cancel()
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        val newScreen = mutableListOf<NewBornTreeEvent>()
        backgroundScope.launch { viewModel.event.collect { newScreen += it } }
        runCurrent()

        assertEquals(emptyList<NewBornTreeEvent>(), oldScreen)
        assertEquals(listOf<NewBornTreeEvent>(NewBornTreeEvent.Created(POT_CREATED_MESSAGE)), newScreen)
    }

    @Test
    fun `앱이 종료됐다가 복원돼도 고른 종류가 남는다 (#613)`() = runTypeTest(listOf("cactus1")) { repository, viewModel, users ->
        viewModel.selectPotType(PotType.CACTUS1)
        val savedTypeId = savedState.get<String>("newBornTreePotTypeId")

        // 유저 정보가 늦게 와서 잠시 기본 종류만 고를 수 있어도, 저장한 종류는 지워지지 않는다
        val user = users.currentUser.value
        users.currentUser.value = null
        val restored = NewBornTreeViewModel(
            SavedStateHandle(mapOf("newBornTreePotTypeId" to savedTypeId)), repository, ObserveSelectablePotTypesUseCase(users)
        )
        runCurrent()
        assertEquals(PotType.DEFAULT, restored.selectedPotType.value)

        users.currentUser.value = user
        runCurrent()
        assertEquals(PotType.CACTUS1, restored.selectedPotType.value)
        restored.viewModelScope.cancel()
    }

    private suspend fun NewBornTreeViewModel.collectToasts(into: MutableList<String>) =
        event.filterIsInstance<NewBornTreeEvent.ShowToast>().collect { into += it.message }

    private suspend fun NewBornTreeViewModel.collectNotices(into: MutableList<String>) =
        event.filterIsInstance<NewBornTreeEvent.Created>().collect { into += it.notice }

    private fun runPotTest(
        block: suspend TestScope.(FakePotRepository, NewBornTreeViewModel) -> Unit
    ) = runTypeTest(ownedPotTypes = emptyList()) { repository, viewModel, _ -> block(repository, viewModel) }

    private fun runTypeTest(
        ownedPotTypes: List<String>,
        block: suspend TestScope.(FakePotRepository, NewBornTreeViewModel, FakeUserRepository) -> Unit
    ) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        try {
            Dispatchers.setMain(dispatcher)
            // NewBornTreeViewModel은 아직 전역 CurrentUser에서 uid를 읽는다 (#629)
            CurrentUser.set(UserModel(uid = UID))
            val repository = FakePotRepository(
                addPotResult = Result.Success(SaveResult.Saved)
            )
            val users = FakeUserRepository(User.create().copy(uid = UID, ownedPotTypes = ownedPotTypes))
            savedState = SavedStateHandle()
            val viewModel = NewBornTreeViewModel(savedState, repository, ObserveSelectablePotTypesUseCase(users))
            runCurrent()   // 종류 구독

            block(repository, viewModel, users)

            viewModel.viewModelScope.cancel()
        } finally {
            CurrentUser.clear()
            Dispatchers.resetMain()
        }
    }

    private companion object {
        const val UID = "uid-1"
        val TAG = Tag(id = "tag1", name = "공부")
    }
}
