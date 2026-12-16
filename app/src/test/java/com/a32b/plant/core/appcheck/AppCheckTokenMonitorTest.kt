package com.a32b.plant.core.appcheck

import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_KIND
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_MESSAGE
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_SINCE_SUCCESS_MIN
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_STREAK_COUNT
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.KEY_STREAK_MIN
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor.Companion.REPEAT_INTERVAL_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** App Check 토큰 발급 실패 기록 (#920): 성공은 남기지 않고, 실패는 사유·조건과 함께 남기되 같은 사유는 간격을 둔다 */
class AppCheckTokenMonitorTest {

    private val reporter = RecordingReporter()
    private val deviceState = FakeDeviceState()
    private var now = 0L
    private val monitor = AppCheckTokenMonitor(reporter, deviceState, clock = { now })

    @Test
    fun 발급이_성공하면_남기지_않는다() {
        monitor.onTokenResult(null)

        assertTrue(reporter.reports.isEmpty())
    }

    @Test
    fun 발급이_실패하면_사유와_조건을_남긴다() {
        monitor.onTokenResult(FORBIDDEN)

        val (kind, keys) = reporter.reports.single()
        assertEquals("http_403", kind)
        assertEquals("http_403", keys[KEY_KIND])
        assertEquals("none", keys[KEY_SINCE_SUCCESS_MIN])
        assertEquals("1", keys[KEY_STREAK_COUNT])
        assertEquals("false", keys["appcheck_screen_on"])
    }

    @Test
    fun 같은_사유가_간격_안에_이어지면_한_번만_남긴다() {
        monitor.onTokenResult(FORBIDDEN)
        now += REPEAT_INTERVAL_MS - 1
        monitor.onTokenResult(FORBIDDEN)

        assertEquals(1, reporter.reports.size)
    }

    @Test
    fun 같은_사유라도_간격이_지나면_다시_남기고_연속_실패_시간과_횟수를_함께_남긴다() {
        monitor.onTokenResult(FORBIDDEN)
        now += 10 * MINUTE
        monitor.onTokenResult(FORBIDDEN)
        now += 20 * MINUTE
        monitor.onTokenResult(FORBIDDEN)

        assertEquals(2, reporter.reports.size)
        val keys = reporter.reports.last().second
        assertEquals("30", keys[KEY_STREAK_MIN])
        assertEquals("3", keys[KEY_STREAK_COUNT])
    }

    @Test
    fun 연속_실패에서_처음_나온_사유는_간격_안이어도_남긴다() {
        monitor.onTokenResult(FORBIDDEN)
        now += MINUTE
        monitor.onTokenResult(TOO_MANY_ATTEMPTS)

        assertEquals(listOf("http_403", "too_many_attempts"), reporter.reports.map { it.first })
    }

    @Test
    fun 두_사유가_번갈아_나와도_간격_안에는_사유마다_한_번만_남긴다() {
        monitor.onTokenResult(FORBIDDEN)
        repeat(5) {
            now += MINUTE
            monitor.onTokenResult(TOO_MANY_ATTEMPTS)
            now += MINUTE
            monitor.onTokenResult(FORBIDDEN)
        }

        assertEquals(listOf("http_403", "too_many_attempts"), reporter.reports.map { it.first })
    }

    @Test
    fun 성공_뒤의_실패는_마지막_성공_뒤_지난_시간을_남기고_연속_실패를_새로_센다() {
        monitor.onTokenResult(FORBIDDEN)
        now += MINUTE
        monitor.onTokenResult(null)
        now += 55 * MINUTE
        monitor.onTokenResult(FORBIDDEN)

        val keys = reporter.reports.last().second
        assertEquals("55", keys[KEY_SINCE_SUCCESS_MIN])
        assertEquals("0", keys[KEY_STREAK_MIN])
        assertEquals("1", keys[KEY_STREAK_COUNT])
    }

    @Test
    fun 성공으로_끊긴_뒤에는_같은_사유가_간격_안이어도_다시_남긴다() {
        monitor.onTokenResult(FORBIDDEN)
        now += MINUTE
        monitor.onTokenResult(null)
        now += MINUTE
        monitor.onTokenResult(FORBIDDEN)

        assertEquals(2, reporter.reports.size)
    }

    @Test
    fun 사유_분류() {
        assertEquals("http_403", AppCheckTokenMonitor.classify(FORBIDDEN))
        assertEquals("too_many_attempts", AppCheckTokenMonitor.classify(TOO_MANY_ATTEMPTS))
        // Play Integrity 단계 오류는 HTTP 코드가 없고 Google Play 서비스 상태 코드로 온다
        assertEquals("play_-8", AppCheckTokenMonitor.classify(failure("-8: Integrity API error (-8)", apiStatusCode = -8)))
        assertEquals("other", AppCheckTokenMonitor.classify(failure("Unable to resolve host")))
        // 서버 응답 문구에 같은 말이 있어도 서버가 답한 것이므로 HTTP 오류로 분류한다
        assertEquals(
            "http_429",
            AppCheckTokenMonitor.classify(failure("Error returned from API. code: 429 body: Too many attempts.")),
        )
    }

    @Test
    fun 기록할_문구에서_key_값을_가리고_길이를_줄인다() {
        monitor.onTokenResult(failure("failed https://example.com/v1/x?key=SECRETVALUE&alt=json " + "a".repeat(500)))

        val message = reporter.reports.single().second.getValue(KEY_MESSAGE)
        assertFalse(message.contains("SECRETVALUE"))
        assertTrue(message.contains("key=***&alt=json"))
        assertEquals(300, message.length)
    }

    @Test
    fun 기기_상태를_못_읽어도_사유는_남긴다() {
        deviceState.error = SecurityException("denied")

        monitor.onTokenResult(FORBIDDEN)

        val keys = reporter.reports.single().second
        assertEquals("http_403", keys[KEY_KIND])
        assertFalse(keys.containsKey("appcheck_screen_on"))
    }

    @Test
    fun 기록이_실패해도_예외를_밖으로_내보내지_않는다() {
        reporter.error = IllegalStateException("crashlytics not ready")

        monitor.onTokenResult(FORBIDDEN)

        assertTrue(reporter.reports.isEmpty())
    }

    private class FakeDeviceState : AppCheckDeviceStateReader {
        var error: RuntimeException? = null
        override fun read(): Map<String, String> {
            error?.let { throw it }
            return mapOf("appcheck_screen_on" to "false")
        }
    }

    private class RecordingReporter : AppCheckFailureReporter {
        var error: RuntimeException? = null
        val reports = mutableListOf<Pair<String, Map<String, String>>>()
        override fun report(kind: String, keys: Map<String, String>) {
            error?.let { throw it }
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
