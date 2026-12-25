package com.a32b.plant.data.firestore

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [resubscribeOnError] 검증 (#943)
 *
 * JVM 유닛 테스트에서는 FirebaseFirestoreException(PERMISSION_DENIED)을 만들 수 없어
 * (Code enum 초기화가 android.util.SparseArray를 씀, AppConfigRepositoryImplTest 주석 참고)
 * 다른 예외로 "다시 구독할 오류"를 대신한다. PERMISSION_DENIED 판별과 로그인 확인은 StudyingRepositoryImpl의 조건이다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ListenerResubscribeTest {

    private class Denied : RuntimeException("PERMISSION_DENIED")
    private class OtherError : RuntimeException("FAILED_PRECONDITION")

    /** 구독할 때마다 [failures]의 앞에서 하나씩 꺼내, 값 하나를 보낸 뒤 그 예외로 끊긴다. 남은 게 없으면 값만 보내고 끝난다 */
    private fun listener(failures: MutableList<Throwable>, subscribeTimes: MutableList<Long>, now: () -> Long) = flow {
        subscribeTimes += now()
        emit(subscribeTimes.size)
        failures.removeFirstOrNull()?.let { throw it }
    }

    @Test
    fun `delay doubles from 5 seconds and stops at 5 minutes`() {
        assertEquals(listOf(5L, 10L, 20L, 40L, 80L, 160L, 300L, 300L).map { it * 1000 },
            (0L..7L).map { resubscribeDelayMs(it) })
        assertEquals(RESUBSCRIBE_MAX_DELAY_MS, resubscribeDelayMs(Long.MAX_VALUE))
    }

    @Test
    fun `denied listener resubscribes after growing delays and keeps emitting`() = runTest {
        val subscribeTimes = mutableListOf<Long>()
        val failures = mutableListOf<Throwable>(Denied(), Denied(), Denied())
        val waits = mutableListOf<Long>()

        val values = listener(failures, subscribeTimes) { currentTime }
            .resubscribeOnError(shouldResubscribe = { it is Denied }, onWait = { _, ms -> waits += ms })
            .toList()

        assertEquals(listOf(1, 2, 3, 4), values)
        assertEquals(listOf(5_000L, 10_000L, 20_000L), waits)
        assertEquals(listOf(0L, 5_000L, 15_000L, 35_000L), subscribeTimes)
    }

    @Test
    fun `listener without error subscribes once and never waits`() = runTest {
        val subscribeTimes = mutableListOf<Long>()
        val waits = mutableListOf<Long>()

        val values = listener(mutableListOf(), subscribeTimes) { currentTime }
            .resubscribeOnError(shouldResubscribe = { true }, onWait = { _, ms -> waits += ms })
            .toList()

        assertEquals(listOf(1), values)
        assertTrue(waits.isEmpty())
        assertEquals(listOf(0L), subscribeTimes)
    }

    @Test
    fun `keeps denying stops after max attempts and passes the error down`() = runTest {
        val subscribeTimes = mutableListOf<Long>()
        val waits = mutableListOf<Long>()
        // 상한보다 하나 더 많이 거부 → 마지막 거부는 다시 구독하지 않고 내려간다
        val failures = MutableList<Throwable>(RESUBSCRIBE_MAX_ATTEMPTS + 1) { Denied() }
        val last = failures.last()
        var caught: Throwable? = null

        listener(failures, subscribeTimes) { currentTime }
            .resubscribeOnError(shouldResubscribe = { it is Denied }, onWait = { _, ms -> waits += ms })
            .catch { caught = it }
            .toList()

        assertEquals(listOf(5L, 10L, 20L, 40L, 80L, 160L, 300L).map { it * 1000 }, waits)
        assertEquals(RESUBSCRIBE_MAX_ATTEMPTS + 1, subscribeTimes.size)
        assertEquals(615_000L, subscribeTimes.last())
        assertSame(last, caught)
    }

    @Test
    fun `error that should not resubscribe is passed down without waiting`() = runTest {
        val subscribeTimes = mutableListOf<Long>()
        val error = OtherError()
        var caught: Throwable? = null

        val values = listener(mutableListOf(error), subscribeTimes) { currentTime }
            .resubscribeOnError(shouldResubscribe = { it is Denied })
            .catch { caught = it }
            .toList()

        assertEquals(listOf(1), values)
        assertSame(error, caught)
        assertEquals(listOf(0L), subscribeTimes)
    }

    @Test
    fun `signed out before denial does not resubscribe`() = runTest {
        val subscribeTimes = mutableListOf<Long>()
        val waits = mutableListOf<Long>()
        var caught: Throwable? = null
        val signedIn = false

        listener(mutableListOf(Denied()), subscribeTimes) { currentTime }
            .resubscribeOnError(shouldResubscribe = { it is Denied && signedIn }, onWait = { _, ms -> waits += ms })
            .catch { caught = it }
            .toList()

        assertTrue(caught is Denied)
        assertTrue(waits.isEmpty())
        assertEquals(1, subscribeTimes.size)
    }

    @Test
    fun `signing out while waiting stops without resubscribing`() = runTest {
        val subscribeTimes = mutableListOf<Long>()
        var signedIn = true
        var caught: Throwable? = null

        val job = launch {
            listener(mutableListOf(Denied()), subscribeTimes) { currentTime }
                .resubscribeOnError(shouldResubscribe = { it is Denied && signedIn })
                .catch { caught = it }
                .toList()
        }
        runCurrent()
        assertEquals(1, subscribeTimes.size)

        // 첫 대기(5초) 중 로그아웃
        advanceTimeBy(1_000)
        signedIn = false
        advanceTimeBy(10_000)
        job.join()

        assertTrue(caught is Denied)
        assertEquals(1, subscribeTimes.size)
    }

    @Test
    fun `cancelling while waiting stops without resubscribing`() = runTest {
        val subscribeTimes = mutableListOf<Long>()

        val job = launch {
            listener(mutableListOf(Denied()), subscribeTimes) { currentTime }
                .resubscribeOnError(shouldResubscribe = { it is Denied })
                .toList()
        }
        advanceTimeBy(1_000)
        job.cancel()
        advanceTimeBy(60_000)

        assertTrue(job.isCancelled)
        assertEquals(1, subscribeTimes.size)
    }
}
