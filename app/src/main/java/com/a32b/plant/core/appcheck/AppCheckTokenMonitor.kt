package com.a32b.plant.core.appcheck

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** 토큰 발급 실패 한 건 — SDK 예외에서 진단에 필요한 것만 꺼낸 값 */
data class AppCheckTokenFailure(
    val exceptionClass: String,
    val message: String,
    // 예외 사슬에 Google Play 서비스 오류(ApiException)가 있으면 그 상태 코드 (Play Integrity 오류 코드)
    val apiStatusCode: Int? = null,
)

interface AppCheckTokenSource {
    /** 캐시된 토큰이 유효하면 그대로 쓰고, 아니면 새로 발급한다. 성공하면 null, 실패하면 그 내용. 예외를 던지지 않는다 */
    suspend fun fetchFailure(): AppCheckTokenFailure?
}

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

enum class AppCheckTrigger(val key: String) {
    APP_START("app_start"),
    STUDYING_TIMER("studying_timer"),
}

/**
 * App Check 토큰 발급 실패를 Crashlytics 비치명 오류로 남기는 진단 도구 (#920)
 *
 * 발급이 실패해도 SDK는 오류를 던지지 않고 placeholder 토큰을 붙여 요청을 보낸다.
 * 그래서 운영 Firestore 지표에는 INVALID로 잡히는데 앱에는 기록이 남지 않는다.
 * 실패 사유와 그때의 조건을 받아 보려고, 토큰을 직접 한 번 요청해 실패하면 기록한다.
 * 앱 동작은 바꾸지 않는다 — 확인 결과와 무관하게 요청은 그대로 나간다.
 */
@Singleton
class AppCheckTokenMonitor @Inject constructor(
    private val source: AppCheckTokenSource,
    private val reporter: AppCheckFailureReporter,
    private val deviceState: AppCheckDeviceStateReader,
    private val clock: AppCheckClock,
) {
    private val mutex = Mutex()
    private var lastSuccessMs: Long? = null
    // 연속 실패의 시작 시각과 횟수 — 성공하면 초기화
    private var streakStartMs: Long? = null
    private var streakCount = 0
    private var lastReportedKind: String? = null
    private var lastReportMs = 0L

    suspend fun check(trigger: AppCheckTrigger) = mutex.withLock {
        val failure = source.fetchFailure()
        val now = clock.nowMs()
        if (failure == null) {
            lastSuccessMs = now
            streakStartMs = null
            streakCount = 0
            lastReportedKind = null
            return@withLock
        }
        val streakStart = streakStartMs ?: now.also { streakStartMs = it }
        streakCount++
        val kind = classify(failure)
        // 같은 사유가 이어지면 간격을 두고 남긴다 — Crashlytics는 세션당 비치명 오류를 최근 8건만 보관한다
        if (kind == lastReportedKind && now - lastReportMs < MIN_REPORT_INTERVAL_MS) return@withLock
        lastReportedKind = kind
        lastReportMs = now
        reporter.report(
            kind,
            mapOf(
                KEY_KIND to kind,
                KEY_TRIGGER to trigger.key,
                KEY_EXCEPTION to failure.exceptionClass,
                KEY_MESSAGE to sanitize(failure.message),
                KEY_SINCE_SUCCESS_MIN to (lastSuccessMs?.let { ((now - it) / MINUTE_MS).toString() } ?: NONE),
                KEY_STREAK_MIN to ((now - streakStart) / MINUTE_MS).toString(),
                KEY_STREAK_COUNT to streakCount.toString(),
            ) + deviceState.read(),
        )
    }

    companion object {
        const val MIN_REPORT_INTERVAL_MS = 10 * 60_000L
        private const val MINUTE_MS = 60_000L
        private const val MAX_MESSAGE_LENGTH = 300
        const val NONE = "none"

        const val KEY_KIND = "appcheck_kind"
        const val KEY_TRIGGER = "appcheck_trigger"
        const val KEY_EXCEPTION = "appcheck_exception"
        const val KEY_MESSAGE = "appcheck_message"
        const val KEY_SINCE_SUCCESS_MIN = "appcheck_since_success_min"
        const val KEY_STREAK_MIN = "appcheck_streak_min"
        const val KEY_STREAK_COUNT = "appcheck_streak_count"

        const val KIND_TOO_MANY_ATTEMPTS = "too_many_attempts"
        const val KIND_NO_PROVIDER = "no_provider"
        const val KIND_OTHER = "other"

        private val HTTP_CODE = Regex("""code: (\d{3})""")
        private val URL_KEY = Regex("""key=[^&\s]+""")

        /**
         * 실패 사유 분류 (App Check SDK 19.0.2의 예외 문구 기준)
         * - too_many_attempts: 앞선 실패로 SDK가 스스로 재시도를 미루는 중 (서버에 묻지 않음)
         * - http_403 등: App Check 서버가 교환을 거절
         * - play_-8 등: Play Integrity 등 Google Play 서비스 단계의 오류 코드
         */
        fun classify(failure: AppCheckTokenFailure): String {
            val message = failure.message
            return when {
                message.contains("Too many attempts", ignoreCase = true) -> KIND_TOO_MANY_ATTEMPTS
                message.contains("No AppCheckProvider installed", ignoreCase = true) -> KIND_NO_PROVIDER
                HTTP_CODE.containsMatchIn(message) -> "http_" + HTTP_CODE.find(message)!!.groupValues[1]
                failure.apiStatusCode != null -> "play_" + failure.apiStatusCode
                else -> KIND_OTHER
            }
        }

        /** 기록에 요청 주소의 key 값이 섞이지 않게 가리고, 길이를 줄인다 */
        fun sanitize(message: String): String =
            message.replace(URL_KEY, "key=***").take(MAX_MESSAGE_LENGTH)
    }
}
