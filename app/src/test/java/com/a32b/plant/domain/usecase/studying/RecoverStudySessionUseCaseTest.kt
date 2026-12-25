package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.StudySaveRejection
import com.a32b.plant.domain.type.PotType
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
 * 저장 결과별 백업 유지·삭제, 단계별 실패, 같은 백업을 두 번 복구하는 경우도 확인한다 (#619)
 */
class RecoverStudySessionUseCaseTest {

    private val hour = 60 * 60_000L
    private val day = 24 * hour

    private fun createUseCase(repo: FakeStudyingRepository) =
        RecoverStudySessionUseCase(createFinishStudyingUseCase(repo), repo)

    private fun backup(startedAt: Long, sessionId: String = "session-1") = StudyingSession(
        userId = "uid-1", tag = "태그", title = "화분", potId = "pot-1", time = hour,
        log = listOf("목표"), startedAt = startedAt, isPaused = false,
        status = StudyingSessionStatus.FINISHED, sessionId = sessionId, completed = listOf(true),
        tagId = "tag-1", level = "Lv.1", potType = PotType.DEFAULT_ID
    )

    private fun recentBackup() = backup(startedAt = System.currentTimeMillis() - 2 * day)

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
    fun `studying backup is marked FINISHED in backup and sent`() = runBlocking {
        val repo = FakeStudyingRepository()
        val session = recentBackup().copy(status = StudyingSessionStatus.STUDYING)

        assertEquals(Result.Success(StudySaveResult.Saved), createUseCase(repo)(session))

        assertEquals(listOf(session.copy(status = StudyingSessionStatus.FINISHED)), repo.savedLocalSessions)
        assertEquals(listOf(Triple("uid-1", "pot-1", "session-1")), repo.savedStudySessionKeys)
    }

    @Test
    fun `backup that needs no change is sent without saving backup again`() = runBlocking {
        val repo = FakeStudyingRepository()

        createUseCase(repo)(recentBackup())

        assertTrue(repo.savedLocalSessions.isEmpty())
        assertEquals(1, repo.savedStudyLogs.size)
    }

    @Test
    fun `backup without goals is sent with empty goals`() = runBlocking {
        val repo = FakeStudyingRepository()

        val result = createUseCase(repo)(recentBackup().copy(log = null, completed = emptyList()))

        assertEquals(Result.Success(StudySaveResult.Saved), result)
        assertTrue(repo.savedStudyLogs.single().contents.isEmpty())
        assertTrue(repo.savedStudyLogs.single().completedContents.isEmpty())
    }

    @Test
    fun `backup without completed values is backed up and sent as not completed`() = runBlocking {
        val repo = FakeStudyingRepository()

        createUseCase(repo)(recentBackup().copy(log = listOf("a", "b"), completed = emptyList()))

        assertEquals(listOf(false, false), repo.savedLocalSessions.single().completed)
        assertEquals(listOf(false, false), repo.savedStudyLogs.single().completedContents)
    }

    @Test
    fun `zero time backup is rejected as INVALID_TIME and cleared without sending`() = runBlocking {
        val repo = FakeStudyingRepository()

        val result = createUseCase(repo)(recentBackup().copy(time = 0L))

        assertEquals(Result.Success(StudySaveResult.Rejected(StudySaveRejection.INVALID_TIME)), result)
        assertTrue(repo.savedStudyLogs.isEmpty())
        assertEquals(1, repo.clearLocalSessionCalls)
    }

    @Test
    fun `already saved or rejected by server clears backup`() = runBlocking {
        val saveResults = listOf(StudySaveResult.AlreadySaved, StudySaveResult.Rejected(StudySaveRejection.POT_NOT_FOUND))
        for (saveResult in saveResults) {
            val repo = FakeStudyingRepository(saveStudySessionResult = Result.Success(saveResult))

            assertEquals(Result.Success(saveResult), createUseCase(repo)(recentBackup()))
            assertEquals(1, repo.clearLocalSessionCalls)
        }
    }

    @Test
    fun `failed backup save stops before sending`() = runBlocking {
        val failure = Result.Failure(AppError.Local())
        val repo = FakeStudyingRepository(saveLocalSessionResult = failure)

        val result = createUseCase(repo)(recentBackup().copy(sessionId = ""))

        assertEquals(failure, result)
        assertTrue(repo.savedStudyLogs.isEmpty())
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `failed save keeps backup`() = runBlocking {
        val failure = Result.Failure(AppError.Network())
        val repo = FakeStudyingRepository(saveStudySessionResult = failure)

        assertEquals(failure, createUseCase(repo)(recentBackup()))
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `missing user keeps backup without sending`() = runBlocking {
        val repo = FakeStudyingRepository()
        val useCase = RecoverStudySessionUseCase(createFinishStudyingUseCase(repo, user = null), repo)

        assertEquals(Result.Failure(AppError.UnknownUser()), useCase(recentBackup()))
        assertTrue(repo.savedStudyLogs.isEmpty())
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `failed backup clear is returned as failure`() = runBlocking {
        val failure = Result.Failure(AppError.Local())
        val repo = FakeStudyingRepository()
        repo.clearLocalSessionResult = failure

        assertEquals(failure, createUseCase(repo)(recentBackup()))
        assertEquals(1, repo.savedStudyLogs.size)
    }

    // 세션 ID가 없던 백업도 처음 복구할 때 만든 ID가 백업에 남아, 다시 복구하면 같은 ID로 보낸다 (중복 저장은 서버가 막음)
    @Test
    fun `pending backup is kept and recovering it again sends the same session id`() = runBlocking {
        val repo = FakeStudyingRepository(saveStudySessionResult = Result.Success(StudySaveResult.Pending))

        assertEquals(Result.Success(StudySaveResult.Pending), createUseCase(repo)(recentBackup().copy(sessionId = "")))
        assertEquals(0, repo.clearLocalSessionCalls)
        val keptBackup = repo.savedLocalSessions.single()
        assertTrue(keptBackup.sessionId.isNotBlank())

        repo.saveStudySessionResult = Result.Success(StudySaveResult.AlreadySaved)
        assertEquals(Result.Success(StudySaveResult.AlreadySaved), createUseCase(repo)(keptBackup))

        assertEquals(List(2) { Triple("uid-1", "pot-1", keptBackup.sessionId) }, repo.savedStudySessionKeys)
        assertEquals(1, repo.savedStudyLogs.distinct().size)
        assertEquals(1, repo.savedLocalSessions.size)
        assertEquals(1, repo.clearLocalSessionCalls)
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
