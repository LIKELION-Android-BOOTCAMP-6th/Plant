package com.a32b.plant.presentation.pot.viewmodel

import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.model.User
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.domain.usecase.pot.ObserveSelectablePotTypesUseCase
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

/** 새 화분 만들기 완료 버튼 연타 (#672) */
@OptIn(ExperimentalCoroutinesApi::class)
class NewBornTreeViewModelTest {

    @Test
    fun `저장을 기다리는 중 다시 눌러도 화분은 한 번만 만든다`() = runPotTest { repository, viewModel ->
        val gate = CompletableDeferred<Unit>()
        repository.addPotGate = gate
        val notices = mutableListOf<String>()

        viewModel.createPot(TAG, "화분") { notices += it }
        viewModel.createPot(TAG, "화분") { notices += it }   // 저장 대기 중 (게이트 미완료)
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

        viewModel.createPot(TAG, "화분") { notices += it }
        runCurrent()
        repository.addPotResult = Result.Success(SaveResult.Saved)
        viewModel.createPot(TAG, "화분") { notices += it }
        runCurrent()

        assertEquals(2, repository.addedPots.size)
        assertEquals(listOf(POT_CREATED_MESSAGE), notices)
    }

    @Test
    fun `오프라인이면 완료 안내 없이 네트워크 안내만 넘긴다 (#1001)`() = runPotTest { repository, viewModel ->
        repository.addPotResult = Result.Success(SaveResult.Pending)
        val notices = mutableListOf<String>()

        viewModel.createPot(TAG, "화분") { notices += it }
        runCurrent()

        assertEquals(listOf(NETWORK_SLOW_MESSAGE), notices)
    }

    @Test
    fun `산 종류가 없으면 기본 종류만 고를 수 있고 기본 종류로 만든다 (#889)`() = runPotTest { repository, viewModel ->
        assertEquals(listOf(PotType.DEFAULT), viewModel.selectablePotTypes.value)

        viewModel.createPot(TAG, "화분") {}
        runCurrent()

        assertEquals(listOf(PotType.DEFAULT), repository.addedPotTypes)
    }

    @Test
    fun `산 종류를 골라 만들 수 있다 (#889)`() = runTypeTest(listOf("xmas1", "cactus1")) { repository, viewModel, _ ->
        // PotType 순서(기본이 맨 앞)
        assertEquals(listOf(PotType.DEFAULT, PotType.CACTUS1, PotType.XMAS1), viewModel.selectablePotTypes.value)

        viewModel.selectPotType(PotType.XMAS1)
        assertEquals(PotType.XMAS1, viewModel.selectedPotType.value)
        viewModel.createPot(TAG, "트리") {}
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
        viewModel.createPot(TAG, "화분") {}
        runCurrent()
        assertEquals(listOf(PotType.DEFAULT), repository.addedPotTypes)
    }

    @Test
    fun `저장 중에는 종류를 바꿀 수 없다 (#889)`() = runTypeTest(listOf("cactus1")) { repository, viewModel, _ ->
        val gate = CompletableDeferred<Unit>()
        repository.addPotGate = gate

        viewModel.createPot(TAG, "화분") {}
        runCurrent()
        viewModel.selectPotType(PotType.CACTUS1)
        gate.complete(Unit)
        runCurrent()

        assertEquals(PotType.DEFAULT, viewModel.selectedPotType.value)
        assertEquals(listOf(PotType.DEFAULT), repository.addedPotTypes)
    }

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
            val viewModel = NewBornTreeViewModel(repository, ObserveSelectablePotTypesUseCase(users))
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
