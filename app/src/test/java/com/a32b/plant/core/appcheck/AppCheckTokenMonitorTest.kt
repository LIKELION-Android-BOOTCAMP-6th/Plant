package com.a32b.plant.core.appcheck

import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_KIND
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_MESSAGE
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_SINCE_SUCCESS_MIN
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_STREAK_COUNT
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_STREAK_MIN
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_TRIGGER
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.MIN_REPORT_INTERVAL_MS
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** App Check 토큰 발급 실패 기록 (#920): 성공은 남기지 않고, 실패는 사유·조건과 함께 남기되 같은 사유는 간격을 둔다 */
class AppCheckTokenMonitorTest {

    private val source = FakeSource()
    private val reporter = RecordingReporter()
    private var now = 0L
    private val monitor = AppCheckTokenMonitor(
        source = source,
        reporter = reporter,
        deviceState = object : AppCheckDeviceStateReader {
            override fun read() = mapOf("appcheck_screen_on" to "false")
        },
        clock = { now },
    )

    @Test
    fun 발급이_성공하면_남기지_않는다() = runTest {
        source.failure = null

        monitor.check(AppCheckTrigger.APP_START)

        assertTrue(reporter.reports.isEmpty())
    }

    @Test
    fun 발급이_실패하면_사유와_조건을_남긴다() = runTest {
        source.failure = FORBIDDEN

        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        val (kind, keys) = reporter.reports.single()
        assertEquals("http_403", kind)
        assertEquals("http_403", keys[KEY_KIND])
        assertEquals("studying_timer", keys[KEY_TRIGGER])
        assertEquals("none", keys[KEY_SINCE_SUCCESS_MIN])
        assertEquals("1", keys[KEY_STREAK_COUNT])
        assertEquals("false", keys["appcheck_screen_on"])
    }

    @Test
    fun 같은_사유가_간격_안에_이어지면_한_번만_남긴다() = runTest {
        source.failure = FORBIDDEN

        monitor.check(AppCheckTrigger.STUDYING_TIMER)
        now += MIN_REPORT_INTERVAL_MS - 1
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        assertEquals(1, reporter.reports.size)
    }

    @Test
    fun 같은_사유라도_간격이_지나면_다시_남기고_연속_실패_시간과_횟수를_함께_남긴다() = runTest {
        source.failure = FORBIDDEN

        monitor.check(AppCheckTrigger.STUDYING_TIMER)
        now += 5 * MINUTE
        monitor.check(AppCheckTrigger.STUDYING_TIMER)
        now += 5 * MINUTE
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        assertEquals(2, reporter.reports.size)
        val keys = reporter.reports.last().second
        assertEquals("10", keys[KEY_STREAK_MIN])
        assertEquals("3", keys[KEY_STREAK_COUNT])
    }

    @Test
    fun 사유가_바뀌면_간격_안이어도_남긴다() = runTest {
        source.failure = FORBIDDEN
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        now += MINUTE
        source.failure = TOO_MANY_ATTEMPTS
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        assertEquals(listOf("http_403", "too_many_attempts"), reporter.reports.map { it.first })
    }

    @Test
    fun 성공_뒤의_실패는_마지막_성공_뒤_지난_시간을_남기고_연속_실패를_새로_센다() = runTest {
        source.failure = FORBIDDEN
        monitor.check(AppCheckTrigger.APP_START)
        now += MINUTE
        source.failure = null
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        now += 55 * MINUTE
        source.failure = FORBIDDEN
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        // 앞 실패와 같은 사유이고 간격(10분)도 지났지만, 성공으로 끊긴 뒤라 간격과 무관하게 남는다
        assertEquals(2, reporter.reports.size)
        val keys = reporter.reports.last().second
        assertEquals("55", keys[KEY_SINCE_SUCCESS_MIN])
        assertEquals("0", keys[KEY_STREAK_MIN])
        assertEquals("1", keys[KEY_STREAK_COUNT])
    }

    @Test
    fun 성공으로_끊긴_뒤에는_간격_안이어도_다시_남긴다() = runTest {
        source.failure = FORBIDDEN
        monitor.check(AppCheckTrigger.STUDYING_TIMER)
        now += MINUTE
        source.failure = null
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        now += MINUTE
        source.failure = FORBIDDEN
        monitor.check(AppCheckTrigger.STUDYING_TIMER)

        assertEquals(2, reporter.reports.size)
    }

    @Test
    fun 사유_분류() {
        assertEquals("http_403", AppCheckTokenMonitor.classify(FORBIDDEN))
        assertEquals("too_many_attempts", AppCheckTokenMonitor.classify(TOO_MANY_ATTEMPTS))
        assertEquals("no_provider", AppCheckTokenMonitor.classify(failure("No AppCheckProvider installed.")))
        // Play Integrity 단계 오류는 HTTP 코드가 없고 Google Play 서비스 상태 코드로 온다
        assertEquals("play_-8", AppCheckTokenMonitor.classify(failure("-8: Integrity API error (-8)", apiStatusCode = -8)))
        assertEquals("other", AppCheckTokenMonitor.classify(failure("Unable to resolve host")))
    }

    @Test
    fun 기록할_문구에서_key_값을_가리고_길이를_줄인다() = runTest {
        source.failure = failure("failed https://example.com/v1/x?key=SECRETVALUE&alt=json " + "a".repeat(500))

        monitor.check(AppCheckTrigger.APP_START)

        val message = reporter.reports.single().second.getValue(KEY_MESSAGE)
        assertFalse(message.contains("SECRETVALUE"))
        assertTrue(message.contains("key=***&alt=json"))
        assertEquals(300, message.length)
    }

    private class FakeSource : AppCheckTokenSource {
        var failure: AppCheckTokenFailure? = null
        override suspend fun fetchFailure() = failure
    }

    private class RecordingReporter : AppCheckFailureReporter {
        val reports = mutableListOf<Pair<String, Map<String, String>>>()
        override fun report(kind: String, keys: Map<String, String>) {
            reports += kind to keys
        }
    }

    private companion object {
        const val MINUTE = 60_000L

        fun failure(message: String, apiStatusCode: Int? = null) =
            AppCheckTokenFailure("com.google.firebase.FirebaseException", message, apiStatusCode)

        val FORBIDDEN = failure("Error returned from API. code: 403 body: App attestation failed.")
        val TOO_MANY_ATTEMPTS = failure("Too many attempts.")
    }
}
