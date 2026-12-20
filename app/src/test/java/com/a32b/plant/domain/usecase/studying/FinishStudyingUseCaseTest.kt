package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.StudySaveRejection
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 학습 기록 저장 전 사전 검사 — 시작 시각 7일 하한 (#633)
 * 보안 규칙이 거부할 기록은 보내지 않고 거부로 돌려주는지 확인한다
 * 유저·세션 ID가 없는 경우, 저장 실패, 같은 세션을 두 번 보내는 경우도 확인한다 (#619)
 */
class FinishStudyingUseCaseTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    private suspend fun finish(repo: FakeStudyingRepository, startedAt: Long, time: Long = hour) =
        createFinishStudyingUseCase(repo)("pot-1", "session-1", "제목", listOf("목표"), listOf(true), time, startedAt)

    @Test
    fun `just finished session is sent (no regression)`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = System.currentTimeMillis() - hour - minute)
        assertEquals(Result.Success(StudySaveResult.Saved), result)
        assertEquals(1, repo.savedStudyLogs.size)
    }

    @Test
    fun `session started within 7 days is sent`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = System.currentTimeMillis() - 7 * day + minute)
        assertEquals(Result.Success(StudySaveResult.Saved), result)
        assertEquals(1, repo.savedStudyLogs.size)
    }

    @Test
    fun `session started more than 7 days ago is rejected as TOO_OLD without sending`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = System.currentTimeMillis() - 7 * day - minute)
        assertEquals(Result.Success(StudySaveResult.Rejected(StudySaveRejection.TOO_OLD)), result)
        assertTrue(repo.savedStudyLogs.isEmpty())
    }

    @Test
    fun `session started in 1970 is rejected as TOO_OLD without sending`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = 0L)
        assertEquals(Result.Success(StudySaveResult.Rejected(StudySaveRejection.TOO_OLD)), result)
        assertTrue(repo.savedStudyLogs.isEmpty())
    }

    @Test
    fun `invalid time is still checked first`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = 0L, time = 0L)
        assertEquals(Result.Success(StudySaveResult.Rejected(StudySaveRejection.INVALID_TIME)), result)
    }

    // 24시간 상한 (#623) — 아래 두 테스트는 종료 시각(시작 + 학습 시간)이 지금보다 미래가 되지 않게 시작 시각을 30시간 전으로 둔다
    @Test
    fun `time over 24 hours is sent capped to 24 hours instead of rejected`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = System.currentTimeMillis() - 30 * hour, time = 25 * hour)
        assertEquals(Result.Success(StudySaveResult.Saved), result)
        assertEquals(StudyLog.MAX_STUDYING_TIME_MS, repo.savedStudyLogs.single().studyingTime)
    }

    @Test
    fun `time of exactly 24 hours is sent as is`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = System.currentTimeMillis() - 30 * hour, time = day)
        assertEquals(Result.Success(StudySaveResult.Saved), result)
        assertEquals(day, repo.savedStudyLogs.single().studyingTime)
    }

    @Test
    fun `time over 24 hours started more than 7 days ago is still TOO_OLD`() = runBlocking {
        val repo = FakeStudyingRepository()
        val result = finish(repo, startedAt = System.currentTimeMillis() - 8 * day, time = 25 * hour)
        assertEquals(Result.Success(StudySaveResult.Rejected(StudySaveRejection.TOO_OLD)), result)
        assertTrue(repo.savedStudyLogs.isEmpty())
    }

    @Test
    fun `session is sent with current user, pot, session id and log values`() = runBlocking {
        val repo = FakeStudyingRepository()
        val startedAt = System.currentTimeMillis() - 2 * hour

        finish(repo, startedAt)

        assertEquals(listOf(Triple("uid-1", "pot-1", "session-1")), repo.savedStudySessionKeys)
        assertEquals(
            listOf(StudyLog.write("제목", listOf("목표"), listOf(true), hour, startedAt)),
            repo.savedStudyLogs
        )
    }

    @Test
    fun `missing user expires session without sending`() = runBlocking {
        var sessionExpiredCalls = 0
        val repo = FakeStudyingRepository()
        val useCase = createFinishStudyingUseCase(repo, user = null, onSessionExpired = { sessionExpiredCalls++ })

        val result = useCase(
            "pot-1", "session-1", "제목", listOf("목표"), listOf(true), hour, System.currentTimeMillis() - 2 * hour
        )

        assertEquals(Result.Failure(AppError.UnknownUser()), result)
        assertEquals(1, sessionExpiredCalls)
        assertTrue(repo.savedStudyLogs.isEmpty())
    }

    @Test
    fun `blank session id fails without sending`() = runBlocking {
        for (sessionId in listOf("", " ")) {
            val repo = FakeStudyingRepository()

            val result = createFinishStudyingUseCase(repo)(
                "pot-1", sessionId, "제목", listOf("목표"), listOf(true), hour, System.currentTimeMillis() - 2 * hour
            )

            assertEquals(Result.Failure(AppError.Unknown()), result)
            assertTrue(repo.savedStudyLogs.isEmpty())
        }
    }

    @Test
    fun `zero or negative time is rejected and 1ms is sent`() = runBlocking {
        val repo = FakeStudyingRepository()
        val startedAt = System.currentTimeMillis() - hour

        for (time in listOf(-1L, 0L)) {
            assertEquals(
                Result.Success(StudySaveResult.Rejected(StudySaveRejection.INVALID_TIME)),
                finish(repo, startedAt, time)
            )
        }
        assertTrue(repo.savedStudyLogs.isEmpty())

        assertEquals(Result.Success(StudySaveResult.Saved), finish(repo, startedAt, time = 1L))
        assertEquals(1L, repo.savedStudyLogs.single().studyingTime)
    }

    @Test
    fun `completed is fitted to the number of goals`() = runBlocking {
        // 목표, 완료 상태, 보내야 할 완료 상태
        val cases = listOf(
            Triple(listOf("a", "b", "c"), listOf(true), listOf(true, false, false)),
            Triple(listOf("a"), listOf(false, true), listOf(false)),
            Triple(emptyList(), listOf(true), emptyList())
        )
        for ((goals, completed, expected) in cases) {
            val repo = FakeStudyingRepository()

            createFinishStudyingUseCase(repo)(
                "pot-1", "session-1", "제목", goals, completed, hour, System.currentTimeMillis() - 2 * hour
            )

            assertEquals(goals, repo.savedStudyLogs.single().contents)
            assertEquals(expected, repo.savedStudyLogs.single().completedContents)
        }
    }

    @Test
    fun `repository result is returned as is`() = runBlocking {
        val results = listOf(
            Result.Failure(AppError.Network()),
            Result.Success(StudySaveResult.Pending),
            Result.Success(StudySaveResult.Rejected(StudySaveRejection.OVERLAPPED))
        )
        for (expected in results) {
            val repo = FakeStudyingRepository(saveStudySessionResult = expected)
            assertEquals(expected, finish(repo, startedAt = System.currentTimeMillis() - 2 * hour))
        }
    }

    // 시간이 두 번 더해지지 않게 막는 것은 서버(보안 규칙)다. 여기서는 그 전제인 "같은 세션 ID로 보냄"까지만 확인한다
    @Test
    fun `finishing the same session twice sends the same session id and returns AlreadySaved`() = runBlocking {
        val repo = FakeStudyingRepository()
        val startedAt = System.currentTimeMillis() - 2 * hour

        assertEquals(Result.Success(StudySaveResult.Saved), finish(repo, startedAt))
        repo.saveStudySessionResult = Result.Success(StudySaveResult.AlreadySaved)
        assertEquals(Result.Success(StudySaveResult.AlreadySaved), finish(repo, startedAt))

        assertEquals(List(2) { Triple("uid-1", "pot-1", "session-1") }, repo.savedStudySessionKeys)
        assertEquals(1, repo.savedStudyLogs.distinct().size)
    }

    @Test
    fun `TOO_OLD message tells the same period as the constant`() {
        // 문구 전체는 고정하지 않는다 (문구 톤 통일·문자열 리소스 이동 #646에서 바뀔 수 있음)
        assertTrue(StudySaveRejection.TOO_OLD.message.contains("${StudyLog.MAX_OFFLINE_SYNC_DAYS}일"))
    }
}

/** 테스트용 [FinishStudyingUseCase] — 기본은 로그인한 유저(uid-1)가 있는 상태, [user]가 null이면 유저가 없는 상태 */
internal fun createFinishStudyingUseCase(
    repo: FakeStudyingRepository,
    user: User? = User.create().copy(uid = "uid-1"),
    onSessionExpired: () -> Unit = {}
) = FinishStudyingUseCase(
    repo,
    EnsureCurrentUserUseCase(
        FakeUserRepository(user),
        object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = onSessionExpired()
        }
    )
)
