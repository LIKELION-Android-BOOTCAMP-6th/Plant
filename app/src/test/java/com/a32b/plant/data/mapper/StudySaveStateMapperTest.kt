package com.a32b.plant.data.mapper

import com.a32b.plant.core.extension.toTimestamp
import com.a32b.plant.data.model.StudySaveStateDto
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.StudySaveRejection
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 학습 기록 저장이 거부된 뒤 서버 상태로 사유를 판단하는 [toSaveResult] (#872)
 * Rejected·AlreadySaved면 호출부가 로컬 백업을 지우고 Failure면 남기므로, 틀리면 공부 기록이 사라진다
 */
class StudySaveStateMapperTest {

    private val hour = 60 * 60_000L
    private val day = 24 * hour
    private val now = 1_800_000_000_000L
    private val startedAt = now - 2 * hour

    /** 거부 사유가 하나도 없는 상태 */
    private val state = StudySaveStateDto(
        logExists = false, potExists = true, potCompleted = false, lastStudyEndedAt = null
    )

    private fun log(studyingTime: Long = hour, startedAt: Long = this.startedAt) =
        StudyLog.write(title = "제목", contents = emptyList(), completedContents = emptyList(), time = studyingTime, startedAt = startedAt)

    private fun rejected(reason: StudySaveRejection) = Result.Success(StudySaveResult.Rejected(reason))

    /** 사유를 찾지 못함 → 백업 유지 */
    private val unresolved = Result.Failure(AppError.Custom(UNRESOLVED_REJECTION_MESSAGE))

    @Test
    fun `같은 세션 기록이 이미 있으면 AlreadySaved다`() {
        assertEquals(Result.Success(StudySaveResult.AlreadySaved), state.copy(logExists = true).toSaveResult(log(), now))
    }

    @Test
    fun `같은 세션 기록이 이미 있으면 다른 거부 사유가 모두 맞아도 AlreadySaved가 먼저다`() {
        val allReasons = StudySaveStateDto(
            logExists = true, potExists = false, potCompleted = true, lastStudyEndedAt = now.toTimestamp()
        )

        val result = allReasons.toSaveResult(log(studyingTime = 0L, startedAt = now - 8 * day), now)

        assertEquals(Result.Success(StudySaveResult.AlreadySaved), result)
    }

    @Test
    fun `화분이 없으면 POT_NOT_FOUND다`() {
        assertEquals(rejected(StudySaveRejection.POT_NOT_FOUND), state.copy(potExists = false).toSaveResult(log(), now))
    }

    @Test
    fun `화분이 완료됐으면 POT_COMPLETED다`() {
        assertEquals(rejected(StudySaveRejection.POT_COMPLETED), state.copy(potCompleted = true).toSaveResult(log(), now))
    }

    @Test
    fun `학습 시간이 0 이하이거나 24시간을 넘으면 INVALID_TIME이다`() {
        for (time in listOf(-1L, 0L, StudyLog.MAX_STUDYING_TIME_MS + 1)) {
            assertEquals("$time", rejected(StudySaveRejection.INVALID_TIME), state.toSaveResult(log(studyingTime = time), now))
        }
    }

    @Test
    fun `학습 시간 1ms와 정확히 24시간은 거부 사유가 아니다`() {
        for (time in listOf(1L, StudyLog.MAX_STUDYING_TIME_MS)) {
            assertEquals("$time", unresolved, state.toSaveResult(log(studyingTime = time, startedAt = now - 2 * day), now))
        }
    }

    @Test
    fun `시작한 지 7일을 1ms라도 넘기면 TOO_OLD다`() {
        assertEquals(rejected(StudySaveRejection.TOO_OLD), state.toSaveResult(log(startedAt = now - 7 * day - 1), now))
    }

    @Test
    fun `시작한 지 정확히 7일이면 거부 사유가 아니다`() {
        assertEquals(unresolved, state.toSaveResult(log(startedAt = now - 7 * day), now))
    }

    @Test
    fun `마지막 학습 종료 시각이 시작 시각보다 1ms라도 뒤면 OVERLAPPED다`() {
        val overlapped = state.copy(lastStudyEndedAt = (startedAt + 1).toTimestamp())

        assertEquals(rejected(StudySaveRejection.OVERLAPPED), overlapped.toSaveResult(log(), now))
    }

    @Test
    fun `마지막 학습 종료 시각이 시작 시각과 같으면 겹친 것이 아니다`() {
        assertEquals(unresolved, state.copy(lastStudyEndedAt = startedAt.toTimestamp()).toSaveResult(log(), now))
    }

    // 대표적인 경우: 기기 시계가 빨라 종료 시각이 서버보다 늦음. 시간이 지나면 통과하므로 백업을 지우면 안 된다
    @Test
    fun `맞는 사유가 없으면 실패로 돌려 백업을 남긴다`() {
        assertEquals(unresolved, state.toSaveResult(log(), now))
    }
}
