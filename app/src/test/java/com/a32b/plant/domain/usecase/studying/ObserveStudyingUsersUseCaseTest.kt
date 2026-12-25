package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.StudyingUsersSnapshot
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase.Companion.REFILTER_INTERVAL_MS
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase.Companion.STALE_THRESHOLD_MS
import com.a32b.plant.fake.FakeStudyingRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 공부 중 목록에서 유령(강제 종료로 남은 문서) 숨김 (#618)
 * - updatedAt이 기준 시간보다 오래됐거나 없으면 빼고, 남은 사람 중 앞에서 limit명만 보낸다 (이 테스트는 3명)
 * - 리스너가 다시 불리지 않아도 주기마다 다시 걸러 유령이 사라진다
 * - 보이는 학습 시간은 마지막 갱신 뒤 지난 시간을 더한 값이고, 그 값으로 다시 정렬한다 (#615)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveStudyingUsersUseCaseTest {

    private val now = 1_000_000_000L

    // 거르기·자르기를 확인하는 개수 (화면 개수와 별개로 테스트 데이터를 짧게 두려고 3명)
    private val limit = 3

    private fun user(uid: String, updatedAt: Long?, studyingTime: Long = 0L) =
        StudyingUser(uid, "nick-$uid", "", "tag", studyingTime, updatedAt)

    private fun uids(users: List<StudyingUser>) = users.map { it.uid }

    // --- 거르기 (filterActive) ---

    @Test
    fun `keeps users updated within threshold`() {
        // 순서는 보정 후 학습 시간 기준이라(#615), a가 보정 후에도 앞서도록 저장된 학습 시간을 준다
        val users = listOf(user("a", now, STALE_THRESHOLD_MS), user("b", now - STALE_THRESHOLD_MS + 1))
        assertEquals(listOf("a", "b"), uids(ObserveStudyingUsersUseCase.filterActive(users, now, limit)))
    }

    @Test
    fun `drops users at or over threshold`() {
        val users = listOf(user("a", now - STALE_THRESHOLD_MS), user("b", now - STALE_THRESHOLD_MS * 2))
        assertEquals(emptyList<String>(), uids(ObserveStudyingUsersUseCase.filterActive(users, now, limit)))
    }

    @Test
    fun `drops users without updatedAt`() {
        val users = listOf(user("a", null), user("b", now))
        assertEquals(listOf("b"), uids(ObserveStudyingUsersUseCase.filterActive(users, now, limit)))
    }

    @Test
    fun `keeps users whose updatedAt is in the future (device clock behind server)`() {
        val users = listOf(user("a", now + 5 * 60 * 1000L))
        assertEquals(listOf("a"), uids(ObserveStudyingUsersUseCase.filterActive(users, now, limit)))
    }

    @Test
    fun `ghost in top 3 is replaced by next active user and order is kept`() {
        // 쿼리 결과는 학습 시간 내림차순 — 유령이 1, 3번째를 차지해도 실제 공부 중인 3명이 순서대로 남는다
        val users = listOf(
            user("ghost1", now - STALE_THRESHOLD_MS * 2, 500),
            user("a", now, 400),
            user("ghost2", null, 300),
            user("b", now, 200),
            user("c", now, 100),
            user("d", now, 50)
        )
        assertEquals(listOf("a", "b", "c"), uids(ObserveStudyingUsersUseCase.filterActive(users, now, limit)))
    }

    @Test
    fun `empty list stays empty`() {
        assertEquals(emptyList<StudyingUser>(), ObserveStudyingUsersUseCase.filterActive(emptyList(), now, limit))
    }

    // --- 보이는 학습 시간 보정 (#615) ---

    private val minute = 60 * 1000L

    @Test
    fun `adds time passed since last update to studyingTime`() {
        val users = listOf(user("a", now - 7 * minute, 30 * minute))
        assertEquals(listOf(37 * minute), ObserveStudyingUsersUseCase.filterActive(users, now, limit).map { it.studyingTime })
    }

    @Test
    fun `does not add time when updatedAt is in the future (device clock behind server)`() {
        val users = listOf(user("a", now + 5 * minute, 30 * minute))
        assertEquals(listOf(30 * minute), ObserveStudyingUsersUseCase.filterActive(users, now, limit).map { it.studyingTime })
    }

    @Test
    fun `shown time does not exceed max session time`() {
        val users = listOf(user("a", now - 9 * minute, StudyLog.MAX_STUDYING_TIME_MS - minute))
        assertEquals(
            listOf(StudyLog.MAX_STUDYING_TIME_MS),
            ObserveStudyingUsersUseCase.filterActive(users, now, limit).map { it.studyingTime }
        )
    }

    @Test
    fun `sorts by corrected time before taking top 3`() {
        // 쿼리는 저장된 값 기준 내림차순 — d는 저장된 값이 가장 작지만 오래전에 갱신돼 보정 후 가장 길다
        val users = listOf(
            user("a", now, 40 * minute),
            user("b", now, 35 * minute),
            user("c", now, 30 * minute),
            user("d", now - 20 * minute, 25 * minute)
        )
        val result = ObserveStudyingUsersUseCase.filterActive(users, now, limit)
        assertEquals(listOf("d", "a", "b"), uids(result))
        assertEquals(listOf(45 * minute, 40 * minute, 35 * minute), result.map { it.studyingTime })
    }

    // --- 구독 (invoke) ---

    private fun TestScope.createUseCase(source: MutableStateFlow<List<StudyingUser>>) =
        ObserveStudyingUsersUseCase(FakeStudyingRepository(studyingUsers = source)) { now + testScheduler.currentTime }

    @Test
    fun `refilters periodically so ghost disappears without new snapshot`() = runTest {
        // 마지막 갱신이 기준 시간 1분 전 — 지금은 보이고, 리스너가 다시 불리지 않아도 1분 뒤 다시 걸러 사라져야 한다
        val source = MutableStateFlow(listOf(user("ghost", now - STALE_THRESHOLD_MS + REFILTER_INTERVAL_MS), user("a", now + 10 * 60 * 1000L)))
        val emitted = mutableListOf<List<StudyingUser>>()
        val job = launch { createUseCase(source)("tag", limit).map { it.users }.toList(emitted) }

        runCurrent()
        assertEquals(listOf("ghost", "a"), uids(emitted.last()))

        advanceTimeBy(REFILTER_INTERVAL_MS)
        runCurrent()
        assertEquals(listOf("a"), uids(emitted.last()))
        job.cancel()
    }

    @Test
    fun `shown time grows on each refilter without new snapshot`() = runTest {
        // 갱신은 10분마다라 그 사이 리스너가 다시 불리지 않아도, 다시 거를 때마다 보이는 시간이 늘어나야 한다
        val source = MutableStateFlow(listOf(user("a", now, 30 * minute)))
        val emitted = mutableListOf<List<StudyingUser>>()
        val job = launch { createUseCase(source)("tag", limit).map { it.users }.toList(emitted) }

        runCurrent()
        assertEquals(30 * minute, emitted.last().single().studyingTime)

        advanceTimeBy(REFILTER_INTERVAL_MS)
        runCurrent()
        assertEquals(30 * minute + REFILTER_INTERVAL_MS, emitted.last().single().studyingTime)
        job.cancel()
    }

    @Test
    fun `서버에서 확인한 목록인지는 거른 뒤에도 그대로 전달한다`() = runTest {
        // 캐시 목록이 유령을 걸러 비어도 "서버에서 확인한 빈 목록"으로 바뀌면 안 된다 (#1028)
        val source = MutableStateFlow(StudyingUsersSnapshot(listOf(user("ghost", null)), isFromServer = false))
        val repository = FakeStudyingRepository().apply { studyingUsersSnapshots = source }
        val emitted = mutableListOf<StudyingUsersSnapshot>()
        val job = launch { ObserveStudyingUsersUseCase(repository) { now }("tag", limit).toList(emitted) }
        runCurrent()
        assertEquals(StudyingUsersSnapshot(emptyList(), isFromServer = false), emitted.last())

        source.value = source.value.copy(isFromServer = true)
        runCurrent()
        assertEquals(StudyingUsersSnapshot(emptyList(), isFromServer = true), emitted.last())
        job.cancel()
    }

    @Test
    fun `new snapshot is filtered immediately`() = runTest {
        val source = MutableStateFlow(listOf(user("a", now)))
        val emitted = mutableListOf<List<StudyingUser>>()
        val job = launch { createUseCase(source)("tag", limit).map { it.users }.toList(emitted) }
        runCurrent()

        source.value = listOf(user("old", null), user("b", now))
        runCurrent()
        assertEquals(listOf("b"), uids(emitted.last()))
        job.cancel()
    }

    @Test
    fun `asks repository for limit plus ghost margin`() = runTest {
        // 유령을 걸러낸 뒤에도 limit명이 남도록 넉넉하게 요청한다 (#618, #893)
        val repository = FakeStudyingRepository(studyingUsers = MutableStateFlow(emptyList()))
        val job = launch { ObserveStudyingUsersUseCase(repository) { now }("고등·입시", 6).toList(mutableListOf()) }
        runCurrent()
        assertEquals(listOf("고등·입시" to ObserveStudyingUsersUseCase.queryLimitFor(6)), repository.observedStudyingUserQueries)
        assertEquals(13, ObserveStudyingUsersUseCase.queryLimitFor(6))
        job.cancel()
    }

    @Test
    fun `keeps refiltering last list after source completes`() = runTest {
        // Repository의 catch가 구독 에러 뒤 Flow를 끝내도, 마지막 목록의 유령은 주기마다 계속 사라져야 한다
        val source = flow { emit(listOf(user("ghost", now - STALE_THRESHOLD_MS + REFILTER_INTERVAL_MS))) }
        val useCase = ObserveStudyingUsersUseCase(FakeStudyingRepository(studyingUsers = source)) { now + testScheduler.currentTime }
        val emitted = mutableListOf<List<StudyingUser>>()
        val job = launch { useCase("tag", limit).map { it.users }.toList(emitted) }

        runCurrent()
        assertEquals(listOf("ghost"), uids(emitted.last()))
        advanceTimeBy(REFILTER_INTERVAL_MS)
        runCurrent()
        assertEquals(emptyList<String>(), uids(emitted.last()))
        job.cancel()
    }
}
