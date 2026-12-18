package com.a32b.plant.data.firestore

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen

/** 첫 재구독 전 대기 시간 — 실패가 이어지면 두 배씩 늘린다 (#943) */
const val RESUBSCRIBE_BASE_DELAY_MS = 5_000L

/** 재구독 대기 시간 상한 — 한 번 기다리는 시간은 이 값을 넘지 않는다 (#943) */
const val RESUBSCRIBE_MAX_DELAY_MS = 5 * 60 * 1000L

/**
 * 구독(collect) 하나에서 다시 구독하는 최대 횟수 (#943)
 * 대기 5·10·20·40·80·160·300초, 합계 615초(약 10분) 뒤에도 거부되면 멈춘다 — 계속 거부될 때 서버 요청을 끝없이 보내지 않기 위해
 */
const val RESUBSCRIBE_MAX_ATTEMPTS = 7

/** [attempt]번째(0부터) 재구독 전 대기 시간: 5초, 10초, 20초 … 최대 5분 */
fun resubscribeDelayMs(attempt: Long): Long {
    // 2^6 × 5초 = 320초 > 상한이므로 그 뒤는 계산하지 않는다 (시프트 넘침 방지)
    if (attempt >= 6) return RESUBSCRIBE_MAX_DELAY_MS
    return (RESUBSCRIBE_BASE_DELAY_MS shl attempt.toInt()).coerceAtMost(RESUBSCRIBE_MAX_DELAY_MS)
}

/**
 * 실시간 리스너가 오류로 끊기면 잠시 기다린 뒤 다시 구독한다 (#943).
 *
 * - [shouldResubscribe]가 false인 오류는 그대로 내려보낸다 (호출부의 catch가 처리)
 * - 기다린 뒤 [shouldResubscribe]를 한 번 더 확인한다. 기다리는 사이 로그아웃했으면 다시 구독하지 않는다
 * - [maxAttempts]번 다시 구독한 뒤에 또 끊기면 그 오류를 내려보내고 멈춘다
 * - 대기 시간은 [resubscribeDelayMs]. 횟수는 구독(collect) 하나에서 누적되고, 다시 붙은 뒤 데이터를 받아도 줄지 않는다
 *   (다시 붙으면 캐시 스냅샷이 먼저 올 수 있어, 데이터를 받았다는 것만으로 서버 구독이 회복됐다고 볼 수 없다)
 *   그래서 오래 구독하는 동안 끊김이 여러 번 나뉘어 와도 남은 횟수만큼만 다시 구독한다
 * - 취소(화면 종료)는 retryWhen이 잡지 않으므로 그대로 멈춘다
 *
 * @param onWait 다시 구독하기로 정해 기다리기 직전에 (오류, 대기 시간ms)로 불린다 — 로그용
 */
fun <T> Flow<T>.resubscribeOnError(
    shouldResubscribe: (Throwable) -> Boolean,
    maxAttempts: Int = RESUBSCRIBE_MAX_ATTEMPTS,
    onWait: (cause: Throwable, delayMs: Long) -> Unit = { _, _ -> }
): Flow<T> =
    retryWhen { cause, attempt ->
        if (attempt >= maxAttempts || !shouldResubscribe(cause)) return@retryWhen false
        val delayMs = resubscribeDelayMs(attempt)
        onWait(cause, delayMs)
        delay(delayMs)
        shouldResubscribe(cause)
    }
