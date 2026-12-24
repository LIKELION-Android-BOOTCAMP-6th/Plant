package com.a32b.plant.data.source.remote.user

import com.a32b.plant.data.model.UserDto
import com.a32b.plant.data.model.AttendanceResultDto
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.flow.Flow

interface UserRemoteDataSource {

    suspend fun getUser(uid: String): UserDto?
    suspend fun getUserFromServer(uid: String): UserDto?
    suspend fun getUserFromCache(uid: String): UserDto?
    fun observeUser(uid: String): Flow<UserDto?>
    suspend fun createUser(uid: String, user: UserDto)
    /**
     * 닉네임 등록 + 첫 로그인 완료(필수 동의 시각 consentedAt 포함, #661)를 한 트랜잭션으로 처리하고, 확인한 서버 상태를 반환.
     * 서버 문서의 isFirstLogin이 이미 false면 닉네임과 상관없이 쓰기 없이 AlreadyCompleted(서버의 닉네임)를 반환한다
     */
    suspend fun completeFirstLogin(uid: String, nickname: String): CompleteFirstLoginResult
    /** 닉네임 중복 확인·새 닉네임 문서 생성·이전 닉네임 문서 삭제와 users 수정을 한 트랜잭션으로 처리하고, 확인한 서버 상태를 반환 */
    suspend fun updateProfile(uid: String, nickname: String, profileImg: String): UpdateProfileResult
    /** 출석 체크 함수 호출. 판정·저장·보상 지급은 서버가 서버 시각 기준으로 한다 (#531) */
    suspend fun checkAttendance(): AttendanceResultDto
    /** 출석 함수를 미리 깨우는 준비 요청. 출석은 처리되지 않는다 (#1027) */
    suspend fun warmUpAttendance()
    suspend fun updateSessionToken(uid: String, token: String?)
    /** 대표 화분 저장 쓰기를 시작하고, 서버 반영을 나타내는 Task를 돌려준다. (오프라인이면 Task가 끝나지 않음, #627) */
    fun updateLastSelectedPot(uid: String, potId: String): Task<Void>
}
