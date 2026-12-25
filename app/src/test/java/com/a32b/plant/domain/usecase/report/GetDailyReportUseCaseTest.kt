package com.a32b.plant.domain.usecase.report

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.DailyReport
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.ReportPeriodData
import com.a32b.plant.domain.model.ReportPotLogs
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.result.Result
import com.a32b.plant.fake.FakeReportRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/**
 * 일간 리포트 — 합계·최고/최저 기록과 연속 학습일 계산 (#619)
 * 캐시 여부 전달은 GetReportCacheUseCasesTest에서 확인한다
 */
class GetDailyReportUseCaseTest {

    private val kst = ZoneId.of("Asia/Seoul")
    private val minute = 60_000L
    private val date = LocalDate.of(2026, 3, 1)

    private fun LocalDateTime.toKstMillis() = atZone(kst).toInstant().toEpochMilli()

    private fun log(startedAt: LocalDateTime, time: Long) = StudyLog.write(
        title = "제목", contents = emptyList(), completedContents = emptyList(), time = time, startedAt = startedAt.toKstMillis()
    ).copy(createAt = startedAt.toKstMillis() + time)

    /** 시작 시각이 조회 기간 안에 있는 기록만 담은 조회 결과 */
    private fun periodData(logsByPot: Map<String, List<StudyLog>>, start: Long, end: Long) = ReportPeriodData(
        potLogs = logsByPot.map { (name, logs) ->
            ReportPotLogs(Pot.EMPTY.copy(name = name), logs.filter { it.startedAt in start until end })
        },
        isFromCache = false
    )

    private fun repositoryOf(logsByPot: Map<String, List<StudyLog>>) = FakeReportRepository(
        periodResult = { start, end -> Result.Success(periodData(logsByPot, start, end)) }
    )

    private fun repositoryOf(vararg logs: StudyLog) = repositoryOf(mapOf("화분" to logs.toList()))

    /** [date]부터 거꾸로 [days]일 동안 매일 정오에 1분씩 공부한 기록 */
    private fun dailyLogs(days: Int) = Array(days) { log(date.minusDays(it.toLong()).atTime(12, 0), minute) }

    private fun resultOf(repository: FakeReportRepository): Result<DailyReport> = runBlocking {
        GetDailyReportUseCase(GetReportRecordsUseCase(repository))("uid-1", date)
    }

    private fun reportOf(repository: FakeReportRepository): DailyReport =
        (resultOf(repository) as Result.Success).data

    @Test
    fun `여러 화분의 기록을 시작 순으로 모아 합계와 최고·최저를 구한다`() {
        val report = reportOf(
            repositoryOf(
                mapOf(
                    "화분 A" to listOf(log(date.atTime(20, 0), 30 * minute), log(date.atTime(9, 0), 50 * minute)),
                    "화분 B" to listOf(log(date.atTime(13, 0), 10 * minute))
                )
            )
        )

        assertEquals(date, report.date)
        assertEquals(90 * minute, report.totalMillis)
        assertEquals(listOf(9, 13, 20), report.records.map { it.startedAt.hour })
        assertEquals("화분 A" to 50 * minute, report.highest?.let { it.potName to it.studyingTime })
        assertEquals("화분 B" to 10 * minute, report.lowest?.let { it.potName to it.studyingTime })
        assertEquals(date.atTime(9, 50), report.records.first().endedAt)
    }

    @Test
    fun `공부 시간이 같으면 먼저 시작한 기록이 최고·최저가 된다`() {
        val report = reportOf(repositoryOf(log(date.atTime(20, 0), minute), log(date.atTime(9, 0), minute)))

        assertEquals(date.atTime(9, 0), report.highest?.startedAt)
        assertEquals(date.atTime(9, 0), report.lowest?.startedAt)
    }

    @Test
    fun `기록이 하나면 최고만 있고 최저는 없다`() {
        val report = reportOf(repositoryOf(log(date.atTime(9, 0), minute)))

        assertEquals(minute, report.highest?.studyingTime)
        assertNull(report.lowest)
    }

    @Test
    fun `기록이 없으면 빈 리포트이고 연속 학습일은 조회하지 않는다`() {
        // 전날까지 공부했어도 그날 기록이 없으면 0일
        val repository = repositoryOf(log(date.minusDays(1).atTime(9, 0), minute))
        val report = reportOf(repository)

        assertEquals(0L, report.totalMillis)
        assertTrue(report.records.isEmpty())
        assertNull(report.highest)
        assertNull(report.lowest)
        assertEquals(0, report.streakDays)
        assertEquals(1, repository.calls)
    }

    @Test
    fun `하루 합계가 1분이면 연속 학습일에 들어가고 1ms 모자라면 들어가지 않는다`() {
        fun twoLogs(day: LocalDate, secondTime: Long) =
            arrayOf(log(day.atTime(9, 0), 30_000L), log(day.atTime(10, 0), secondTime))

        assertEquals(1, reportOf(repositoryOf(*twoLogs(date, 30_000L))).streakDays)
        assertEquals(0, reportOf(repositoryOf(*twoLogs(date, 29_999L))).streakDays)

        val today = log(date.atTime(9, 0), minute)
        val yesterday = date.minusDays(1)
        assertEquals(2, reportOf(repositoryOf(today, *twoLogs(yesterday, 30_000L))).streakDays)
        assertEquals(1, reportOf(repositoryOf(today, *twoLogs(yesterday, 29_999L))).streakDays)
    }

    @Test
    fun `하루라도 비면 그 앞의 학습일은 세지 않는다`() {
        val logs = listOf(0L, 1L, 3L, 4L).map { log(date.minusDays(it).atTime(9, 0), minute) }
        assertEquals(2, reportOf(repositoryOf(*logs.toTypedArray())).streakDays)
    }

    @Test
    fun `연속 학습일이 조회 묶음(7일, 30일)을 넘어가도 이어서 센다`() {
        // 연속일 → 기대 조회 횟수 (그날 1번 + 묶음 수). 앞 묶음(그날 제외 7일, 그다음 30일)이 꽉 차면 다음 묶음도 조회한다
        val expectedCalls = mapOf(7 to 2, 8 to 3, 9 to 3, 37 to 3, 38 to 4, 39 to 4)
        for ((days, calls) in expectedCalls) {
            val repository = repositoryOf(*dailyLogs(days))
            assertEquals(days, reportOf(repository).streakDays)
            assertEquals("${days}일 연속", calls, repository.calls)
        }
    }

    @Test
    fun `조회 기간은 한국 시간 자정 기준이고 묶음 사이에 빈틈이 없다`() {
        val repository = repositoryOf(*dailyLogs(8))
        reportOf(repository)

        fun midnight(daysAgo: Long) = date.minusDays(daysAgo).atStartOfDay().toKstMillis()
        assertEquals(
            listOf(
                midnight(0) to midnight(-1),
                midnight(7) to midnight(0),
                midnight(37) to midnight(7)
            ),
            repository.queriedPeriods
        )
    }

    // 기기 시간대와 관계없이 한국 시간으로 날짜를 나누는지 보려고 기본 시간대를 바꿔 가며 확인한다
    @Test
    fun `자정 직전에 시작한 기록은 전날, 자정에 시작한 기록은 그날 기록이다`() {
        val beforeMidnight = log(date.atStartOfDay().minusNanos(1_000_000), 10 * minute)
        val atMidnight = log(date.atStartOfDay(), 2 * minute)
        val original = TimeZone.getDefault()
        try {
            for (zone in listOf("UTC", "Asia/Seoul", "America/Los_Angeles")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))

                val report = reportOf(repositoryOf(beforeMidnight, atMidnight))
                assertEquals(zone, 2 * minute, report.totalMillis)
                assertEquals(zone, listOf(date.atStartOfDay()), report.records.map { it.startedAt })
                assertEquals(zone, 2, report.streakDays)

                // 자정을 넘겨 끝났어도 시간은 시작한 날에만 들어간다
                assertEquals(zone, 0L, reportOf(repositoryOf(beforeMidnight)).totalMillis)
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `그날 기록 조회가 실패하면 실패를 돌려주고 연속 학습일을 조회하지 않는다`() {
        val failure = Result.Failure(AppError.Network())
        val repository = FakeReportRepository(periodResult = { _, _ -> failure })

        assertEquals(failure, resultOf(repository))
        assertEquals(1, repository.calls)
    }

    @Test
    fun `연속 학습일 조회가 중간에 실패하면 일부만 센 값 대신 실패를 돌려준다`() {
        val failure = Result.Failure(AppError.Network())
        val logsByPot = mapOf("화분" to dailyLogs(60).toList())
        // 실패하는 조회 순서(0부터): 1 = 첫 7일 묶음, 2 = 다음 30일 묶음
        for (failedCall in 1..2) {
            var call = 0
            val repository = FakeReportRepository(periodResult = { start, end ->
                if (call++ == failedCall) failure else Result.Success(periodData(logsByPot, start, end))
            })

            assertEquals(failure, resultOf(repository))
            assertEquals(failedCall + 1, repository.calls)
        }
    }
}
