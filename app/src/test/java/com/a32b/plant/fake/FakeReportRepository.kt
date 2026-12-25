package com.a32b.plant.fake

import com.a32b.plant.domain.model.ReportPeriodData
import com.a32b.plant.domain.repository.ReportRepository
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.delay

/**
 * 테스트 공용 [ReportRepository].
 * [periodResult]가 있으면 조회 기간별 결과(실패 포함)를, [periodData]가 있으면 호출 순서(0부터)별 결과를,
 * 둘 다 없으면 [isFromCache] 값의 빈 결과를 돌려준다.
 */
class FakeReportRepository(
    var isFromCache: Boolean = false,
    private val delayMillis: Long = 0L,
    private val periodData: ((Int) -> ReportPeriodData)? = null,
    private val periodResult: ((startInclusive: Long, endExclusive: Long) -> Result<ReportPeriodData>)? = null
) : ReportRepository {
    var calls = 0

    /** getPeriodData에 넘긴 (시작 시각, 끝 시각) (호출 순서대로) */
    val queriedPeriods = mutableListOf<Pair<Long, Long>>()

    override suspend fun getPeriodData(
        uid: String,
        startInclusive: Long,
        endExclusive: Long
    ): Result<ReportPeriodData> {
        queriedPeriods += startInclusive to endExclusive
        delay(delayMillis)
        val result = periodResult?.invoke(startInclusive, endExclusive)
            ?: Result.Success(periodData?.invoke(calls) ?: ReportPeriodData(emptyList(), isFromCache))
        calls++
        return result
    }
}
