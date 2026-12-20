package com.a32b.plant.fake

import com.a32b.plant.core.util.DeviceClock
import com.a32b.plant.core.util.KST_ZONE_ID
import java.time.LocalDateTime

/** 테스트용 기기 시계. 시간이 흐르는 것([advance])과 사용자가 날짜를 바꾸는 것([setWallClock])을 구분한다 */
class FakeDeviceClock(
    wallClockKst: LocalDateTime = LocalDateTime.of(2026, 12, 20, 12, 0)
) : DeviceClock {
    private var wallMs = wallClockKst.toKstMs()
    private var elapsed = 1_000_000L

    override fun wallClockMs(): Long = wallMs
    override fun elapsedMs(): Long = elapsed

    fun advance(ms: Long) {
        wallMs += ms
        elapsed += ms
    }

    fun setWallClock(kst: LocalDateTime) {
        wallMs = kst.toKstMs()
    }

    private fun LocalDateTime.toKstMs() = atZone(KST_ZONE_ID).toInstant().toEpochMilli()
}
