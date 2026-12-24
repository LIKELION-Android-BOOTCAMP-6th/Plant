package com.a32b.plant.domain.usecase.pot

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.PotLevelConditions
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakePotRepository
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.LevelUpRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelUpPotUseCaseTest {

    private val hour = 60 * 60 * 1000L

    @Test
    fun sendsLevelUpWithConditionItemsWhenConditionsMet() = runBlocking {
        // LV1 → LV2: 5시간, 햇빛 3 · 물 1 · 정성 5
        val pots = FakePotRepository(pot(level = 1, time = 5 * hour))
        val useCase = createUseCase(pots, items = Item(heart = 5, sun = 3, water = 1, fertilizer = 0, nutrient = 0, box = 0))

        val result = useCase("pot-1")

        assertEquals(Result.Success(SaveResult.Saved), result)
        assertEquals(
            listOf(LevelUpRequest("uid-1", "pot-1", 1, PotLevelConditions.getCondition(PotType.DEFAULT, 1)!!.requiredItems)),
            pots.levelUps
        )
    }

    @Test
    fun pendingWriteIsReturnedAsSuccess() = runBlocking {
        val pots = FakePotRepository(pot(level = 0, time = hour), levelUpResult = Result.Success(SaveResult.Pending))
        val useCase = createUseCase(pots, items = items(100))

        assertEquals(Result.Success(SaveResult.Pending), useCase("pot-1"))
    }

    @Test
    fun studyTimeShortTellsRemainingTimeWithoutRequest() = runBlocking {
        // 1시간 조건에 30분 30.5초 학습 → 남은 시간 29분 29.5초 → 분 단위 올림 (#649)
        val pots = FakePotRepository(pot(level = 0, time = 30 * 60_000L + 30_500L))
        val useCase = createUseCase(pots, items = items(100))

        val result = useCase("pot-1")

        assertEquals(Result.Failure(AppError.Custom("레벨업까지 학습 시간이 30분 남았어요.")), result)
        assertTrue(pots.levelUps.isEmpty())
    }

    @Test
    fun lackingItemsAreNamedWithoutRequest() = runBlocking {
        // LV1 → LV2: 햇빛 3 · 물 1 · 정성 5 중 햇빛·물이 부족
        val pots = FakePotRepository(pot(level = 1, time = 5 * hour))
        val useCase = createUseCase(pots, items = Item(heart = 5, sun = 2, water = 0, fertilizer = 0, nutrient = 0, box = 0))

        val result = useCase("pot-1")

        assertEquals(Result.Failure(AppError.InsufficientItems("햇빛, 물이(가) 부족해요.")), result)
        assertTrue(pots.levelUps.isEmpty())
    }

    @Test
    fun `종류가 있는 화분은 그 종류의 재료 개수로 요청한다`() = runBlocking {
        // 선인장 LV1 → LV2: 정성 6 · 햇빛 5 (물은 필요 없음)
        val pots = FakePotRepository(pot(level = 1, time = 5 * hour).copy(potType = PotType.CACTUS1))
        val useCase = createUseCase(pots, items = Item(heart = 6, sun = 5, water = 0, fertilizer = 0, nutrient = 0, box = 0))

        assertEquals(Result.Success(SaveResult.Saved), useCase("pot-1"))
        assertEquals(
            listOf(LevelUpRequest("uid-1", "pot-1", 1, mapOf(ItemType.HEART to 6, ItemType.SUN to 5))),
            pots.levelUps
        )
    }

    @Test
    fun `기본 화분에 충분한 재료여도 그 종류에 부족하면 요청하지 않는다`() = runBlocking {
        // 기본 화분의 LV1 → LV2 재료(정성 5 · 햇빛 3 · 물 1)만 가진 선인장
        val pots = FakePotRepository(pot(level = 1, time = 5 * hour).copy(potType = PotType.CACTUS1))
        val useCase = createUseCase(pots, items = Item(heart = 5, sun = 3, water = 1, fertilizer = 0, nutrient = 0, box = 0))

        assertEquals(Result.Failure(AppError.InsufficientItems("정성, 햇빛이(가) 부족해요.")), useCase("pot-1"))
        assertTrue(pots.levelUps.isEmpty())
    }

    @Test
    fun maxLevelCompletedAndMissingPotAreRejectedWithoutRequest() = runBlocking {
        val cases = listOf(
            pot(level = 6, time = 1000 * hour) to LevelUpPotUseCase.MAX_LEVEL_MESSAGE,
            pot(level = 0, time = hour).copy(isCompleted = true) to LevelUpPotUseCase.COMPLETED_POT_MESSAGE,
            null to LevelUpPotUseCase.POT_NOT_FOUND_MESSAGE
        )
        for ((pot, message) in cases) {
            val pots = FakePotRepository(pot)
            val result = createUseCase(pots, items = items(100))("pot-1")

            assertEquals(Result.Failure(AppError.Custom(message)), result)
            assertTrue(pots.levelUps.isEmpty())
        }
    }

    @Test
    fun missingUserExpiresSessionWithoutRequest() = runBlocking {
        var sessionExpiredCalls = 0
        val pots = FakePotRepository(pot(level = 0, time = hour))
        val useCase = createUseCase(pots, user = null, onSessionExpired = { sessionExpiredCalls++ })

        val result = useCase("pot-1")

        assertTrue(result is Result.Failure && result.error is AppError.UnknownUser)
        assertEquals(1, sessionExpiredCalls)
        assertTrue(pots.levelUps.isEmpty())
    }

    private fun items(count: Int) = Item(count, count, count, count, count, count)

    private fun pot(level: Int, time: Long) = Pot.EMPTY.copy(id = "pot-1", potLevel = level, potTotalStudyingTime = time)

    private fun createUseCase(
        pots: FakePotRepository,
        items: Item = items(0),
        user: User? = User.create().copy(uid = "uid-1", item = items),
        onSessionExpired: () -> Unit = {}
    ) = LevelUpPotUseCase(
        potRepository = pots,
        ensureCurrentUserUseCase = EnsureCurrentUserUseCase(
            FakeUserRepository(user),
            object : SessionExpiredNotifier {
                override fun notifySessionExpired(reason: SessionExpiredReason) = onSessionExpired()
            }
        )
    )

}
