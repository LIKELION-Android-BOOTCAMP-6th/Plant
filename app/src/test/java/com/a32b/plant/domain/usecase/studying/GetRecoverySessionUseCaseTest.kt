package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 홈 복구 창에 띄울 백업이 있는지 판정 (#619)
 * [FakeStudyingRepository]는 대기열·서버 확인 결과를 넣지 않으면 호출될 때 실패하므로,
 * 결과를 넣지 않은 테스트는 그 확인 없이 끝난다는 것도 함께 확인한다
 */
class GetRecoverySessionUseCaseTest {

    private val repo = FakeStudyingRepository()
    private var sessionExpiredCalls = 0

    private val studying = StudyingSession(
        userId = "uid-1", tag = "태그", title = "화분", potId = "pot-1", time = 60_000L,
        log = listOf("목표"), startedAt = 1_000L, isPaused = false,
        status = StudyingSessionStatus.STUDYING, sessionId = "session-1", completed = listOf(true),
        tagId = "tag-1", level = "Lv.1", potType = PotType.DEFAULT_ID
    )
    private val finished = studying.copy(status = StudyingSessionStatus.FINISHED)

    private val none = Result.Success(null)

    private fun check(user: User? = User.create().copy(uid = "uid-1")): Result<StudyingSession?> = runBlocking {
        GetRecoverySessionUseCase(
            repo,
            EnsureCurrentUserUseCase(
                FakeUserRepository(user),
                object : SessionExpiredNotifier {
                    override fun notifySessionExpired(reason: SessionExpiredReason) {
                        sessionExpiredCalls++
                    }
                }
            )
        )()
    }

    @Test
    fun `공부 중 백업은 서버 확인 없이 복구 대상이다`() {
        repo.readLocalSessionResult = Result.Success(studying)

        assertEquals(Result.Success(studying), check())
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `세션 ID가 없는 이전 버전의 종료 백업은 서버 확인 없이 복구 대상이다`() {
        val session = finished.copy(sessionId = "")
        repo.readLocalSessionResult = Result.Success(session)

        assertEquals(Result.Success(session), check())
    }

    @Test
    fun `종료 백업이 서버에 없으면 복구 대상이다`() {
        repo.readLocalSessionResult = Result.Success(finished)
        repo.awaitPendingWritesResult = true
        repo.studySessionSavedResult = Result.Success(false)

        assertEquals(Result.Success(finished), check())
        assertEquals(listOf(Triple("uid-1", "pot-1", "session-1")), repo.studySessionSavedQueries)
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `종료 백업이 서버에 이미 있으면 백업을 지우고 복구하지 않는다`() {
        repo.readLocalSessionResult = Result.Success(finished)
        repo.awaitPendingWritesResult = true
        repo.studySessionSavedResult = Result.Success(true)

        assertEquals(none, check())
        assertEquals(1, repo.clearLocalSessionCalls)
    }

    @Test
    fun `이미 저장된 백업을 지우지 못해도 복구 대상이 아니고 다음에 다시 확인한다`() {
        repo.readLocalSessionResult = Result.Success(finished)
        repo.awaitPendingWritesResult = true
        repo.studySessionSavedResult = Result.Success(true)
        repo.clearLocalSessionResult = Result.Failure(AppError.Local())

        assertEquals(none, check())
        assertEquals(none, check())
        assertEquals(2, repo.studySessionSavedQueries.size)
        assertEquals(2, repo.clearLocalSessionCalls)
    }

    @Test
    fun `저장 요청이 대기 중이면(오프라인) 백업을 남겨 두고 판단을 미룬다`() {
        repo.readLocalSessionResult = Result.Success(finished)
        repo.awaitPendingWritesResult = false

        assertEquals(none, check())
        assertTrue(repo.studySessionSavedQueries.isEmpty())
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `서버 조회가 실패하면 백업을 남기고 복구 대상으로 본다`() {
        repo.readLocalSessionResult = Result.Success(finished)
        repo.awaitPendingWritesResult = true
        repo.studySessionSavedResult = Result.Failure(AppError.Network())

        assertEquals(Result.Success(finished), check())
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `백업이 없거나 다른 유저의 백업이면 복구 대상이 아니다`() {
        for (session in listOf(null, studying.copy(userId = "uid-2"), finished.copy(userId = "uid-2"))) {
            repo.readLocalSessionResult = Result.Success(session)
            assertEquals(none, check())
        }
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun `쌓인 시간이 0이면 복구 대상이 아니고 1ms라도 있으면 복구 대상이다`() {
        repo.readLocalSessionResult = Result.Success(studying.copy(time = 0L))
        assertEquals(none, check())

        repo.readLocalSessionResult = Result.Success(studying.copy(time = 1L))
        assertEquals(Result.Success(studying.copy(time = 1L)), check())
    }

    @Test
    fun `백업 읽기가 실패하면 실패를 돌려준다`() {
        val failure = Result.Failure(AppError.Local())
        repo.readLocalSessionResult = failure

        assertEquals(failure, check())
    }

    // 백업 읽기 결과를 넣지 않았으므로, 읽었다면 테스트가 실패한다
    @Test
    fun `로그인한 유저가 없으면 백업을 읽지 않고 세션 만료를 알린다`() {
        assertEquals(Result.Failure(AppError.UnknownUser()), check(user = null))
        assertEquals(1, sessionExpiredCalls)
    }
}
