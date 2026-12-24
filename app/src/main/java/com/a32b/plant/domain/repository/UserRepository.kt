package com.a32b.plant.domain.repository

import com.a32b.plant.domain.model.AttendanceDecision
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.UserSnapshot
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredReason
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface UserRepository {

    val currentUser: StateFlow<User?>

    /** 계정과 무관한 기기 설정의 다크모드 여부를 구독한다. */
    fun observeDarkMode(): Flow<Boolean>

    /**
     * 로그인 세션을 시작한다. user를 즉시 반영하고, users/{uid} 문서를 실시간 구독해 계속 최신화한다.
     * 기기의 로그인 상태도 구독해 해제되면 세션 만료로 처리한다 (#842).
     */
    fun startUserSession(user: User)

    /** 로그인 세션을 종료한다. 구독을 해제하고 currentUser를 비운다. */
    fun endUserSession()

    /**
     * 세션 구독이 만료(중복 로그인, 유저 문서 삭제, 기기 로그인 해제(#842))를 감지했지만 아직 endUserSession으로 처리되지 않았다면
     * 그 사유를 돌려주고 비운다. 없으면 null. startUserSession으로 새 세션이 시작돼도 비워진다.
     * Activity만 종료되고 프로세스가 살아 있는 동안 감지된 만료를 다음 자동 로그인이 이어받는 데 쓴다 (#509).
     */
    fun takeExpiredSessionReason(): SessionExpiredReason?

    /**
     * 대표 화분을 저장한다. 제한 시간 안에 서버 응답이 없으면(대부분 오프라인) [SaveResult.Pending]으로 성공 처리하며,
     * 쓰기는 대기열에 남아 연결되면 전송된다 (#627). 제한 시간 안에 확인된 실패(서버 거부 등)는 로그를 남기고
     * Result.Failure로 반환한다. Pending을 반환한 뒤의 거부는 호출한 쪽에 알리지 않는다.
     */
    suspend fun updateLastSelectedPot(uid: String, potId: String): Result<SaveResult>

    suspend fun getUser(uid: String): Result<User?>
    /** 서버 조회를 먼저 시도하고, 오프라인이거나 시간이 초과되면 로컬 캐시에서 읽는다. */
    suspend fun getUserPreferringServer(uid: String): Result<UserSnapshot>
    suspend fun createUser(uid: String): Result<User>
    /**
     * 닉네임 중복 검사 + 닉네임 등록 + 첫 로그인 완료를 한 번에(원자적으로) 처리한다.
     * 첫 로그인 완료와 함께 필수 동의 시각(consentedAt, 서버 시각)을 저장하므로, 필수 항목 동의를 확인한 뒤에만 호출한다 (#661).
     * 성공하면 저장된 닉네임을 반환한다. 서버에서 이미 첫 로그인이 완료된 상태(이전 시도가 시간 초과 뒤 반영됨 등)면
     * 아무것도 쓰지 않고 성공으로 처리하며, 이때는 입력한 [nickname]이 아니라 서버에 저장돼 있는 닉네임을 반환한다.
     *
     * 실패 시 [AppError.NicknameTaken] (이미 있는 닉네임), [AppError.Network] (오프라인·시간 초과),
     * [AppError.Custom] (그 외 저장 실패)를 반환한다.
     */
    suspend fun completeFirstLogin(uid: String, nickname: String): Result<String>

    suspend fun updateDarkMode(isDarkMode: Boolean): Result<Unit>
    /**
     * 닉네임·프로필 이미지를 한 트랜잭션으로 변경한다. 오프라인이면 기기 대기열에 남기지 않고 실패하며, 일부만 반영되는 상태는 만들지 않는다.
     *
     * 실패 시 [AppError.NicknameTaken] (다른 사용자가 사용 중), [AppError.Network] (오프라인·시간 초과),
     * [AppError.Custom] (그 외 저장 실패)를 반환한다.
     * 시간 초과로 [AppError.Network]를 반환해도 서버에는 뒤늦게 반영될 수 있다.
     * 이미 같은 값으로 반영된 상태면 성공으로 처리한다.
     */
    suspend fun updateProfile(user: User): Result<Unit>
    /**
     * 출석 체크 (#531). 서버 함수가 서버 시각(KST 00:00 기준)으로 판정·저장·보상 지급을 한다 (온라인 전용).
     * 사용자는 서버가 로그인 토큰으로 확인하므로 uid를 받지 않는다.
     *
     * 이미 오늘 출석했거나 이번 달을 다 채운 경우도 서버가 판정한 결과이므로 성공으로 반환한다 (#882).
     * 응답에 담긴 서버 시각은 ServerDateTracker에 저장된다.
     *
     * 실패 시 [AppError.UnknownUser] (users 문서 없음),
     * [AppError.Network] (오프라인·시간 초과 — 서버에는 반영됐을 수 있음), [AppError.Auth], [AppError.Server]를 반환한다.
     */
    suspend fun checkAttendance(): Result<AttendanceDecision>
    /**
     * [checkAttendance]가 빨리 끝나도록 서버 함수를 미리 깨운다 (#1027). 출석 기록과 보상은 바뀌지 않는다.
     * 실패해도 출석은 그대로 할 수 있으므로 화면에 알리지 않는다.
     */
    suspend fun warmUpAttendance(): Result<Unit>
    /**
     * 세션 토큰을 저장한다. 제한 시간 안에 서버 응답이 없어도 쓰기는 큐에 남아 나중에 반영되므로 성공으로 반환한다.
     * 뒤늦게 반영되면 다른 기기를 로그아웃시킬 수 있으므로, 사용자가 직접 로그인한 경우가 아닌 자동 진입에서는
     * 서버 응답을 확인한 뒤에 호출할 것.
     */
    suspend fun updateSessionToken(uid: String, token: String?): Result<Unit>

}
