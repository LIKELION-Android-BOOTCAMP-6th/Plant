package com.a32b.plant.fake

import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyLogRef
import com.a32b.plant.domain.model.StudyRewardStatus
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.model.StudyingGoalDraft
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.StudyingUsersSnapshot
import com.a32b.plant.domain.model.UnseenStudyReward
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** 테스트 공용 [StudyingRepository]. 테스트에서 쓰지 않는 함수는 호출되면 실패한다. */
class FakeStudyingRepository(
    var saveStudySessionResult: Result<StudySaveResult> = Result.Success(StudySaveResult.Saved),
    var saveLocalSessionResult: Result<Unit> = Result.Success(Unit),
    /** observeStudyingUser가 서버에서 확인한 목록으로 돌려줄 Flow (넘긴 개수와 관계없이 그대로) — 이것과 [studyingUsersSnapshots]를 모두 넣지 않으면 호출 시 실패 */
    var studyingUsers: Flow<List<StudyingUser>>? = null,
    /** observeUnseenStudyRewards가 돌려줄 Flow — 넣지 않으면 호출 시 실패 */
    var unseenStudyRewards: Flow<List<UnseenStudyReward>>? = null
) : StudyingRepository {
    var clearLocalSessionCalls = 0
    var clearLocalSessionResult: Result<Unit> = Result.Success(Unit)

    /** saveStudySession으로 보낸 학습 기록 (보낸 순서대로) */
    val savedStudyLogs = mutableListOf<StudyLog>()

    /** saveStudySession에 넘긴 (uid, 화분 ID, 세션 ID), [savedStudyLogs]와 같은 순서 */
    val savedStudySessionKeys = mutableListOf<Triple<String, String, String>>()

    /** saveLocalSession으로 저장한 백업 (저장한 순서대로) */
    val savedLocalSessions = mutableListOf<StudyingSession>()

    override suspend fun clearLocalSession(): Result<Unit> {
        clearLocalSessionCalls++
        return clearLocalSessionResult
    }

    override suspend fun saveStudySession(uid: String, potId: String, sessionId: String, log: StudyLog): Result<StudySaveResult> {
        savedStudyLogs += log
        savedStudySessionKeys += Triple(uid, potId, sessionId)
        return saveStudySessionResult
    }

    override suspend fun saveLocalSession(studying: StudyingSession): Result<Unit> {
        savedLocalSessions += studying
        return saveLocalSessionResult
    }

    /** updateLocalSessionTime으로 보낸 (세션 ID, 학습 시간) (보낸 순서대로) */
    val updatedLocalSessionTimes = mutableListOf<Pair<String, Long>>()

    override suspend fun updateLocalSessionTime(sessionId: String, time: Long): Result<Unit> {
        updatedLocalSessionTimes += sessionId to time
        return Result.Success(Unit)
    }

    /** readNotificationGuideShownDate가 돌려줄 값 */
    var notificationGuideShownDateResult: Result<LocalDate?> = Result.Success(null)
    var saveNotificationGuideShownDateResult: Result<Unit> = Result.Success(Unit)

    /** saveNotificationGuideShownDate로 저장한 날짜 (저장한 순서대로) */
    val savedNotificationGuideShownDates = mutableListOf<LocalDate>()

    override suspend fun readNotificationGuideShownDate(): Result<LocalDate?> = notificationGuideShownDateResult

    override suspend fun saveNotificationGuideShownDate(date: LocalDate): Result<Unit> {
        savedNotificationGuideShownDates += date
        return saveNotificationGuideShownDateResult
    }

    /** 서버 확인 여부까지 정해서 observeStudyingUser로 돌려줄 Flow — 넣으면 [studyingUsers]보다 먼저 쓴다 */
    var studyingUsersSnapshots: Flow<StudyingUsersSnapshot>? = null

    /** observeStudyingUser에 넘긴 (분류, 개수) (호출 순서대로) */
    val observedStudyingUserQueries = mutableListOf<Pair<String, Int>>()

    override fun observeStudyingUser(tag: String, limit: Int): Flow<StudyingUsersSnapshot> {
        observedStudyingUserQueries += tag to limit
        return studyingUsersSnapshots
            ?: studyingUsers?.map { StudyingUsersSnapshot(it, isFromServer = true) }
            ?: error("Unused")
    }

    /** getStudyingUsers 결과 — 넣지 않으면 호출 시 실패 */
    var studyingUsersResult: Result<List<StudyingUser>>? = null

    /** getStudyingUsers에 넘긴 (분류, 개수) (호출 순서대로) */
    val fetchedStudyingUserQueries = mutableListOf<Pair<String, Int>>()

    override suspend fun getStudyingUsers(tag: String, limit: Int): Result<List<StudyingUser>> {
        fetchedStudyingUserQueries += tag to limit
        return studyingUsersResult ?: error("Unused")
    }

    /** countStudyingUsers 결과 — 호출마다 앞에서 하나씩 꺼낸다. 비어 있으면 호출 시 실패 */
    val countResults = ArrayDeque<Result<Long>>()

    /** countStudyingUsers에 넘긴 (분류, 기준 시각) (호출 순서대로) */
    val countQueries = mutableListOf<Pair<String, Long>>()

    override suspend fun countStudyingUsers(tag: String, updatedAfterMs: Long): Result<Long> {
        countQueries += tag to updatedAfterMs
        return countResults.removeFirstOrNull() ?: error("countResults가 비어 있음")
    }

    /** readLocalSession 결과 — 넣지 않으면 호출 시 실패 */
    var readLocalSessionResult: Result<StudyingSession?>? = null

    /** awaitPendingWrites가 돌려줄 값 — 넣지 않으면 호출 시 실패 */
    var awaitPendingWritesResult: Boolean? = null

    /** isStudySessionSaved 결과 — 넣지 않으면 호출 시 실패 */
    var studySessionSavedResult: Result<Boolean>? = null

    /** isStudySessionSaved에 넘긴 (uid, 화분 ID, 세션 ID) (호출 순서대로) */
    val studySessionSavedQueries = mutableListOf<Triple<String, String, String>>()

    override suspend fun readLocalSession(): Result<StudyingSession?> = readLocalSessionResult ?: error("Unused")

    override suspend fun awaitPendingWrites(): Boolean = awaitPendingWritesResult ?: error("Unused")

    override suspend fun isStudySessionSaved(uid: String, potId: String, sessionId: String): Result<Boolean> {
        studySessionSavedQueries += Triple(uid, potId, sessionId)
        return studySessionSavedResult ?: error("Unused")
    }

    /** saveStudyingUser로 등록한 "공부 중" 표시 (보낸 순서대로) */
    val savedStudyingUsers = mutableListOf<StudyingUser>()

    override suspend fun saveStudyingUser(user: StudyingUser): Result<Unit> {
        savedStudyingUsers += user
        return Result.Success(Unit)
    }

    override fun observeStudyReward(uid: String, potId: String, sessionId: String): Flow<StudyRewardStatus?> = error("Unused")
    override fun observeUnseenStudyRewards(uid: String): Flow<List<UnseenStudyReward>> =
        unseenStudyRewards ?: error("Unused")
    override suspend fun markStudyRewardsSeen(uid: String, refs: List<StudyLogRef>): Result<Unit> = error("Unused")

    var deleteStudyingUserCalls = 0

    override suspend fun deleteStudyingUserInfo(): Result<Unit> {
        deleteStudyingUserCalls++
        return Result.Success(Unit)
    }

    override suspend fun saveLocalGoalDraft(draft: StudyingGoalDraft): Result<Unit> = error("Unused")
    override suspend fun readLocalGoalDraft(): Result<StudyingGoalDraft?> = error("Unused")
    override suspend fun clearLocalGoalDraft(): Result<Unit> = error("Unused")
}
