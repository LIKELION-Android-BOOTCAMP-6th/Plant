package com.a32b.plant.presentation.studying.session

import com.a32b.plant.core.util.DeviceClock
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.presentation.studying.StudyingConstants.LOCAL_BACKUP_INTERVAL_MS
import com.a32b.plant.presentation.studying.StudyingConstants.STUDYING_USER_DELETE_DELAY_MS
import com.a32b.plant.presentation.studying.StudyingConstants.STUDYING_USER_UPDATE_INTERVAL_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 이 기기에서 진행 중인 학습 세션
 * [isTooOld]: 시작한 지 오프라인 동기화 허용 기간이 지나 더 공부해도 저장할 수 없어 멈춤 (#633)
 * [isLocalSaved]: 마지막 로컬 저장이 성공했는지 — 저장 공간 부족이면 false
 */
data class StudySessionState(
    val session: StudyingSession,
    val isTooOld: Boolean = false,
    val isLocalSaved: Boolean = true
) {
    /** 이어서 공부할 수 있는 세션인지 (종료했거나 저장할 수 없는 세션이 아님) */
    val isActive: Boolean get() = session.status == StudyingSessionStatus.STUDYING && !isTooOld

    /** 타이머가 도는 중인지 */
    val isRunning: Boolean get() = isActive && !session.isPaused
}

/**
 * 학습 세션 공통 관리자 (#883)
 * 학습 화면 버튼, 알림 버튼, 타이머 서비스가 모두 이곳을 불러 일시정지·재개한다. 화면은 [state]를 구독한다.
 * 화면(ViewModel)이 사라져도 세션이 이어지도록 로컬 백업과 "공부 중" 표시(studying/{uid})도 이곳에서 처리한다.
 *
 * - 모든 함수는 메인 스레드에서 부른다. 상태 변경과 쓰기 요청의 순서가 이것으로 지켜진다
 * - 시간은 기기가 켜진 뒤 흐른 시간([DeviceClock.elapsedMs])으로 계산하고, 타이머 서비스가 [tick]을 불러 반영한다
 */
@Singleton
class StudySessionController(
    private val repository: StudyingRepository,
    private val userRepository: UserRepository,
    private val authRepository: AuthRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase,
    private val timer: StudyingTimerLauncher,
    private val clock: DeviceClock,
    private val scope: CoroutineScope
) {
    @Inject
    constructor(
        repository: StudyingRepository,
        userRepository: UserRepository,
        authRepository: AuthRepository,
        ensureCurrentUserUseCase: EnsureCurrentUserUseCase,
        timer: StudyingTimerLauncher,
        clock: DeviceClock
    ) : this(
        repository, userRepository, authRepository, ensureCurrentUserUseCase, timer, clock,
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    )

    private val _state = MutableStateFlow<StudySessionState?>(null)
    val state = _state.asStateFlow()

    val isRunning: Boolean get() = _state.value?.isRunning == true

    /** 이어서 공부할 수 있는 세션 (일시정지 포함). 없으면 null */
    val activeSession: StudyingSession? get() = _state.value?.takeIf { it.isActive }?.session

    /** 이 화분으로 공부하는 중인지 (일시정지 포함) — 공부 중인 화분을 완료·삭제하면 서버가 학습 기록 저장을 거부한다 */
    fun isOngoingPot(potId: String): Boolean = activeSession?.potId == potId

    /** 이 화분에 끝내지 않은 학습이 있는지 — 메모리에 세션이 없으면(앱 프로세스가 다시 시작된 뒤 등) 로컬 백업도 본다 */
    suspend fun hasUnfinishedSession(potId: String): Boolean = (activeSession ?: readActiveBackup())?.potId == potId

    // 알림을 눌러 앱이 열림 — MainActivity가 학습 화면으로 보낸 뒤 내린다
    private val _isOpenRequested = MutableStateFlow(false)
    val isOpenRequested = _isOpenRequested.asStateFlow()

    // 마지막으로 시작·재개한 시점의 학습 시간과 그때의 시각
    private var baseTimeMs = 0L
    private var segmentStartMs = 0L
    private var lastSaveMs = 0L
    private var lastUserUpdateMs = 0L

    private var isScreenVisible = false

    // 일시정지 후 "공부 중" 표시 삭제 예약 (#667)
    private var studyingUserDeleteJob: Job? = null

    // 프로세스가 다시 시작된 뒤 알림의 재생 버튼으로 복원한 세션의 주인.
    // 자동 로그인(스플래시)을 거치지 않아 현재 유저가 없는 동안만 쓴다
    private var restoredUid: String? = null

    init {
        observeCurrentUser()
    }

    /** 현재 유저가 사라지거나(로그아웃·탈퇴·세션 만료) 바뀌면 진행 중이던 타이머와 알림을 정리한다 */
    private fun observeCurrentUser() {
        scope.launch {
            var hadUser = false
            userRepository.currentUser.collect { user ->
                if (user != null) {
                    hadUser = true
                    restoredUid = null
                    val owner = _state.value?.session?.userId
                    if (owner != null && owner != user.uid) close()
                } else if (hadUser) {
                    // 앱이 켜진 직후(아직 로그인 확인 전)의 null은 만료가 아니므로 유저가 있었을 때만 정리한다
                    hadUser = false
                    close()
                }
            }
        }
    }

    // ---------- 학습 화면 ----------

    /** 세션을 일시정지 상태로 올리고 로컬에 저장한다. 타이머는 [start]로 시작한다 */
    fun open(session: StudyingSession) {
        // 이어서 여는 일시정지 세션이면 이전 프로세스가 띄운 일시정지 알림을 그대로 둔다. 새 세션이면 남은 알림을 지운다
        if (_state.value != null || session.time == 0L) close()
        _state.value = StudySessionState(
            session.copy(
                time = StudyLog.capStudyingTime(session.time),
                isPaused = true,
                status = StudyingSessionStatus.STUDYING
            )
        )
        saveBackup()
    }

    /**
     * 타이머 시작·재개 — 도는 중이 됐으면(이미 도는 중 포함) true
     * 저장할 수 없는 세션(#633)이거나 24시간에 도달했으면(#623) 시작하지 않는다
     */
    fun start(): Boolean = start(launchService = true)

    private fun start(launchService: Boolean): Boolean {
        val session = activeSession ?: return false
        if (isRunning) return true
        if (stopIfTooOld()) return false
        if (session.time >= StudyLog.MAX_STUDYING_TIME_MS) return false

        restartSegment(session.time)
        updateSession { it.copy(isPaused = false) }
        // 재개 직후 프로세스가 끝나도 일시정지 상태로 복원되지 않도록 바로 저장한다
        saveBackup()
        // 일시정지 때 걸어 둔 삭제 예약을 쓰기보다 먼저 취소한다 (#667)
        cancelScheduledStudyingUserDelete()
        updateStudyingUser()
        timer.cancelAll()
        if (launchService) timer.start()
        return true
    }

    /** 일시정지 — 서비스는 멈추고 재생 버튼이 있는 알림을 남긴다. 이미 멈춰 있으면 아무것도 하지 않는다 */
    fun pause() {
        if (!isRunning) return
        // 마지막 tick 뒤 24시간을 넘겼으면 도달 처리가 대신 멈춘다
        if (applyElapsed() >= StudyLog.MAX_STUDYING_TIME_MS) {
            pauseAtTimeLimit()
            return
        }
        updateSession { it.copy(isPaused = true) }
        saveBackup()
        // 바로 지우면 연타할 때 상대 화면 목록이 깜빡이므로 잠시 뒤에 지운다 (#667)
        // 화면이 안 보일 때(알림에서 일시정지)는 기다리는 사이 네트워크가 막힐 수 있어 바로 지운다
        if (isScreenVisible) scheduleStudyingUserDelete() else deleteStudyingUser()
        timer.showPaused(_state.value?.session?.time ?: 0L)
        timer.sync()
    }

    /** 학습 목표 변경 */
    fun updateGoals(log: List<String>, completed: List<Boolean>) {
        if (activeSession == null) return
        updateSession { it.copy(log = log, completed = completed) }
        saveBackup()
    }

    /** 학습 화면이 보이거나 안 보이게 됨 (ON_START·ON_STOP) */
    fun onScreenVisibilityChanged(visible: Boolean) {
        isScreenVisible = visible
        if (visible) return
        // 백그라운드로 가면 몇 초 뒤 네트워크가 막혀 예약한 삭제가 서버에 닿지 못하므로 바로 지운다 (#667)
        if (studyingUserDeleteJob?.isActive == true) deleteStudyingUser()
        // 시스템이 앱을 끄는 건 대부분 백그라운드에서라 주기를 기다리지 않고 저장한다 (#668)
        saveBackup()
    }

    /**
     * 시작한 지 오프라인 동기화 허용 기간이 지나 저장할 수 없는 세션이면 멈춘다 — 멈췄으면 true (#633)
     * 로컬 백업은 건드리지 않는다: 학습 화면이 있으면 화면이 안내하고 지우며, 없으면 홈 복구 창이 안내한다
     */
    fun stopIfTooOld(): Boolean {
        val session = activeSession ?: return false
        if (session.startedAt == 0L || !StudyLog.isTooOldToSave(session.startedAt, clock.wallClockMs())) return false
        val wasRunning = isRunning
        applyElapsed()
        _state.update { it?.copy(session = it.session.copy(isPaused = true), isTooOld = true) }
        deleteStudyingUser()
        stopTimer(wasRunning)
        return true
    }

    /**
     * 학습 종료 — 타이머와 알림을 정리하고 종료 상태로 백업한 뒤 저장할 세션을 돌려준다. 끝낼 세션이 없으면 null
     * 저장이 끝나지 않은 채 화면을 떠나도 이어서 공부하지 않고 홈 복구 창에서 처리한다
     */
    suspend fun finish(): StudyingSession? {
        if (activeSession == null) return null
        val wasRunning = isRunning
        applyElapsed()
        updateSession { it.copy(isPaused = true, status = StudyingSessionStatus.FINISHED) }
        stopTimer(wasRunning)
        // "공부 중" 표시는 저장 결과와 상관없이 삭제 요청 (오프라인이면 연결 후 반영)
        deleteStudyingUser()
        val finished = _state.value?.session ?: return null
        save(finished)
        return finished
    }

    /** [DEBUG] 학습 시간을 24시간 안에서 늘리고, 미래에 끝난 기록이 되지 않게 시작 시각도 그만큼 앞당긴다 */
    fun addDebugTime(ms: Long) {
        if (!isRunning) return
        val time = applyElapsed()
        val newTime = StudyLog.capStudyingTime(time + ms)
        restartSegment(newTime)
        updateSession { it.copy(time = newTime, startedAt = it.startedAt - (newTime - time)) }
        saveBackup()
    }

    // ---------- 타이머 서비스·알림 ----------

    /** 흐른 시간을 반영하고 주기 작업을 한다 — 계속 도는 중이면 true */
    fun tick(): Boolean {
        if (!isRunning) return false
        val time = applyElapsed()
        // 세션 하나에 저장할 수 있는 최대 시간이라 더 세지 않고 멈춘다 (#623)
        if (time >= StudyLog.MAX_STUDYING_TIME_MS) {
            pauseAtTimeLimit()
            return false
        }
        if (time - lastSaveMs >= LOCAL_BACKUP_INTERVAL_MS) {
            lastSaveMs = time
            // 공부하는 동안 시작한 지 7일을 넘기면 더 쌓지 않고 멈춘다 (#633)
            if (stopIfTooOld()) return false
            // 로그인한 계정의 세션이 아니면 저장할 수 없으므로 더 세지 않는다
            if (activeSession?.let { isOwnedByCurrentUser(it) } != true) {
                close()
                return false
            }
            saveTime()
        }
        if (time - lastUserUpdateMs >= STUDYING_USER_UPDATE_INTERVAL_MS) updateStudyingUser()
        return true
    }

    /**
     * 알림의 재생 버튼 — 재개했으면 true. 서비스가 부르므로 서비스를 다시 시작하지 않는다
     * 프로세스가 정리됐다 다시 시작된 경우에는 로컬 백업으로 세션을 복원한다
     */
    suspend fun resumeFromNotification(): Boolean {
        if (_state.value == null) {
            val backup = readActiveBackup()
            // 읽는 동안 학습 화면이 먼저 세션을 올렸으면 그 세션을 쓴다
            if (backup != null && _state.value == null) {
                if (userRepository.currentUser.value == null) restoredUid = backup.userId
                _state.value = StudySessionState(
                    backup.copy(
                        time = StudyLog.capStudyingTime(backup.time),
                        isPaused = true,
                        sessionId = backup.sessionId.ifBlank { StudyingSession.newSessionId() }
                    )
                )
            }
        }
        val resumed = start(launchService = false)
        // 이어서 공부할 수 없으면 눌러도 반응 없는 알림이 남지 않게 지운다
        if (!resumed) timer.cancelAll()
        return resumed
    }

    /** 이어서 공부할 수 있는 상태면 지금까지의 학습 시간을 로컬에 저장한다 */
    fun saveBackup() {
        if (activeSession == null) return
        if (isRunning) lastSaveMs = applyElapsed()
        val session = activeSession ?: return
        scope.launch { save(session) }
    }

    fun dismissTimeLimitNotification() = timer.cancelTimeLimit()

    // ---------- 앱 진입 ----------

    /** 알림 본문을 눌러 앱이 열림 */
    fun requestOpen() {
        _isOpenRequested.value = true
    }

    fun onOpenRequestHandled() {
        _isOpenRequested.value = false
    }

    /** 알림을 눌렀을 때 열 세션 — 메모리에 없으면 로컬 백업에서 찾는다. 이동에 필요한 값이 없는 이전 버전 백업은 null */
    suspend fun findSessionToOpen(): StudyingSession? =
        (activeSession ?: readActiveBackup())?.takeIf { it.canOpen() }

    /**
     * 홈이 보임 — 이미 끝났거나 시작하지 않은 세션과 24시간 안내를 정리한다
     * 도는 세션과 시간이 쌓인 일시정지 세션은 그대로 둔다
     */
    fun onHomeShown() {
        val current = _state.value
        if (current?.isRunning == true) return
        timer.cancelTimeLimit()
        if (current != null && (!current.isActive || current.session.time == 0L)) close()
    }

    /** 세션을 내려놓는다 — 타이머와 알림만 정리하고 로컬 백업은 건드리지 않는다 */
    fun close() {
        val wasRunning = isRunning
        cancelScheduledStudyingUserDelete()
        _state.value = null
        restoredUid = null
        stopTimer(wasRunning)
    }

    /** [close]와 같고 "공부 중" 표시도 지운다 */
    fun closeAndDeleteStudyingUser() {
        close()
        deleteStudyingUser()
    }

    /**
     * 로그아웃·탈퇴·업데이트 필요로 공부를 이어갈 수 없을 때 — 지금까지의 시간을 백업에 남기고 정리한다
     * 백업은 같은 계정으로 다시 들어오면 홈 복구 창에서 처리한다
     * 서버 쓰기는 로그아웃하면 보낼 수 없으므로 로그아웃하기 전에 부른다
     */
    suspend fun closeKeepingBackup() {
        if (isRunning) {
            applyElapsed()
            updateSession { it.copy(isPaused = true) }
            deleteStudyingUser()
            timer.sync()
        } else if (studyingUserDeleteJob?.isActive == true) {
            deleteStudyingUser()
        }
        activeSession?.let { save(it) }
        close()
    }

    // ---------- 내부 ----------

    private fun updateSession(transform: (StudyingSession) -> StudyingSession) =
        _state.update { it?.copy(session = transform(it.session)) }

    private fun restartSegment(timeMs: Long) {
        baseTimeMs = timeMs
        segmentStartMs = clock.elapsedMs()
        lastSaveMs = timeMs
        lastUserUpdateMs = timeMs
    }

    /** 도는 중이면 흐른 시간을 상태에 반영하고, 지금 학습 시간을 돌려준다 */
    private fun applyElapsed(): Long {
        if (isRunning) {
            val time = StudyLog.capStudyingTime(baseTimeMs + (clock.elapsedMs() - segmentStartMs))
            updateSession { it.copy(time = time) }
        }
        return _state.value?.session?.time ?: 0L
    }

    /** 24시간 도달 (#623) — 다시 시작할 수 없으므로 재생 버튼 대신 도달 안내 알림을 띄운다 */
    private fun pauseAtTimeLimit() {
        updateSession { it.copy(isPaused = true) }
        saveBackup()
        deleteStudyingUser()
        timer.showTimeLimit()
        timer.sync()
    }

    private fun stopTimer(wasRunning: Boolean) {
        timer.cancelAll()
        if (wasRunning) timer.sync()
    }

    /**
     * 이 세션을 저장해도 되는지 — 지금 로그인한 유저의 세션일 때만 true
     * 유저가 없으면 세션 만료를 알린다. 단, 알림에서 복원해 아직 자동 로그인을 거치지 않았으면 만료가 아니므로
     * 기기에 로그인된 계정으로 확인한다 (알리면 다음에 앱을 열 때 로그아웃된다)
     */
    private fun isOwnedByCurrentUser(session: StudyingSession): Boolean {
        val user = userRepository.currentUser.value
        if (user != null) return user.uid == session.userId
        if (isRestoredOwner(session)) return true
        ensureCurrentUserUseCase()
        return false
    }

    private fun isRestoredOwner(session: StudyingSession): Boolean =
        restoredUid == session.userId && authRepository.currentUid() == session.userId

    private suspend fun save(session: StudyingSession) {
        if (!isOwnedByCurrentUser(session)) return
        repository.saveLocalSession(session)
            .onSuccess { setLocalSaved(session.sessionId, true) }
            // 저장 공간 부족(Custom)일 때만 안내한다
            .onFailure { e -> if (e is AppError.Custom) setLocalSaved(session.sessionId, false) }
    }

    /** 주기 저장 — 시간만 갱신한다. 백업이 일시정지·종료 상태로 바뀌었으면 쓰지 않는다 (StudyingRepository.updateLocalSessionTime) */
    private fun saveTime() {
        val session = activeSession ?: return
        scope.launch {
            if (!isOwnedByCurrentUser(session)) return@launch
            repository.updateLocalSessionTime(session.sessionId, session.time)
                .onSuccess { setLocalSaved(session.sessionId, true) }
                .onFailure { e -> if (e is AppError.Custom) setLocalSaved(session.sessionId, false) }
        }
    }

    private fun setLocalSaved(sessionId: String, saved: Boolean) = _state.update {
        if (it?.session?.sessionId == sessionId) it.copy(isLocalSaved = saved) else it
    }

    /** 이 기기에 로그인된 유저의 공부 중 백업. 없거나 종료된 세션, 쌓인 시간이 없는 세션이면 null */
    private suspend fun readActiveBackup(): StudyingSession? {
        // 자동 로그인 전일 수 있어 세션 만료를 알리지 않고 기기에 로그인된 계정으로 확인한다
        val uid = userRepository.currentUser.value?.uid ?: authRepository.currentUid() ?: return null
        return repository.readLocalSession().getOrNull()
            ?.takeIf { it.isRecoverableBy(uid) && it.status == StudyingSessionStatus.STUDYING }
    }

    /**
     * "공부 중" 표시(studying/{uid}) 등록·갱신 — 도는 중일 때만
     * 현재 유저가 있으면 확인부터 쓰기 요청까지 멈추는 지점이 없어 일시정지 삭제와 순서가 뒤바뀌지 않는다.
     * 이 경로(Repository·RemoteDataSource)에 withContext·delay 등을 넣으면 순서가 깨질 수 있다
     * 실패해도 다음 주기에 다시 쓰므로 별도 처리 없음
     */
    private fun updateStudyingUser() {
        scope.launch {
            val session = _state.value?.takeIf { it.isRunning }?.session ?: return@launch
            lastUserUpdateMs = session.time
            val user = findStudyingUser(session) ?: return@launch
            // 유저 정보를 불러오는 동안 일시정지·종료했으면 지운 문서를 되살리지 않는다
            val current = _state.value?.takeIf { it.isRunning }?.session ?: return@launch
            if (current.sessionId != session.sessionId) return@launch
            repository.saveStudyingUser(
                // 같은 분류끼리 보이도록 화분 태그가 아니라 대분류 이름으로 저장한다 (#893)
                // updatedAt은 RemoteDataSource가 서버 시각으로 넣으므로 비워 보낸다
                StudyingUser(
                    user.uid, user.nickname, user.profileImg,
                    TagCategory.of(current.tagId).name, current.time, updatedAt = null
                )
            )
        }
    }

    private suspend fun findStudyingUser(session: StudyingSession): User? {
        if (!isOwnedByCurrentUser(session)) return null
        return userRepository.currentUser.value
            ?: userRepository.getUserPreferringServer(session.userId).getOrNull()?.user
    }

    private fun scheduleStudyingUserDelete() {
        studyingUserDeleteJob?.cancel()
        studyingUserDeleteJob = scope.launch {
            delay(STUDYING_USER_DELETE_DELAY_MS)
            repository.deleteStudyingUserInfo()
        }
    }

    private fun cancelScheduledStudyingUserDelete() {
        studyingUserDeleteJob?.cancel()
        studyingUserDeleteJob = null
    }

    /** "공부 중" 표시 즉시 삭제 — 오프라인이면 연결 후 반영되므로 완료를 기다리지 않는다. 실패는 서버의 오래된 문서 정리에 맡긴다 */
    private fun deleteStudyingUser() {
        cancelScheduledStudyingUserDelete()
        scope.launch { repository.deleteStudyingUserInfo() }
    }
}
