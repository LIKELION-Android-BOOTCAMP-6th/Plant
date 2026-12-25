package com.a32b.plant.domain.repository

import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyLogRef
import com.a32b.plant.domain.model.StudyRewardStatus
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.model.StudyingGoalDraft
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.StudyingUsersSnapshot
import com.a32b.plant.domain.model.UnseenStudyReward
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

interface StudyingRepository {

    /**
     * 같은 분류(tag)로 공부 중인 사용자 구독 — 저장된 공부 시간 내림차순 [limit]명
     * - 권한 거부로 끊기면 로그인해 있는 동안 정해진 횟수까지 다시 구독하고, 그 밖의 오류이거나 횟수를 넘으면 로그만 남기고 Flow가 끝난다 (#943)
     * - 끊길 때 그 구독에서 받은 목록이 있으면 isFromServer만 false로 바꿔 한 번 더 보낸다 (#1028)
     */
    fun observeStudyingUser(tag: String, limit: Int): Flow<StudyingUsersSnapshot>

    /** 같은 분류(tag)로 공부 중인 사용자 한 번 조회 (서버만, 오프라인이면 실패) — 공부 화면 "더 보기" (#893) */
    suspend fun getStudyingUsers(tag: String, limit: Int): Result<List<StudyingUser>>

    /**
     * 같은 분류(tag)에서 [updatedAfterMs] 뒤에 갱신된 "공부 중" 문서 수 — 서버 집계 (#893)
     * 실패(오프라인 등)는 로그만 남기고 [Result.Failure]
     */
    suspend fun countStudyingUsers(tag: String, updatedAfterMs: Long): Result<Long>

    /**
     * "공부 중" 표시(studying/{uid}) 등록·갱신 — 공부 시작·재개 시와 공부 중 10분마다 호출 (#615)
     * 문서가 없어도(일시정지로 삭제, 예약 함수가 정리) 다시 만든다 (#525)
     */
    suspend fun saveStudyingUser(user: StudyingUser): Result<Unit>

    /**
     * 학습 기록 저장 — 기록(logs/{sessionId}) 생성과 화분·유저 학습 시간 누적을 batch 하나로 쓴다 (#453)
     * 오프라인이면 기기 캐시에 바로 반영되고 [StudySaveResult.Pending]을 반환한다 (연결되면 전송됨, 재전송 금지)
     * 보안 규칙이 거부하면 서버 상태를 조회해 [StudySaveResult.AlreadySaved] / [StudySaveResult.Rejected]로 구분한다
     * 사유를 찾지 못한 거부는 시간이 지나면 통과할 수 있어(기기 시계가 빠름 등) [Result.Failure]로 돌려준다 → 호출부는 백업 유지
     */
    suspend fun saveStudySession(uid: String, potId: String, sessionId: String, log: StudyLog): Result<StudySaveResult>

    /**
     * 지금까지 보낸 쓰기가 서버에서 처리될 때까지 잠시 기다린다
     * false(오프라인 등)면 서버 상태로 판단하지 말 것 — 대기열에 저장 요청이 남아 있을 수 있음
     */
    suspend fun awaitPendingWrites(): Boolean

    /** 서버에 이 세션의 학습 기록이 있는지 (캐시가 아닌 서버 조회) */
    suspend fun isStudySessionSaved(uid: String, potId: String, sessionId: String): Result<Boolean>

    /**
     * 학습 기록 하나의 보상 지급 상태 구독 — 기록이 없으면(아직 저장 전, 거부돼 되돌아감, 삭제) null
     * 리스너 에러는 Flow 예외로 전달되므로 호출부에서 catch
     */
    fun observeStudyReward(uid: String, potId: String, sessionId: String): Flow<StudyRewardStatus?>

    /**
     * 지급됐지만 아직 확인하지 않은 학습 보상 구독 (rewardStatus == granted && rewardSeen == false)
     * 리스너 에러는 Flow 예외로 전달되므로 호출부에서 catch
     */
    fun observeUnseenStudyRewards(uid: String): Flow<List<UnseenStudyReward>>

    /** 보상을 확인했다고 표시 (rewardSeen = true) — 오프라인이면 기기 캐시에 먼저 반영되고 연결되면 전송 */
    suspend fun markStudyRewardsSeen(uid: String, refs: List<StudyLogRef>): Result<Unit>

    /** 학습 종료 시 유저 정보 삭제 */
    suspend fun deleteStudyingUserInfo(): Result<Unit>

    /** 로컬 DB 저장/읽기/삭제 */
    suspend fun saveLocalSession(studying : StudyingSession): Result<Unit>

    suspend fun readLocalSession(): Result<StudyingSession?>

    /**
     * 공부 중인 세션 백업의 학습 시간만 갱신 (타이머 서비스의 주기 저장, #668)
     * 같은 세션(sessionId)·공부 중(STUDYING)·일시정지 아님일 때만 쓰고, 아니면 아무것도 하지 않고 성공을 돌려준다
     */
    suspend fun updateLocalSessionTime(sessionId: String, time: Long): Result<Unit>

    suspend fun clearLocalSession(): Result<Unit>

    /** 목표 입력 창 임시 글 로컬 저장/읽기/삭제 */
    suspend fun saveLocalGoalDraft(draft: StudyingGoalDraft): Result<Unit>

    suspend fun readLocalGoalDraft(): Result<StudyingGoalDraft?>

    suspend fun clearLocalGoalDraft(): Result<Unit>

    /**
     * 학습 화면 알림 설정 안내를 마지막으로 띄운 날 읽기/저장 (#610)
     * 세션 백업과 달리 기기 설정 저장소에 둬서 학습을 끝내 백업을 지워도 남는다
     */
    suspend fun readNotificationGuideShownDate(): Result<LocalDate?>

    suspend fun saveNotificationGuideShownDate(date: LocalDate): Result<Unit>

}
