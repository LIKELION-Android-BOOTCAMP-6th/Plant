package com.a32b.plant.domain.usecase.mypage

import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.model.PotImage
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.PotLevelConditions
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GetProfileImageLevelListUseCaseTest {
    @Test
    fun `returns all levels through the stored unlocked level`() = runTest {
        val result = createUseCase(testUser(3))()

        assertTrue(result is Result.Success)
        assertEquals(defaultImages(0..3), (result as Result.Success).data)
    }

    @Test
    fun `returns level zero when no levels are unlocked`() = runTest {
        val result = createUseCase(testUser(0))()

        assertTrue(result is Result.Success)
        assertEquals(defaultImages(0..0), (result as Result.Success).data)
    }

    @Test
    fun `clamps a negative unlocked level to zero`() = runTest {
        val result = createUseCase(testUser(-1))()

        assertTrue(result is Result.Success)
        assertEquals(defaultImages(0..0), (result as Result.Success).data)
    }

    @Test
    fun `clamps an unlocked level above the max level to the max level`() = runTest {
        val result = createUseCase(testUser(PotLevelConditions.MAX_LEVEL + 1))()

        assertTrue(result is Result.Success)
        assertEquals(defaultImages(0..PotLevelConditions.MAX_LEVEL), (result as Result.Success).data)
    }

    @Test
    fun `returns unknown user failure and notifies when no user exists`() = runTest {
        val notifier = RecordingSessionExpiredNotifier()
        val result = createUseCase(user = null, notifier = notifier)()

        assertTrue(result is Result.Failure)
        assertTrue((result as Result.Failure).error is AppError.UnknownUser)
        assertEquals(1, notifier.notificationCount)
    }

    @Test
    fun `adds owned pot types up to each unlocked level after the default pot (#889)`() = runTest {
        val user = testUser(1).copy(
            ownedPotTypes = listOf("xmas1", "cactus1"),
            unlockedProfileLevels = mapOf("cactus1" to 2)
        )

        val result = createUseCase(user)()

        assertTrue(result is Result.Success)
        // PotType 순서(기본 → 선인장 → … → 크리스마스), 해금 기록이 없는 종류는 0만
        assertEquals(
            defaultImages(0..1) +
                listOf(PotImage(PotType.CACTUS1, 0), PotImage(PotType.CACTUS1, 1), PotImage(PotType.CACTUS1, 2)) +
                listOf(PotImage(PotType.XMAS1, 0)),
            (result as Result.Success).data
        )
    }

    @Test
    fun `ignores unlocked levels of pot types the user does not own and unknown owned ids (#889)`() = runTest {
        val user = testUser(0).copy(
            ownedPotTypes = listOf("cactus9"),
            unlockedProfileLevels = mapOf("sunflower1" to 6, "cactus9" to 3)
        )

        val result = createUseCase(user)()

        assertTrue(result is Result.Success)
        assertEquals(defaultImages(0..0), (result as Result.Success).data)
    }

    @Test
    fun `clamps unlocked levels of owned pot types to the level range (#889)`() = runTest {
        val user = testUser(0).copy(
            ownedPotTypes = listOf("bamboo1", "sunflower1"),
            unlockedProfileLevels = mapOf("bamboo1" to 99, "sunflower1" to -5)
        )

        val result = createUseCase(user)()

        assertTrue(result is Result.Success)
        assertEquals(
            defaultImages(0..0) +
                listOf(PotImage(PotType.SUNFLOWER1, 0)) +
                (0..PotLevelConditions.MAX_LEVEL).map { PotImage(PotType.BAMBOO1, it) },
            (result as Result.Success).data
        )
    }

    private fun defaultImages(levels: IntRange) = levels.map { PotImage(PotType.DEFAULT, it) }

    private fun createUseCase(
        user: User?,
        notifier: RecordingSessionExpiredNotifier = RecordingSessionExpiredNotifier()
    ) = GetProfileImageLevelListUseCase(
        EnsureCurrentUserUseCase(FakeUserRepository(user), notifier)
    )

    private fun testUser(unlockedProfileLevel: Int) = User.create().copy(
        uid = "uid-1",
        unlockedProfileLevel = unlockedProfileLevel
    )

    private class RecordingSessionExpiredNotifier : SessionExpiredNotifier {
        var notificationCount = 0

        override fun notifySessionExpired(reason: SessionExpiredReason) {
            notificationCount++
        }
    }
}
