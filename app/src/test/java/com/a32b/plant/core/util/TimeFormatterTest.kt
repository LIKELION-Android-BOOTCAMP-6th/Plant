package com.a32b.plant.core.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** 시간 표기 규칙 (#649): 흘러가는 시간은 HH:mm:ss 고정, 누적·요약 시간은 "n시간 n분" */
class TimeFormatterTest {

    @Test
    fun 흘러가는_시간은_1시간_미만도_시_자리를_포함한다() {
        assertEquals("00:00:00", TimeFormatter.formatToDigitalClock(0L))
        assertEquals("00:00:59", TimeFormatter.formatToDigitalClock(59 * SECOND))
        assertEquals("00:01:00", TimeFormatter.formatToDigitalClock(MINUTE))
        assertEquals("00:59:00", TimeFormatter.formatToDigitalClock(59 * MINUTE))
        assertEquals("00:47:12", TimeFormatter.formatToDigitalClock(47 * MINUTE + 12 * SECOND))
        assertEquals("01:00:00", TimeFormatter.formatToDigitalClock(HOUR))
        assertEquals("25:00:00", TimeFormatter.formatToDigitalClock(25 * HOUR))
    }

    @Test
    fun 흘러가는_시간은_1초_미만을_버린다() {
        assertEquals("00:00:00", TimeFormatter.formatToDigitalClock(999L))
    }

    @Test
    fun 흘러가는_시간은_기기_언어가_달라도_같은_숫자로_쓴다() {
        val original = Locale.getDefault()
        try {
            // %d를 아랍 숫자(٠١٢)로 쓰는 언어 (#630)
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            assertEquals("00:47:12", TimeFormatter.formatToDigitalClock(47 * MINUTE + 12 * SECOND))
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun 요약_시간_0은_0분() {
        assertEquals("0분", TimeFormatter.formatToHoursMinutes(0L))
    }

    @Test
    fun 요약_시간_0_초과_1분_미만은_1분_미만() {
        assertEquals("1분 미만", TimeFormatter.formatToHoursMinutes(1L))
        assertEquals("1분 미만", TimeFormatter.formatToHoursMinutes(59 * SECOND))
        assertEquals("1분 미만", TimeFormatter.formatToHoursMinutes(MINUTE - 1))
    }

    @Test
    fun 요약_시간은_초를_버린다() {
        assertEquals("1분", TimeFormatter.formatToHoursMinutes(MINUTE))
        assertEquals("1분", TimeFormatter.formatToHoursMinutes(MINUTE + 59 * SECOND))
        assertEquals("59분", TimeFormatter.formatToHoursMinutes(59 * MINUTE))
        assertEquals("2시간 25분", TimeFormatter.formatToHoursMinutes(2 * HOUR + 25 * MINUTE + 59 * SECOND))
    }

    @Test
    fun 요약_시간에서_분이_0이면_시간만_쓴다() {
        assertEquals("1시간", TimeFormatter.formatToHoursMinutes(HOUR))
        assertEquals("1시간", TimeFormatter.formatToHoursMinutes(HOUR + 59 * SECOND))
    }

    @Test
    fun 요약_시간은_24시간을_넘어도_일_단위로_넘기지_않는다() {
        assertEquals("25시간", TimeFormatter.formatToHoursMinutes(25 * HOUR))
        assertEquals("38시간 25분", TimeFormatter.formatToHoursMinutes(38 * HOUR + 25 * MINUTE))
    }

    /** 댓글 작성 시각 (#880): 연도는 두 자리, 월·일은 앞에 0을 붙이지 않음 */
    @Test
    fun 댓글_작성_시각은_짧은_형식으로_쓴다() {
        fun millis(dateTime: LocalDateTime) = dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("26.12.3 14:05", TimeFormatter.formatShortDateTime(millis(LocalDateTime.of(2026, 12, 3, 14, 5))))
        assertEquals("27.1.23 00:00", TimeFormatter.formatShortDateTime(millis(LocalDateTime.of(2027, 1, 23, 0, 0))))
    }

    @Test
    fun 요약_시간_음수는_0분() {
        assertEquals("0분", TimeFormatter.formatToHoursMinutes(-MINUTE))
    }

    @Test
    fun 학습_기간은_자정을_넘겨도_시작일_날짜를_붙인다() {
        // #874 재현: 12-07(월) 23:50 시작 → 12-08 00:16 종료
        val startedAt = millis(2026, 12, 7, 23, 50)
        val endedAt = millis(2026, 12, 8, 0, 16)

        assertEquals("2026년 12월 07일 23:50 ~ 00:16", TimeFormatter.formatStudyPeriod(startedAt, endedAt, zone = SEOUL))
        assertEquals(
            "2026년 12월 07일 월요일 23:50 ~ 00:16",
            TimeFormatter.formatStudyPeriod(startedAt, endedAt, withDayOfWeek = true, zone = SEOUL)
        )
    }

    @Test
    fun 학습_기간은_같은_날_시작_종료면_그날_날짜() {
        val startedAt = millis(2026, 12, 8, 9, 5)
        val endedAt = millis(2026, 12, 8, 11, 40)

        assertEquals("2026년 12월 08일 09:05 ~ 11:40", TimeFormatter.formatStudyPeriod(startedAt, endedAt, zone = SEOUL))
        assertEquals(
            "2026년 12월 08일 화요일 09:05 ~ 11:40",
            TimeFormatter.formatStudyPeriod(startedAt, endedAt, withDayOfWeek = true, zone = SEOUL)
        )
    }

    @Test
    fun 학습_기간_24시간이면_시작일_날짜에_같은_시각() {
        val startedAt = millis(2026, 12, 7, 10, 0)

        assertEquals(
            "2026년 12월 07일 10:00 ~ 10:00",
            TimeFormatter.formatStudyPeriod(startedAt, startedAt + 24 * HOUR, zone = SEOUL)
        )
    }

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(SEOUL).toInstant().toEpochMilli()

    private companion object {
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        const val SECOND = 1_000L
        const val MINUTE = 60 * SECOND
        const val HOUR = 60 * MINUTE
    }
}
