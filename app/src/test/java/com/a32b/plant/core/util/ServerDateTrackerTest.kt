package com.a32b.plant.core.util

import com.a32b.plant.fake.FakeDeviceClock
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** 서버 날짜 기준 오늘 계산 (#882) */
class ServerDateTrackerTest {

    private val serverToday = LocalDate.of(2026, 12, 20)
    private val clock = FakeDeviceClock(LocalDateTime.of(2026, 12, 21, 23, 0)) // 기기는 하루 빠르다
    private val tracker = ServerDateTracker(clock)

    @Test
    fun 서버_날짜를_받기_전에는_기기_날짜를_쓴다() {
        assertEquals(LocalDate.of(2026, 12, 21), tracker.today())
        clock.setWallClock(LocalDateTime.of(2026, 12, 25, 0, 0))
        assertEquals(LocalDate.of(2026, 12, 25), tracker.today())
    }

    @Test
    fun 서버_날짜를_받으면_기기_날짜와_관계없이_서버_날짜를_쓴다() {
        tracker.onServerDate(serverToday)
        assertEquals(serverToday, tracker.today())
    }

    @Test
    fun 받은_뒤_자정이_지나면_다음_날이_된다() {
        tracker.onServerDate(serverToday)
        clock.advance(HOUR - 1)
        assertEquals(serverToday, tracker.today())
        clock.advance(1)
        assertEquals(serverToday.plusDays(1), tracker.today())
        clock.advance(24 * HOUR)
        assertEquals(serverToday.plusDays(2), tracker.today())
    }

    @Test
    fun 받은_뒤_기기_날짜를_앞뒤로_바꿔도_그대로다() {
        tracker.onServerDate(serverToday)
        clock.setWallClock(LocalDateTime.of(2026, 12, 20, 23, 0))
        assertEquals(serverToday, tracker.today())
        clock.setWallClock(LocalDateTime.of(2027, 1, 5, 23, 0))
        assertEquals(serverToday, tracker.today())
    }

    @Test
    fun 다시_받으면_새_날짜를_기준으로_한다() {
        tracker.onServerDate(serverToday)
        clock.advance(2 * HOUR)
        tracker.onServerDate(serverToday)
        assertEquals(serverToday, tracker.today())
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
