package com.a32b.plant.data.repository

import android.util.Log
import com.a32b.plant.core.util.ServerDateTracker
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.data.error.toFunctionsAppError
import com.a32b.plant.data.firestore.WriteResult
import com.a32b.plant.data.firestore.awaitServerWrite
import com.a32b.plant.data.mapper.toDomain
import com.a32b.plant.data.mapper.toDto
import com.a32b.plant.data.source.local.SettingsLocalDataSource
import com.a32b.plant.data.source.remote.auth.AuthRemoteDataSource
import com.a32b.plant.data.source.remote.user.CompleteFirstLoginResult
import com.a32b.plant.data.source.remote.user.UpdateProfileResult
import com.a32b.plant.data.source.remote.user.UserRemoteDataSource
import com.a32b.plant.di.qualifier.ApplicationScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.AttendanceDecision
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.UserSnapshot
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

private const val COMPLETE_FIRST_LOGIN_TIMEOUT_MS = 10_000L
private const val UPDATE_PROFILE_TIMEOUT_MS = 10_000L
private const val GET_USER_SERVER_TIMEOUT_MS = 2_000L
private const val SESSION_TOKEN_WRITE_TIMEOUT_MS = 1_500L
// 화분 쓰기(PotRepositoryImpl.WRITE_TIMEOUT)와 같은 5초
private val LAST_SELECTED_POT_WRITE_TIMEOUT = 5.seconds

// 출석 함수가 users 문서가 없을 때 보내는 details.reason (functions/index.js checkAttendance)
private const val ATTENDANCE_USER_NOT_FOUND_REASON = "USER_NOT_FOUND"

@Singleton
class UserRepositoryImpl @Inject constructor(
    private val userRemoteDataSource: UserRemoteDataSource,
    private val authRemoteDataSource: AuthRemoteDataSource,
    private val settingsLocalDataSource: SettingsLocalDataSource,
    private val sessionExpiredNotifier: SessionExpiredNotifier,
    private val serverDateTracker: ServerDateTracker,
    @param:ApplicationScope private val scope: CoroutineScope
) : UserRepository {
    private val _currentUser = MutableStateFlow<User?>(null)
    private var sessionJob: Job? = null
    @Volatile
    private var localSessionToken: String? = null
    // 이 기기가 저장 중인 새 토큰. 세션이 다시 시작되기 전까지 리스너가 이 토큰을 다른 기기 로그인으로 오인하지 않게 한다 (#509)
    @Volatile
    private var pendingSessionToken: String? = null
    // 리스너가 감지한 세션 만료 중 아직 로그아웃 처리(endUserSession)되지 않은 사유
    @Volatile
    private var expiredSessionReason: SessionExpiredReason? = null
    // 읽기 실패와 재구독 사이에도 마지막 정상 테마를 유지한다. 영구 저장은 DataStore가 담당한다.
    private val lastKnownDarkMode = MutableStateFlow(false)

    override val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    override fun observeDarkMode(): Flow<Boolean> =
        settingsLocalDataSource.isDarkMode
            // 저장한 적이 없으면 라이트 모드로 본다.
            .map { isDarkMode -> isDarkMode ?: false }
            .distinctUntilChanged()
            .onEach { isDarkMode -> lastKnownDarkMode.value = isDarkMode }
            .catch { e ->
                Log.e("UserRepository", "다크모드 설정을 불러오지 못했습니다.", e)
                // 최초 읽기 실패에도 값을 전달해 화면이 로딩 상태에 머물지 않게 한다.
                emit(lastKnownDarkMode.value)
            }

    override fun startUserSession(user: User) {
        // 새 세션이 시작되면 이전 세션의 만료 사유는 더 이상 의미가 없다.
        expiredSessionReason = null
        // 초기값을 즉시 세팅해 HomeViewModel 등이 init에서 currentUser.value를
        // 곧바로 읽어도 null로 오인해 로그인 에러 처리하지 않도록 한다.
        _currentUser.value = user
        localSessionToken = user.activeSessionToken
        // 새 세션이 시작되면 저장 중이던 토큰 표시는 필요 없으므로 비운다 (자동 로그인·로그인에서는 위에서 이 세션의 토큰으로 넘어감)
        pendingSessionToken = null

        sessionJob?.cancel()
        sessionJob = scope.launch {
            // 서버에서 Auth 계정이 삭제되면 SDK가 토큰 갱신에 실패하며 스스로 로그아웃하고,
            // 이후 아래 Firestore 구독은 PERMISSION_DENIED로 끝나 흡수되므로 세션 만료를 알 수 없다 (#842).
            // 그래서 기기의 로그인 상태를 따로 구독해 로그아웃되면 세션 만료로 처리한다.
            // 앱이 직접 하는 로그아웃(signOut)은 endUserSession()으로 이 구독을 먼저 끊은 뒤 하므로 여기에 오지 않는다.
            // 탈퇴는 재인증 전에 이 구독을 끊으므로, 세션을 끊어 둔 동안 SDK가 스스로 로그아웃해도 여기에 오지 않는다 (#902).
            // 탈퇴가 끝나지 않아 세션을 다시 시작한 뒤에 로그아웃 상태이면(이미 로그아웃했거나 그 뒤에 로그아웃) 여기서 만료 처리된다.
            // 네트워크 오류로는 SDK가 로그아웃하지 않으므로 오프라인·일시 오류는 만료로 보지 않는다.
            launch {
                authRemoteDataSource.observeAuthUid().first { uid -> uid == null }
                Log.w("UserRepository", "기기의 로그인 상태가 해제됨 (서버에서 계정이 삭제됐을 수 있음)")
                expireUserSession(SessionExpiredReason.USER_NOT_FOUND)
            }
            userRemoteDataSource.observeUser(user.uid)
                // 로그아웃/회원탈퇴 시 인증 토큰이 먼저 무효화되면 서버가 PERMISSION_DENIED를
                // 반환할 수 있다. 리스너 에러가 이 스코프 밖으로 전파되면 앱 전체가 죽으므로
                // 여기서 흡수한다. (endUserSession으로 정상 종료되는 경로와는 별개의 방어선)
                .catch { e -> Log.e("UserRepository", "currentUser 실시간 구독 실패: ${e.message}", e) }
                .collect { dto ->
                    if (dto == null) {
                        // Firestore 유저 문서가 삭제된 경우
                        expireUserSession(SessionExpiredReason.USER_NOT_FOUND)
                        return@collect
                    }
                    val remoteToken = dto.activeSessionToken
                    val currentToken = localSessionToken
                    // 이 기기가 저장 중인 토큰(pendingSessionToken)도 자기 토큰으로 본다.
                    // Activity만 종료되고 살아 있던 이전 리스너가 재실행 시 자동 로그인의 토큰 저장을 받는 경우 (#509)
                    if (currentToken != null && remoteToken != null &&
                        remoteToken != currentToken && remoteToken != pendingSessionToken
                    ) {
                        // authRepository.signOut()은 이벤트를 받은 MainActivity의 signOutUseCase()에서 처리된다.
                        expireUserSession(SessionExpiredReason.DUPLICATE_LOGIN)
                        return@collect
                    }
                    _currentUser.value = dto.toDomain()
                }
        }
    }

    private fun stopUserSession() {
        sessionJob?.cancel()
        sessionJob = null
        _currentUser.value = null
        localSessionToken = null
        pendingSessionToken = null
    }

    /**
     * 리스너가 세션 만료를 감지했을 때 세션을 정리하고 사유를 남긴 뒤 이벤트를 보낸다.
     * 리스너를 먼저 종료해야 이후 스냅샷에서 이벤트가 반복 발생하지 않는다.
     * 사유는 이벤트를 처리할 화면이 없을 때(Activity만 종료되고 프로세스는 살아 있는 경우)
     * 다음 자동 로그인이 이어받을 수 있도록 남겨 둔다 (#509).
     */
    private fun expireUserSession(reason: SessionExpiredReason) {
        stopUserSession()
        expiredSessionReason = reason
        sessionExpiredNotifier.notifySessionExpired(reason)
    }

    override fun endUserSession() {
        // MainActivity가 만료 이벤트를 처리하며 호출하는 경로도 여기를 지나므로, 처리된 사유는 함께 비운다.
        stopUserSession()
        expiredSessionReason = null
    }

    override fun takeExpiredSessionReason(): SessionExpiredReason? {
        val reason = expiredSessionReason
        expiredSessionReason = null
        return reason
    }

    override suspend fun updateSessionToken(uid: String, token: String?): Result<Unit> {
        // 리스너가 남아 있으면(Activity만 종료되고 프로세스가 살아 있는 상태에서 재실행) 이 쓰기를 다른 기기 로그인으로
        // 오인하지 않도록 저장 전에 알려 둔다 (#509). 리스너를 멈추지 않으므로 호출부가 중간에 취소돼도 감지가 끊기지 않는다.
        // 로그아웃(null)은 서버 토큰이 null이면 비교하지 않으므로 표시하지 않는다.
        if (token != null) pendingSessionToken = token
        // 일반 write의 await()는 서버 응답 전까지 끝나지 않으므로 호출부와 분리해 대기 시간만 제한한다.
        val write = scope.async {
            safeRunCatching {
                userRemoteDataSource.updateSessionToken(uid, token)
            }.onFailure {
                // 시간 초과 후 서버가 거부하면 이 토큰은 반영되지 않으므로 중복 로그인 비교에서 제외한다.
                if (token != null && localSessionToken == token) localSessionToken = null
                // 거부된 토큰은 서버에 남지 않으므로 자기 토큰 표시도 거둔다.
                if (token != null && pendingSessionToken == token) pendingSessionToken = null
            }
        }
        val result = withTimeoutOrNull(SESSION_TOKEN_WRITE_TIMEOUT_MS) { write.await() }
        if (result == null) {
            Log.w("UserRepository", "세션 토큰 저장 대기 시간 초과 (${SESSION_TOKEN_WRITE_TIMEOUT_MS}ms)")
            return Result.Success(Unit)
        }
        return result.fold(
            onSuccess = { Result.Success(Unit) },
            onFailure = { e -> Result.Failure(handleError(e, "세션 토큰 업데이트 실패")) }
        )
    }

    override suspend fun updateLastSelectedPot(uid: String, potId: String): Result<SaveResult> =
        safeRunCatching {
            // 오프라인이면 응답이 오지 않으므로 제한 시간만큼만 기다린다 (#627).
            // 시간 초과(Pending)여도 쓰기는 대기열에 남아 연결되면 전송되므로, 같은 쓰기를 다시 보내지 않는다.
            userRemoteDataSource.updateLastSelectedPot(uid, potId)
                .awaitServerWrite(LAST_SELECTED_POT_WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                when (write) {
                    WriteResult.Confirmed -> Result.Success(SaveResult.Saved)
                    WriteResult.Pending -> Result.Success(SaveResult.Pending)
                    is WriteResult.Rejected -> Result.Failure(handleError(write.error, "대표 화분 저장 거부"))
                }
            },
            onFailure = { e -> Result.Failure(handleError(e, "대표 화분 저장 실패")) }
        )

    override suspend fun getUser(uid: String): Result<User?> = safeRunCatching {
        userRemoteDataSource.getUser(uid)?.toDomain()
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e -> Result.Failure(handleError(e, "유저 정보 조회 실패")) }
    )

    override suspend fun getUserPreferringServer(uid: String): Result<UserSnapshot> =
        safeRunCatching {
            // 문서가 없는 경우(user = null)와 구분되도록 시간 초과만 null로 받는다.
            withTimeoutOrNull(GET_USER_SERVER_TIMEOUT_MS) {
                UserSnapshot(userRemoteDataSource.getUserFromServer(uid)?.toDomain(), isFromServer = true)
            }
        }.fold(
            onSuccess = { snapshot ->
                if (snapshot != null) Result.Success(snapshot) else getUserFromCache(uid)
            },
            onFailure = { e ->
                if (isNetworkError(e)) getUserFromCache(uid)
                else Result.Failure(handleError(e, "유저 정보 조회 실패"))
            }
        )

    private suspend fun getUserFromCache(uid: String): Result<UserSnapshot> = safeRunCatching {
        UserSnapshot(userRemoteDataSource.getUserFromCache(uid)?.toDomain(), isFromServer = false)
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e -> Result.Failure(handleError(e, "유저 정보 조회 실패")) }
    )

    private fun isNetworkError(e: Throwable): Boolean = when (e) {
        is FirebaseFirestoreException ->
            e.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                e.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
        is FirebaseNetworkException -> true
        else -> false
    }

    override suspend fun createUser(uid: String): Result<User> = safeRunCatching {
        val newUser = User.create().copy(uid = uid)
        userRemoteDataSource.createUser(uid, newUser.toDto())
        newUser
    }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { e -> Result.Failure(handleError(e, "유저 생성 실패")) }
    )

    override suspend fun completeFirstLogin(uid: String, nickname: String): Result<String> =
        safeRunCatching {
            // 연결이 불안정하면 트랜잭션이 재시도하며 길어질 수 있어 상한을 둔다.
            // 시간 초과(null)는 네트워크 에러로 취급한다. 서버에 뒤늦게 반영된 뒤 재시도하면 입력한 닉네임과 상관없이
            // AlreadyCompleted로 성공 처리되고, 먼저 반영된 서버의 닉네임을 돌려준다 (#661).
            withTimeoutOrNull(COMPLETE_FIRST_LOGIN_TIMEOUT_MS) {
                userRemoteDataSource.completeFirstLogin(uid, nickname)
            }
        }.fold(
            onSuccess = { completion ->
                when (completion) {
                    CompleteFirstLoginResult.Completed -> Result.Success(nickname)

                    is CompleteFirstLoginResult.AlreadyCompleted -> Result.Success(completion.nickname)

                    CompleteFirstLoginResult.NicknameTaken -> Result.Failure(AppError.NicknameTaken())

                    null -> {
                        Log.w("UserRepository", "첫 로그인 완료 처리 시간 초과 (${COMPLETE_FIRST_LOGIN_TIMEOUT_MS}ms)")
                        Result.Failure(AppError.Network())
                    }
                }
            },
            onFailure = { e -> Result.Failure(handleCompleteFirstLoginError(e)) }
        )

    override suspend fun updateDarkMode(isDarkMode: Boolean): Result<Unit> = safeRunCatching {
        settingsLocalDataSource.updateDarkMode(isDarkMode)
    }.fold(
        onSuccess = { Result.Success(Unit) },
        onFailure = { e ->
            Result.Failure(handleLocalError(e, "다크 모드 설정을 저장하지 못했어요."))
        }
    )

    override suspend fun updateProfile(user: User): Result<Unit> = safeRunCatching {
        // 연결이 불안정하면 트랜잭션이 재시도하며 길어질 수 있어 상한을 둔다.
        // 시간 초과(null)는 네트워크 에러로 취급한다. 서버에는 뒤늦게 반영될 수 있다.
        withTimeoutOrNull(UPDATE_PROFILE_TIMEOUT_MS) {
            userRemoteDataSource.updateProfile(
                uid = user.uid,
                nickname = user.nickname,
                profileImg = user.profileImg
            )
        }
    }.fold(
        onSuccess = { outcome ->
            when (outcome) {
                UpdateProfileResult.Updated,
                UpdateProfileResult.NoChange -> Result.Success(Unit)

                UpdateProfileResult.NicknameTaken -> Result.Failure(AppError.NicknameTaken())

                null -> {
                    Log.w("UserRepository", "프로필 수정 시간 초과 (${UPDATE_PROFILE_TIMEOUT_MS}ms)")
                    Result.Failure(AppError.Network())
                }
            }
        },
        onFailure = { e -> Result.Failure(handleUpdateProfileError(e)) }
    )

    override suspend fun checkAttendance(): Result<AttendanceDecision> = safeRunCatching {
        userRemoteDataSource.checkAttendance()
    }.fold(
        onSuccess = { dto ->
            // 결과를 돌려주기 전에 저장해, 화면이 결과를 반영할 때부터 서버 날짜로 판단하게 한다 (#882)
            dto.serverTimeMs?.let(serverDateTracker::onServerTime)
            val decision = dto.toDomain()
            if (decision != null) {
                Result.Success(decision)
            } else {
                Log.e("UserRepository", "출석 함수 응답을 해석할 수 없음: $dto")
                Result.Failure(AppError.Server())
            }
        },
        onFailure = { e -> Result.Failure(handleAttendanceError(e)) }
    )

    override suspend fun warmUpAttendance(): Result<Unit> = safeRunCatching {
        userRemoteDataSource.warmUpAttendance()
    }.fold(
        onSuccess = { Result.Success(Unit) },
        onFailure = { e ->
            Log.w("UserRepository", "출석 준비 요청 실패: ${e.message}")
            Result.Failure(e.toFunctionsAppError())
        }
    )

    private fun handleLocalError(e: Throwable, message: String): AppError {
        Log.e("UserRepository", "$message: ${e.message}", e)
        return AppError.Local(message)
    }

    private fun handleError(e: Throwable, logMessage: String): AppError {
        Log.e("UserRepository", "$logMessage: ${e.message}", e)

        return when (e) {
            is FirebaseNetworkException -> AppError.Network()
            else -> AppError.Custom(logMessage)
        }
    }

    private fun handleAttendanceError(e: Throwable): AppError {
        Log.e("UserRepository", "출석 함수 호출 실패: ${e.message}", e)
        // users 문서가 없음 → 세션 만료 흐름. 함수가 details.reason으로 알려준다
        // (코드만 보면 앱·함수 지역이 달라 생기는 NOT_FOUND와 구분할 수 없음)
        if (e is FirebaseFunctionsException &&
            e.code == FirebaseFunctionsException.Code.NOT_FOUND &&
            (e.details as? Map<*, *>)?.get("reason") == ATTENDANCE_USER_NOT_FOUND_REASON
        ) {
            return AppError.UnknownUser()
        }
        // 오프라인·타임아웃은 AppError.Network, 미인증은 AppError.Auth, 그 외 서버 오류는 AppError.Server
        return e.toFunctionsAppError()
    }

    private fun handleCompleteFirstLoginError(e: Throwable): AppError {
        Log.e("UserRepository", "첫 로그인 완료 처리 실패: ${e.message}", e)

        return when (e) {
            is FirebaseFirestoreException -> when (e.code) {
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> AppError.Network()

                else -> AppError.Custom("닉네임 설정에 실패했어요.")
            }

            is FirebaseNetworkException -> AppError.Network()
            else -> AppError.Custom("닉네임 설정에 실패했어요.")
        }
    }

    private fun handleUpdateProfileError(e: Throwable): AppError {
        Log.e("UserRepository", "프로필 수정 실패: ${e.message}", e)

        return if (isNetworkError(e)) AppError.Network() else AppError.Custom("프로필 저장에 실패했어요. 잠시 후 다시 시도해주세요.")
    }
}
