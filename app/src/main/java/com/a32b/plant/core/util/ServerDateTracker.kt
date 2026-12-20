package com.a32b.plant.core.util

import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 서버 응답으로 받은 날짜를 기준으로 오늘(KST)을 알려준다 (#882)
 *
 * - 서버 날짜를 받기 전에는 기기 날짜를 그대로 쓴다
 * - 받은 뒤에는 "그때의 기기 시각 + 그 뒤로 흐른 시간"으로 며칠이 지났는지 세어 서버 날짜에 더한다
 *   → 앱을 켜 둔 채 자정이 지나면 다음 날이 되고, 받은 뒤에 기기 날짜를 바꿔도 영향을 받지 않는다
 * - 서버는 날짜만 보내므로 자정은 응답을 받을 때의 기기 시각으로 판단한다 (기기의 시·분까지 틀리면 그만큼 어긋난다)
 * - 프로세스가 살아 있는 동안만 기억한다
 */
@Singleton
class ServerDateTracker @Inject constructor(
    private val clock: DeviceClock
) {
    private data class Anchor(val serverDate: LocalDate, val wallClockMs: Long, val elapsedMs: Long)

    @Volatile
    private var anchor: Anchor? = null

    fun onServerDate(serverDate: LocalDate) {
        anchor = Anchor(serverDate, clock.wallClockMs(), clock.elapsedMs())
    }

    fun today(): LocalDate {
        val anchor = anchor ?: return kstDateOf(clock.wallClockMs())
        val elapsedSinceAnchor = clock.elapsedMs() - anchor.elapsedMs
        val passedDays = ChronoUnit.DAYS.between(
            kstDateOf(anchor.wallClockMs),
            kstDateOf(anchor.wallClockMs + elapsedSinceAnchor)
        )
        return anchor.serverDate.plusDays(passedDays)
    }

    private fun kstDateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(KST_ZONE_ID).toLocalDate()
}
