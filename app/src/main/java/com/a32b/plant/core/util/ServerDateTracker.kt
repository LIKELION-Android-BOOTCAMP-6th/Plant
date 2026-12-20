package com.a32b.plant.core.util

import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 서버 응답으로 받은 시각을 기준으로 오늘(KST)을 알려준다 (#882)
 *
 * - 서버 시각을 받기 전에는 기기 날짜를 그대로 쓴다
 * - 받은 뒤에는 "서버 시각 + 그 뒤로 흐른 시간"의 날짜를 쓴다
 *   → 자정이 지나면 다음 날이 되고, 기기의 날짜·시각이 틀리거나 바뀌어도 영향을 받지 않는다
 * - 응답이 오는 데 걸린 시간만큼 날짜가 늦게 바뀐다
 * - 프로세스가 살아 있는 동안만 기억한다
 */
@Singleton
class ServerDateTracker @Inject constructor(
    private val clock: DeviceClock
) {
    private data class Anchor(val serverTimeMs: Long, val elapsedMs: Long)

    @Volatile
    private var anchor: Anchor? = null

    fun onServerTime(serverTimeMs: Long) {
        anchor = Anchor(serverTimeMs, clock.elapsedMs())
    }

    fun today(): LocalDate {
        val anchor = anchor ?: return kstDateOf(clock.wallClockMs())
        return kstDateOf(anchor.serverTimeMs + (clock.elapsedMs() - anchor.elapsedMs))
    }

    private fun kstDateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(KST_ZONE_ID).toLocalDate()
}
