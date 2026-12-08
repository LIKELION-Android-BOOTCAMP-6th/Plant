package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.StudySaveRejection
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.fake.FakeStudyingRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 홈 복구 창의 백업 저장 — 시작 시각 7일 하한 (#633)
 * 복구도 [FinishStudyingUseCase]를 거치므로 오래된 백업은 보내지 않고 거부한 뒤 백업을 지우는지 확인한다
 */
class RecoverStudySessionUseCaseTest {

    private val hour = 60 * 60_000L
    private val day = 24 * hour

    private fun createUseCase(repo: FakeStudyingRepository) =
        RecoverStudySessionUseCase(createFinishStudyingUseCase(repo), repo)

    private fun backup(startedAt: Long, sessionId: String = "session-1") = StudyingSession(
        userId = "uid-1", tag = "태그", title = "화분", potId = "pot-1", time = hour,
        log = listOf("목표"), startedAt = startedAt, isPaused = false,
        status = StudyingSessionStatus.FINISHED, sessionId = sessionId, completed = listOf(true)
    )

    @Test
    fun `backup older than 7 days returns TOO_OLD and clears backup without sending`() = runBlocking {
        val repo = FakeStudyingRepository()

        val result = createUseCase(repo)(backup(startedAt = System.currentTimeMillis() - 8 * day))

        assertEquals(Result.Success(StudySaveResult.Rejected(StudySaveRejection.TOO_OLD)), result)
        assertTrue(repo.savedStudyLogs.isEmpty())
        assertEquals(1, repo.clearLocalSessionCalls)
    }

    @Test
    fun `old backup from previous version (no session id) also returns TOO_OLD`() = runBlocking {
        val repo = FakeStudyingRepository()

        val result = createUseCase(repo)(backup(startedAt = System.currentTimeMillis() - 8 * day, sessionId = ""))

        assertEquals(Result.Success(StudySaveResult.Rejected(StudySaveRejection.TOO_OLD)), result)
        assertEquals(1, repo.savedLocalSessions.size) // 새 세션 ID를 백업에 먼저 저장하는 기존 동작은 그대로
        assertTrue(repo.savedStudyLogs.isEmpty())
        assertEquals(1, repo.clearLocalSessionCalls)
    }

    @Test
    fun `backup over 24 hours from previous version is backed up and sent capped to 24 hours`() = runBlocking {
        val repo = FakeStudyingRepository()
        val session = backup(startedAt = System.currentTimeMillis() - 2 * day).copy(time = 30 * hour)

        val result = createUseCase(repo)(session)

        assertEquals(Result.Success(StudySaveResult.Saved), result)
        // 대기 중(Pending)으로 남아 다시 복구해도 같은 값으로 보내도록 맞춘 시간을 백업에 먼저 저장 (#623)
        assertEquals(day, repo.savedLocalSessions.single().time)
        assertEquals(day, repo.savedStudyLogs.single().studyingTime)
        assertEquals(1, repo.clearLocalSessionCalls)
    }

    @Test
    fun `backup crossing midnight is titled with the start date (same rule as normal finish)`() = runBlocking {
        // #874: 어제 23:50 시작, 26분 공부 → 오늘 00:16 종료. 제목 날짜는 시작일(어제)
        val zone = ZoneId.systemDefault()
        val yesterday = LocalDate.now(zone).minusDays(1)
        val startedAt = yesterday.atTime(LocalTime.of(23, 50)).atZone(zone).toInstant().toEpochMilli()
        val repo = FakeStudyingRepository()

        createUseCase(repo)(backup(startedAt = startedAt).copy(time = 26 * 60_000L))

        assertEquals(
            TimeFormatter.formatStudyPeriod(startedAt, startedAt + 26 * 60_000L),
            repo.savedStudyLogs.single().title
        )
        assertTrue(repo.savedStudyLogs.single().title.startsWith(TimeFormatter.formatToKoreanDate(yesterday.atStartOfDay())))
        assertTrue(repo.savedStudyLogs.single().title.endsWith("23:50 ~ 00:16"))
    }

    @Test
    fun `backup within 7 days is sent and cleared (no regression)`() = runBlocking {
        val repo = FakeStudyingRepository()

        val result = createUseCase(repo)(backup(startedAt = System.currentTimeMillis() - 2 * day))

        assertEquals(Result.Success(StudySaveResult.Saved), result)
        assertEquals(1, repo.savedStudyLogs.size)
        assertEquals(1, repo.clearLocalSessionCalls)
    }
}
