package com.a32b.plant.core.appcheck

import com.a32b.plant.core.util.safeRunCatching
import javax.inject.Inject
import javax.inject.Singleton

/** 토큰 발급 실패 한 건 — SDK 예외에서 진단에 필요한 것만 꺼낸 값 */
data class AppCheckTokenFailure(
    val exceptionClass: String,
    val message: String,
    // 예외 사슬에 Google Play 서비스 오류(ApiException)가 있으면 그 상태 코드 (Play Integrity 오류 코드)
    val apiStatusCode: Int?,
)

interface AppCheckFailureReporter {
    fun report(kind: String, keys: Map<String, String>)
}

/** 실패 시점의 기기 상태 (화면 켜짐, 앱이 화면에 있는지, 네트워크 등) */
interface AppCheckDeviceStateReader {
    fun read(): Map<String, String>
}

/** 기기가 켜진 뒤 흐른 시간 (잠든 시간 포함) — 테스트에서 바꿔 끼우려고 분리 */
fun interface AppCheckClock {
    fun nowMs(): Long
}

/**
 * App Check 토큰 발급 실패를 Crashlytics 비치명 오류로 남기는 진단 도구 (#920)
 *
 * 운영 Firestore 지표의 INVALID 요청 원인을 찾으려고, 발급 실패 사유와 그때의 기기 상태를 받아 본다.
 * 발급 결과는 [AppCheckTokenObserver]가 넘겨준다. 여기서는 기록만 하고 발급에는 관여하지 않는다.
 */
@Singleton
class AppCheckTokenMonitor @Inject constructor(
    private val reporter: AppCheckFailureReporter,
    private val deviceState: AppCheckDeviceStateReader,
    private val clock: AppCheckClock,
) {
    private var lastSuccessMs: Long? = null
    // 연속 실패의 시작 시각과 횟수, 사유별 마지막 기록 시각 — 성공하면 초기화
    private var streakStartMs: Long? = null
    private var streakCount = 0
    private val lastReportMsByKind = mutableMapOf<String, Long>()

    /**
     * 발급 시도 한 번의 결과를 받는다. [failure]가 null이면 성공
     * 진단 때문에 앱이 죽지 않도록 여기서 난 예외는 밖으로 내보내지 않는다
     */
    @Synchronized
    fun onTokenResult(failure: AppCheckTokenFailure?) {
        safeRunCatching { handle(failure) }
    }

    private fun handle(failure: AppCheckTokenFailure?) {
        val now = clock.nowMs()
        if (failure == null) {
            lastSuccessMs = now
            streakStartMs = null
            streakCount = 0
            lastReportMsByKind.clear()
            return
        }
        val streakStart = streakStartMs ?: now.also { streakStartMs = it }
        streakCount++
        val kind = classify(failure)
        // 연속 실패 안에서 사유마다 처음 한 번, 그 뒤로는 간격을 두고 남긴다
        // Crashlytics는 세션당 비치명 오류를 8건(기본값)만 두고 오래된 것부터 지우므로 덮어쓰이는 속도를 늦춘다
        val lastReportMs = lastReportMsByKind[kind]
        if (lastReportMs != null && now - lastReportMs < REPEAT_INTERVAL_MS) return
        lastReportMsByKind[kind] = now
        // 기기 상태를 못 읽어도 사유는 남긴다
        val state = safeRunCatching { deviceState.read() }.getOrDefault(emptyMap())
        reporter.report(
            kind,
            mapOf(
                KEY_KIND to kind,
                KEY_EXCEPTION to failure.exceptionClass,
                KEY_MESSAGE to sanitize(failure.message),
                KEY_SINCE_SUCCESS_MIN to (lastSuccessMs?.let { ((now - it) / MINUTE_MS).toString() } ?: NONE),
                KEY_STREAK_MIN to ((now - streakStart) / MINUTE_MS).toString(),
                KEY_STREAK_COUNT to streakCount.toString(),
            ) + state,
        )
    }

    companion object {
        const val REPEAT_INTERVAL_MS = 30 * 60_000L
        private const val MINUTE_MS = 60_000L
        private const val MAX_MESSAGE_LENGTH = 300
        const val NONE = "none"

        const val KEY_KIND = "appcheck_kind"
        const val KEY_EXCEPTION = "appcheck_exception"
        const val KEY_MESSAGE = "appcheck_message"
        // 이 프로세스에서 마지막으로 발급에 성공한 뒤 지난 분 (성공한 적이 없으면 none)
        const val KEY_SINCE_SUCCESS_MIN = "appcheck_since_success_min"
        const val KEY_STREAK_MIN = "appcheck_streak_min"
        // 연속 실패 안에서 지금까지 실패한 발급 시도 수
        const val KEY_STREAK_COUNT = "appcheck_streak_count"

        const val KIND_TOO_MANY_ATTEMPTS = "too_many_attempts"
        const val KIND_OTHER = "other"

        private val HTTP_CODE = Regex("""code: (\d{3})""")
        private val URL_KEY = Regex("""key=[^&\s]+""")

        /**
         * 실패 사유 분류 (App Check SDK 19.0.2의 예외 문구 기준)
         * - play_-8 등: Play Integrity 등 Google Play 서비스 단계의 오류 코드
         * - http_403 등: App Check 서버의 오류 응답 (챌린지 요청 또는 토큰 교환 단계)
         * - too_many_attempts: 앞선 실패로 SDK가 재시도를 미루는 중이라 서버에 묻지 않고 실패
         */
        fun classify(failure: AppCheckTokenFailure): String {
            val httpCode = HTTP_CODE.find(failure.message)?.groupValues?.get(1)
            return when {
                failure.apiStatusCode != null -> "play_" + failure.apiStatusCode
                // 서버 응답 문구에 같은 말이 섞여 있어도 HTTP 오류로 분류하도록 먼저 본다
                httpCode != null -> "http_$httpCode"
                failure.message.contains("Too many attempts", ignoreCase = true) -> KIND_TOO_MANY_ATTEMPTS
                else -> KIND_OTHER
            }
        }

        /** 기록에 요청 주소의 key 값이 섞이지 않게 가리고, 길이를 줄인다 */
        fun sanitize(message: String): String =
            message.replace(URL_KEY, "key=***").take(MAX_MESSAGE_LENGTH)
    }
}
