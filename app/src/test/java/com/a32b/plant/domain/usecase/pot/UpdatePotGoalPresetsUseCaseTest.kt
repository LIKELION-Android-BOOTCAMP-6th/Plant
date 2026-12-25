package com.a32b.plant.domain.usecase.pot

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakePotRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 자주 쓰는 목표 저장 (#895) */
class UpdatePotGoalPresetsUseCaseTest {

    private val pots = FakePotRepository()
    private var sessionExpiredCalls = 0

    private fun useCase(user: User? = User.create().copy(uid = "uid-1")) = UpdatePotGoalPresetsUseCase(
        pots,
        EnsureCurrentUserUseCase(FakeUserRepository(user), object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) { sessionExpiredCalls++ }
        })
    )

    @Test
    fun `걸러 낸 목록을 저장한다`() = runBlocking {
        val result = useCase()("pot-1", listOf("가"), listOf("가", " 나 ", "", "나"))

        assertEquals(Result.Success(SaveResult.Saved), result)
        assertEquals(listOf(Triple("uid-1", "pot-1", listOf("가", "나"))), pots.goalPresetsUpdates)
    }

    @Test
    fun `모두 지우면 빈 목록을 저장한다`() = runBlocking {
        useCase()("pot-1", listOf("가"), emptyList())

        assertEquals(emptyList<String>(), pots.goalPresetsUpdates.single().third)
    }

    @Test
    fun `걸러 낸 목록이 지금과 같으면 저장하지 않는다`() = runBlocking {
        val result = useCase()("pot-1", listOf("가"), listOf("가", " 가", " "))

        assertEquals(Result.Success(SaveResult.Saved), result)
        assertTrue(pots.goalPresetsUpdates.isEmpty())
    }

    @Test
    fun `저장 대기와 실패 결과를 그대로 돌려준다`() = runBlocking {
        pots.updateGoalPresetsResult = Result.Success(SaveResult.Pending)
        assertEquals(Result.Success(SaveResult.Pending), useCase()("pot-1", emptyList(), listOf("가")))

        pots.updateGoalPresetsResult = Result.Failure(AppError.Permission())
        assertEquals(Result.Failure(AppError.Permission()), useCase()("pot-1", emptyList(), listOf("가")))
    }

    @Test
    fun `유저가 없으면 세션 만료 처리하고 저장하지 않는다`() = runBlocking {
        val result = useCase(user = null)("pot-1", emptyList(), listOf("가"))

        assertTrue(result is Result.Failure && result.error is AppError.UnknownUser)
        assertEquals(1, sessionExpiredCalls)
        assertTrue(pots.goalPresetsUpdates.isEmpty())
    }
}
