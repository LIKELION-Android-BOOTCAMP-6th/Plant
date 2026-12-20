package com.a32b.plant.core.util

import com.a32b.plant.fake.FakeDeviceClock
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** 서버 시각 기준 오늘 계산 (#882) */
class ServerDateTrackerTest {

    private val serverToday = LocalDate.of(2026, 12, 20)
    private val clock = FakeDeviceClock(LocalDateTime.of(2026, 12, 21, 23, 0)) // 기기는 하루 빠르다
    private val tracker = ServerDateTracker(clock)

    @Test
    fun 서버_시각을_받기_전에는_기기_날짜를_쓴다() {
        assertEquals(LocalDate.of(2026, 12, 21), tracker.today())
        clock.setWallClock(LocalDateTime.of(2026, 12, 25, 0, 0))
        assertEquals(LocalDate.of(2026, 12, 25), tracker.today())
    }

    @Test
    fun 서버_시각을_받으면_기기_날짜와_관계없이_서버_날짜를_쓴다() {
        tracker.onServerTime(SERVER_NOW)
        assertEquals(serverToday, tracker.today())
    }

    @Test
    fun 받은_뒤_자정이_지나면_다음_날이_된다() {
        tracker.onServerTime(SERVER_NOW)
        clock.advance(HOUR - 1)
        assertEquals(serverToday, tracker.today())
        clock.advance(1)
        assertEquals(serverToday.plusDays(1), tracker.today())
        clock.advance(24 * HOUR)
        assertEquals(serverToday.plusDays(2), tracker.today())
    }

    @Test
    fun 받은_뒤_기기_날짜를_앞뒤로_바꿔도_그대로다() {
        tracker.onServerTime(SERVER_NOW)
        clock.setWallClock(LocalDateTime.of(2026, 12, 20, 23, 0))
        assertEquals(serverToday, tracker.today())
        clock.setWallClock(LocalDateTime.of(2027, 1, 5, 23, 0))
        assertEquals(serverToday, tracker.today())
    }

    @Test
    fun 다시_받으면_새_시각을_기준으로_한다() {
        tracker.onServerTime(SERVER_NOW)
        clock.advance(2 * HOUR)
        assertEquals(serverToday.plusDays(1), tracker.today())
        tracker.onServerTime(SERVER_NOW)
        assertEquals(serverToday, tracker.today())
    }

    @Test
    fun 자정_직전에_판정하고_자정_뒤에_응답을_받아도_다음_날에는_다음_날이_된다() {
        // 기기 시계는 정확하고 응답만 2초 늦다
        clock.setWallClock(LocalDateTime.of(2026, 12, 21, 0, 0, 1))
        tracker.onServerTime(kstMs(LocalDateTime.of(2026, 12, 20, 23, 59, 59)))
        clock.advance(12 * HOUR)
        assertEquals(LocalDate.of(2026, 12, 21), tracker.today())
    }

    @Test
    fun 기기_시계가_조금_느려도_자정_직후에_하루가_더_지나지_않는다() {
        // 서버는 자정 직후, 기기는 아직 자정 전이다
        clock.setWallClock(LocalDateTime.of(2026, 12, 19, 23, 59, 40))
        tracker.onServerTime(kstMs(LocalDateTime.of(2026, 12, 20, 0, 0, 10)))
        clock.advance(12 * HOUR)
        assertEquals(serverToday, tracker.today())
    }

    private companion object {
        const val HOUR = 3_600_000L
        val SERVER_NOW = kstMs(LocalDateTime.of(2026, 12, 20, 23, 0))

        fun kstMs(kst: LocalDateTime) = kst.atZone(KST_ZONE_ID).toInstant().toEpochMilli()
    }
}
