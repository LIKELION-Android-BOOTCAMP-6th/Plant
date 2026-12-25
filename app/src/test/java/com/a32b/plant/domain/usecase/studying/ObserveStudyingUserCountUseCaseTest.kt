package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUserCountUseCase.Companion.MIN_RECOUNT_GAP_MS
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase.Companion.REFILTER_INTERVAL_MS
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase.Companion.STALE_THRESHOLD_MS
import com.a32b.plant.fake.FakeStudyingRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 같은 분류 전체 인원 (#893): 기준 시각, max(센 값, 목록 인원), 실패 시 마지막 값, 다시 세는 시점
 * 목록은 [MutableSharedFlow]로 직접 보낸다 (실제로는 ObserveStudyingUsersUseCase가 1분 주기 신호와 구독 갱신 때 보냄)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveStudyingUserCountUseCaseTest {

    private val now = 1_000_000_000L

    private fun user(uid: String) = StudyingUser(uid, "nick-$uid", "", "중등", 0L, now)

    private class Harness(
        val repository: FakeStudyingRepository,
        val visible: MutableSharedFlow<List<StudyingUser>>,
        val emitted: MutableList<Int?>
    )

    private fun TestScope.start(tag: String = "중등", vararg counts: Result<Long>): Harness {
        val repository = FakeStudyingRepository().apply { countResults.addAll(counts) }
        val visible = MutableSharedFlow<List<StudyingUser>>()
        val emitted = mutableListOf<Int?>()
        val useCase = ObserveStudyingUserCountUseCase(repository) { now + testScheduler.currentTime }
        backgroundScope.launch { useCase(tag, visible).toList(emitted) }
        runCurrent()
        return Harness(repository, visible, emitted)
    }

    @Test
    fun `counts documents updated after now minus stale threshold`() = runTest {
        val h = start(counts = arrayOf(Result.Success(7L)))
        h.visible.emit(listOf(user("a")))
        runCurrent()

        assertEquals(listOf("중등" to now - STALE_THRESHOLD_MS), h.repository.countQueries)
        assertEquals(listOf<Int?>(7), h.emitted)
    }

    @Test
    fun `shows list size when count is smaller than list`() = runTest {
        // 방금 쓴 내 문서가 아직 서버에 없으면 센 값이 목록보다 작을 수 있다
        val h = start(counts = arrayOf(Result.Success(1L)))
        h.visible.emit(listOf(user("a"), user("b"), user("c")))
        runCurrent()

        assertEquals(listOf<Int?>(3), h.emitted)
    }

    @Test
    fun `null until first success`() = runTest {
        val h = start(counts = arrayOf(Result.Failure(AppError.Network())))
        h.visible.emit(listOf(user("a")))
        runCurrent()

        assertEquals(listOf<Int?>(null), h.emitted)
    }

    @Test
    fun `keeps last successful count after failure`() = runTest {
        val h = start(counts = arrayOf(Result.Success(9L), Result.Failure(AppError.Network())))
        h.visible.emit(listOf(user("a")))
        runCurrent()
        h.visible.emit(listOf(user("b")))   // 사람이 바뀜 → 다시 셈 → 실패
        runCurrent()

        assertEquals(2, h.repository.countQueries.size)
        assertEquals(listOf<Int?>(9, 9), h.emitted)
    }

    @Test
    fun `does not recount when only times change within min gap`() = runTest {
        // 학습 시간·updatedAt만 바뀐 같은 사람들이면 최소 간격 전에는 다시 세지 않는다 (읽기 비용)
        val h = start(counts = arrayOf(Result.Success(4L)))
        h.visible.emit(listOf(user("a"), user("b")))
        runCurrent()
        advanceTimeBy(MIN_RECOUNT_GAP_MS - 1)
        h.visible.emit(listOf(user("b"), user("a")))   // 순서만 바뀜
        runCurrent()

        assertEquals(1, h.repository.countQueries.size)
        assertEquals(listOf<Int?>(4, 4), h.emitted)
    }

    @Test
    fun `recounts after min gap with same people`() = runTest {
        val h = start(counts = arrayOf(Result.Success(4L), Result.Success(6L)))
        h.visible.emit(listOf(user("a")))
        runCurrent()
        advanceTimeBy(MIN_RECOUNT_GAP_MS)
        h.visible.emit(listOf(user("a")))
        runCurrent()

        assertEquals(
            listOf("중등" to now - STALE_THRESHOLD_MS, "중등" to now + MIN_RECOUNT_GAP_MS - STALE_THRESHOLD_MS),
            h.repository.countQueries
        )
        assertEquals(listOf<Int?>(4, 6), h.emitted)
    }

    @Test
    fun `recounts on next refilter tick that comes slightly less than interval after count`() = runTest {
        // 첫 목록(구독 결과)은 주기 신호보다 늦게 오므로, 다음 주기 신호는 센 뒤 1분이 조금 안 돼서 온다.
        // 이때 건너뛰면 2분 가까이 인원 수가 그대로다 (#893 실기기에서 6명 → 7명이 약 2분 걸림)
        val h = start(counts = arrayOf(Result.Success(4L), Result.Success(6L)))
        h.visible.emit(listOf(user("a")))
        runCurrent()
        advanceTimeBy(REFILTER_INTERVAL_MS - 500)
        h.visible.emit(listOf(user("a")))
        runCurrent()

        assertEquals(2, h.repository.countQueries.size)
        assertEquals(listOf<Int?>(4, 6), h.emitted)
    }

    @Test
    fun `recounts when visible people change`() = runTest {
        val h = start(counts = arrayOf(Result.Success(4L), Result.Success(5L)))
        h.visible.emit(listOf(user("a")))
        runCurrent()
        h.visible.emit(listOf(user("a"), user("b")))
        runCurrent()

        assertEquals(2, h.repository.countQueries.size)
        assertEquals(listOf<Int?>(4, 5), h.emitted)
    }

    @Test
    fun `does not count blank category`() = runTest {
        val h = start(tag = "")
        h.visible.emit(listOf(user("a")))
        runCurrent()

        assertEquals(emptyList<Pair<String, Long>>(), h.repository.countQueries)
        assertNull(h.emitted.single())
    }
}
