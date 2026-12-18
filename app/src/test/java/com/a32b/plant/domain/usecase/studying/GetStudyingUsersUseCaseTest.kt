package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase.Companion.MORE_DISPLAY_COUNT
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase.Companion.STALE_THRESHOLD_MS
import com.a32b.plant.fake.FakeStudyingRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "더 보기" 한 번 조회 (#893): 유령 제외·20명 자르기·실패 전달 */
class GetStudyingUsersUseCaseTest {

    private val now = 1_000_000_000L

    private fun user(uid: String, updatedAt: Long?, studyingTime: Long) =
        StudyingUser(uid, "nick-$uid", "", "중등", studyingTime, updatedAt)

    @Test
    fun `drops ghosts and keeps at most 20 by time`() = runTest {
        val active = (1..25).map { user("u$it", now, 1000L - it) }
        val ghost = user("ghost", now - STALE_THRESHOLD_MS, 5000L)
        val repository = FakeStudyingRepository().apply { studyingUsersResult = Result.Success(listOf(ghost) + active) }

        val result = GetStudyingUsersUseCase(repository) { now }("중등")

        assertTrue(result is Result.Success)
        val users = (result as Result.Success).data
        assertEquals(MORE_DISPLAY_COUNT, users.size)
        assertEquals((1..20).map { "u$it" }, users.map { it.uid })
        assertEquals(listOf("중등" to ObserveStudyingUsersUseCase.queryLimitFor(MORE_DISPLAY_COUNT)), repository.fetchedStudyingUserQueries)
    }

    @Test
    fun `passes failure through`() = runTest {
        val repository = FakeStudyingRepository().apply { studyingUsersResult = Result.Failure(AppError.Network()) }

        val result = GetStudyingUsersUseCase(repository) { now }("중등")

        assertEquals(Result.Failure(AppError.Network()), result)
    }
}
