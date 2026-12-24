package com.a32b.plant.data.source.remote.studying

import com.a32b.plant.data.model.StudyLogDto
import com.a32b.plant.data.model.StudyLogWithPotDto
import com.a32b.plant.data.model.StudySaveStateDto
import com.a32b.plant.data.model.StudyingUserDto
import com.google.android.gms.tasks.Task
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow

interface StudyingRemoteDataSource {

    /** 같은 분류(tag)로 공부 중인 사람 구독 — 저장된 공부 시간 내림차순 [limit]명 */
    fun observeStudyingUser(tag: String, limit: Long) : Flow<ObserveStudyingUsersResult>

    /** 지금 로그인한 사용자가 있는지 — 끊긴 구독을 다시 붙일지 정할 때 쓴다 (#943) */
    fun isSignedIn(): Boolean

    /** 같은 분류(tag)로 공부 중인 사람 한 번 조회 — 서버에서만 읽는다 (오프라인이면 실패, #893 "더 보기") */
    suspend fun getStudyingUsers(tag: String, limit: Long): List<StudyingUserDto>

    /** 같은 분류(tag)에서 updatedAt이 [updatedAfter]보다 나중인 문서 개수 — 서버 집계 (#893) */
    suspend fun countStudyingUsers(tag: String, updatedAfter: Timestamp): Long

    /**
     * "공부 중" 표시 등록·갱신 — 문서 전체를 덮어쓰고 updatedAt = 서버 시각
     * 예약 함수가 오래된 문서를 지운 뒤에도 다시 만들 수 있도록 update가 아닌 set을 쓴다 (#525)
     */
    suspend fun saveStudyingUser(user: StudyingUserDto)

    /**
     * 학습 기록 저장 batch 시작 — 기다리지 않고 Task를 그대로 돌려준다 (기다리는 시간은 Repository가 정함)
     * logs/{sessionId} 생성 + 화분·유저 학습 시간 누적 (firestore.rules의 학습 기록 저장 검증과 짝)
     */
    fun saveStudySession(uid: String, potId: String, sessionId: String, log: StudyLogDto): Task<Void>

    /** 저장 거부 사유 판단용 서버 상태 (기록·화분·유저를 서버에서 읽음) */
    suspend fun getStudySaveState(uid: String, potId: String, sessionId: String): StudySaveStateDto

    /** 서버에 학습 기록이 있는지 (캐시 아님) */
    suspend fun existsStudyLogOnServer(uid: String, potId: String, sessionId: String): Boolean

    /** 학습 기록 하나 구독 — 문서가 없으면 null */
    fun observeStudyLog(uid: String, potId: String, sessionId: String): Flow<StudyLogDto?>

    /** 지급됐지만 확인하지 않은 보상이 있는 기록 구독 (collectionGroup) */
    fun observeUnseenRewardLogs(uid: String): Flow<List<StudyLogWithPotDto>>

    /** 기록들([potId] to [logId])의 rewardSeen = true — 기다리지 않고 Task를 그대로 돌려준다 */
    fun markRewardsSeen(uid: String, logs: List<Pair<String, String>>): Task<Void>

    /** 학습 종료 후 유저 정보 삭제*/
    suspend fun deleteStudyingUserInfo()
}
