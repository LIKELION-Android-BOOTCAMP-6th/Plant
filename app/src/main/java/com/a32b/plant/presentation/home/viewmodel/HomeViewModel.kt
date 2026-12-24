package com.a32b.plant.presentation.home.viewmodel

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.appcheck.AppCheckTokenPrefetcher
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.DeviceClock
import com.a32b.plant.core.util.ServerDateTracker
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.AttendanceDecision
import com.a32b.plant.domain.model.AttendanceReward
import com.a32b.plant.domain.model.DailyCheckThisMonth
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.MONTHLY_ATTENDANCE_LIMIT
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.PotLevelConditions
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyReward
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.model.UnseenStudyReward
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.usecase.item.OpenBonusBoxUseCase
import com.a32b.plant.domain.usecase.pot.CheckLevelUpConditionUseCase
import com.a32b.plant.domain.usecase.pot.GetActivePotUseCase
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.pot.GetTodayTotalStudyTimeUseCase
import com.a32b.plant.domain.usecase.pot.LevelUpPotUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studying.GetRecoverySessionUseCase
import com.a32b.plant.domain.usecase.studying.RecoverStudySessionUseCase
import com.a32b.plant.presentation.studying.session.StudySessionController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

data class AttendanceUiState(
    val count: Int = 0,
    val buttonText: String = "출석하기",
    val isAttendanceCompleted: Boolean = false,
    val isChecking: Boolean = false,
    val reward: AttendanceReward? = null
)

/** 홈에서 돌아갈 수 있는 진행 중인 학습 (#883) */
data class OngoingStudyUiState(
    val title: String,
    val timeText: String,
    val isPaused: Boolean
)

data class HomeUiState(
    val levelUpReady: Boolean = false, // 레벨업 학습 시간 조건 충족 (false면 홈 버튼을 비활성처럼 표시, 누르면 확인 다이얼로그에서 부족한 내용을 보여줌 — 최고 레벨·완료 화분은 토스트)
    val levelUpDialog: LevelUpDialogUiState? = null, // 레벨업 확인 다이얼로그 (#678) — null이면 닫힘
    val levelUpProgress: Float = 0f,
    val levelUpProgressText: String = "",
    val isLoading: Boolean = false
)

sealed class HomeEvent {
    data class ShowToast(val message: String) : HomeEvent()
    data class BonusBoxResult(val items: List<ItemType>) : HomeEvent()
    // 보너스 박스 개수 선택 다이얼로그 열기 — 박스가 있을 때만 보낸다 (없으면 ShowToast)
    object OpenBonusBoxDialog : HomeEvent()
    // newLevel: 레벨업으로 올라간 레벨
    // isPending: 서버 응답 없이 기기에만 반영됨 (오프라인) — 연결되면 자동 전송, 다시 보내지 않음
    data class LevelUpSuccess(val newLevel: Int, val isPending: Boolean) : HomeEvent() {
        // 화면은 이 문구를 그대로 토스트로 띄운다 (#678)
        val message: String get() = levelUpSuccessMessage(newLevel, isPending)
    }
}

private fun DailyCheckThisMonth.toAttendanceUiState(todayKst: LocalDate): AttendanceUiState {
    val decision = decideNext(todayKst)

    // newCount == 1은 "이번이 이번 달 첫 체크가 될 것"이라는 뜻(신규 달 진입 포함).
    // 그 외에는 저장된 count를 쓰되, 손상된 값(28 초과)이 그대로 화면에 새지 않게 clamp한다.
    val displayCount = if (decision is AttendanceDecision.Success && decision.newCount == 1) {
        0
    } else {
        count.coerceIn(0, MONTHLY_ATTENDANCE_LIMIT)
    }

    return when (decision) {
        is AttendanceDecision.Success ->
            AttendanceUiState(displayCount, "출석하기")

        AttendanceDecision.AlreadyChecked ->
            AttendanceUiState(
                count = displayCount,
                buttonText = ATTENDANCE_TODAY_DONE_TEXT,
                isAttendanceCompleted = true
            )

        AttendanceDecision.MonthCompleted ->
            AttendanceUiState(
                count = displayCount,
                buttonText = ATTENDANCE_MONTH_DONE_TEXT,
                isAttendanceCompleted = true
            )
    }
}

// 유저 정보로 출석 상태를 다시 계산하되, 진행 중인 보상 다이얼로그와 출석 처리 중 상태는 유지한다
private fun DailyCheckThisMonth.toAttendanceUiStateKeeping(
    current: AttendanceUiState,
    todayKst: LocalDate
): AttendanceUiState = toAttendanceUiState(todayKst).copy(
    reward = current.reward,
    isChecking = current.isChecking
)

private const val ATTENDANCE_TODAY_DONE_TEXT = "오늘 출석 완료"
private const val ATTENDANCE_MONTH_DONE_TEXT = "이번 달 출석 완료"

// 출석 안내 문구 (#531)
internal const val ATTENDANCE_ALREADY_CHECKED_MESSAGE = "이미 오늘 출석했어요."
internal const val ATTENDANCE_MONTH_COMPLETED_MESSAGE = "이번 달 출석을 모두 완료했어요."
internal const val ATTENDANCE_OFFLINE_MESSAGE = "인터넷에 연결되면 출석할 수 있어요"
// Android 12부터 텍스트 토스트는 두 줄까지만 보이므로(Android 13 실기기에서 이전 문구는 "출석판을 확인..."에서 잘림) 짧게 유지한다
internal const val ATTENDANCE_NETWORK_ERROR_MESSAGE = "출석 결과를 받지 못했어요. 출석판을 확인해주세요."

// 출석 준비 요청을 다시 보내지 않는 시간 (#1027). 출석 창을 닫았다가 바로 다시 열 때 겹쳐 보내지 않게 한다
internal const val ATTENDANCE_WARM_UP_INTERVAL_MS = 60_000L

// 보너스 박스가 없을 때 박스 칸을 누르면 보여주는 문구 (#678에서 화면에서 옮김)
internal const val NO_BONUS_BOX_MESSAGE = "보유한 보너스 박스가 없어요."

/**
 * 홈 "오늘 학습 시간"의 0 표시 — 화분 있음(기록 0)·화분 없음·조회 실패를 같은 형식으로 맞춘다 (#584)
 * 누적·요약 시간이므로 formatToHoursMinutes의 0 표기("0분")를 쓴다 (#649)
 */
internal val ZERO_STUDY_TIME: String = TimeFormatter.formatToHoursMinutes(0L)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val getActivePotUseCase: GetActivePotUseCase,
    private val getPotListUseCase: GetPotListUseCase,
    private val userRepository: UserRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase,
    private val getTodayTotalStudyTimeUseCase: GetTodayTotalStudyTimeUseCase,
    private val studyingRepository: StudyingRepository,
    private val getRecoverySessionUseCase: GetRecoverySessionUseCase,
    private val recoverStudySessionUseCase: RecoverStudySessionUseCase,
    private val openBonusBoxUseCase: OpenBonusBoxUseCase,
    private val checkLevelUpConditionUseCase: CheckLevelUpConditionUseCase,
    private val levelUpPotUseCase: LevelUpPotUseCase,
    private val studySessionController: StudySessionController,
    private val networkMonitor: NetworkMonitor,
    private val serverDateTracker: ServerDateTracker,
    private val appCheckTokenPrefetcher: AppCheckTokenPrefetcher,
    private val deviceClock: DeviceClock
) : BaseViewModel() {

    private val _displayPot = MutableStateFlow(Pot.EMPTY)
    val displayPot = _displayPot.asStateFlow()

    // 마지막으로 선택한 대표 화분 ID — 처음엔 저장된 lastSelectedPotId, 화분 변경 시 갱신 (#582)
    // 화분 목록이 다시 방출될 때 이 값으로 대표 화분을 고르므로, 저장이 늦거나 실패해도 화면은 선택한 화분을 유지
    private val selectedPotId = MutableStateFlow("")
    //팝업 제어용
    private val _showPotChangeDialog = MutableStateFlow(false)
    val showPotChangeDialog = _showPotChangeDialog.asStateFlow()

    // 화분 목록 미리 구독
    private val _studyingPots = MutableStateFlow<List<Pot>>(emptyList())
    val studyingPots = _studyingPots.asStateFlow()

    // 화분 목록을 한 번도 받지 못하고 실패함 (#873). 카드가 "화분 없음" 대신 실패 안내 + 다시 시도를 보여 준다
    private val _isPotLoadFailed = MutableStateFlow(false)
    val isPotLoadFailed = _isPotLoadFailed.asStateFlow()
    // 이 화면에서 목록을 받은 적이 있는지 — 받은 뒤 끊기거나 다시 구독하다 실패하면 받은 목록을 그대로 둔다
    private var hasReceivedPots = false

    private var potsJob: Job? = null
    private var saveLastPotJob: Job? = null

    //유저 이름 상태
    private val _userName = MutableStateFlow("")
    val userName = _userName.asStateFlow()

    // 출석체크 UI 상태
    private val _attendanceUiState = MutableStateFlow(AttendanceUiState())
    val attendanceUiState = _attendanceUiState.asStateFlow()

    // 출석은 온라인 전용 (#531). 오프라인이면 출석 버튼을 비활성처럼 표시한다
    val isOnline: StateFlow<Boolean> = networkMonitor.observeIsOnline()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), networkMonitor.isOnline())

    private val _showAttendanceDialog = MutableStateFlow(false)
    val showAttendanceDialog = _showAttendanceDialog.asStateFlow()
    private var lastAutoAttendanceDate: LocalDate? = null
    // 마지막 출석 준비 요청을 보낸 시점 (deviceClock.elapsedMs) — 보낸 적이 없으면 null
    private var lastAttendanceWarmUpMs: Long? = null

    // 일회성 화면 이벤트
    private val _eventChannel = Channel<HomeEvent>(Channel.BUFFERED)
    val events = _eventChannel.receiveAsFlow()

    // 오늘 학습 시간 상태 — null은 조회 중 (화면은 자리만 차지하고 글자를 숨김, #584)
    // 0은 화분 있음·없음·조회 실패 모두 formatToHoursMinutes(0) 형식("0분")으로 맞춘다
    private val _todayStudyTime = MutableStateFlow<String?>(null)
    val todayStudyTime = _todayStudyTime.asStateFlow()

    // 진행 중인 오늘 학습 시간 조회 — 새 조회를 시작하면 취소해, 늦게 끝난 이전 화분의 결과가 덮어쓰지 않게 함 (#584)
    private var todayStudyTimeJob: Job? = null


    //아이템 상태
    private val _userItem = MutableStateFlow(Item(0, 0, 0, 0, 0, 0))
    val userItem = _userItem.asStateFlow()

    // 복구 세션 상태
    // 세션을 넣을 때는 _isRecoverySessionTooOld도 먼저 계산할 것 (#697)
    private val _recoverySession = MutableStateFlow<StudyingSession?>(null)
    val recoverySession = _recoverySession.asStateFlow()

    // 복구 대상 백업이 시작한 지 오프라인 동기화 허용 기간이 지나 저장할 수 없는 백업인지 (#697)
    // 백업을 읽을 때(onHomeResumed)만 계산한다 — 창이 열린 채로 경계를 넘기면 저장 시 FinishStudyingUseCase 사전 검사가 거부한다
    private val _isRecoverySessionTooOld = MutableStateFlow(false)
    val isRecoverySessionTooOld = _isRecoverySessionTooOld.asStateFlow()

    // 복구 처리 중 로딩
    private val _isRecovering = MutableStateFlow(false)
    val isRecovering = _isRecovering.asStateFlow()

    // 이 홈이 열려 있는 동안 타이머가 돌던 세션 — 알림에서 일시정지해도 복구 창 대신 학습 화면으로 돌아갈 수 있게 한다 (#883)
    private val ongoingSessionId = MutableStateFlow<String?>(null)

    /** 진행 중인 학습. 없으면 null */
    val ongoingStudy: StateFlow<OngoingStudyUiState?> =
        combine(studySessionController.state, ongoingSessionId) { state, id ->
            state?.takeIf { it.isActive && it.session.sessionId == id }?.session?.let {
                OngoingStudyUiState(it.title, TimeFormatter.formatToDigitalClock(it.time), it.isPaused)
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // 진행 중인 홈 복귀 처리(복구 세션 확인 → 자동 출석 판단)
    // 새 복귀나 저장·폐기를 시작하면 취소해 늦게 끝난 확인이 지운 세션을 되살리지 않게 함
    private var recoveryCheckJob: Job? = null

    //박스 개봉 로딩
    private val _isBoxOpening = MutableStateFlow(false)
    val isBoxOpening = _isBoxOpening.asStateFlow()

    // 결과를 알 수 없는(응답을 받지 못한) 박스 열기 요청 (#454)
    // 같은 개수로 다시 열면 같은 requestId를 보낸다 → 서버가 이미 처리했으면 다시 추첨하지 않고 이전 결과를 받는다
    // 개수를 바꿔 열면 새 요청으로 본다 (이전 요청이 처리됐다면 보유량은 유저 문서 구독(observeUserItem)으로 반영됨)
    private var pendingBoxRequest: PendingBoxRequest? = null

    private data class PendingBoxRequest(val count: Int, val requestId: String)

    // 레벨업 상태
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState = _uiState.asStateFlow()

    // 레벨업 다이얼로그를 연 화분과 그때의 레벨 — null이면 닫힘 (#678)
    // 표시 내용은 observeLevelUpDialog가 화분·보유 아이템 최신 값으로 만든다
    private val levelUpDialogTarget = MutableStateFlow<LevelUpDialogTarget?>(null)

    private data class LevelUpDialogTarget(val potId: String, val level: Int)

    // 지급됐지만 아직 보여주지 않은 학습 보상 (오프라인에서 저장한 세션, 결과 화면을 못 본 세션) — #453
    private val _unseenStudyRewards = MutableStateFlow<List<UnseenStudyReward>>(emptyList())
    // 쌓인 보상 창에 표시할 합계 — 없으면 null (창을 띄우지 않음)
    val unseenStudyReward: StateFlow<StudyReward?> = _unseenStudyRewards
        .map { rewards -> rewards.takeIf { it.isNotEmpty() }?.let { StudyReward.sum(it.map { unseen -> unseen.reward }) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        checkUserAndLoadData()
        observeUserItem()
        observeUnseenStudyRewards()
        observeLevelUpDialog()
        observeOngoingStudy()
    }

    /** 타이머가 도는 세션을 기억하고, 복구 창이 떠 있는 동안 알림에서 재개하거나 알림을 눌러 학습 화면으로 가면 창을 닫는다 (#883) */
    private fun observeOngoingStudy() {
        viewModelScope.launch {
            studySessionController.state.collect { state ->
                if (state?.isRunning != true || _isRecovering.value) return@collect
                ongoingSessionId.value = state.session.sessionId
                _recoverySession.value = null
            }
        }
        viewModelScope.launch {
            studySessionController.isOpenRequested.collect { requested -> if (requested) _recoverySession.value = null }
        }
    }

    /** 돌아갈 수 있는 진행 중인 학습 세션. 없으면 null */
    fun findOngoingSession(): StudyingSession? =
        studySessionController.activeSession?.takeIf { studySessionController.isRunning || it.sessionId == ongoingSessionId.value }

    /**
     * 서버 트리거가 지급한 학습 보상 중 아직 확인하지 않은 것을 구독 — 쌓인 보상은 HomeScreen이 합쳐서 한 번에 보여준다
     * 결과 화면이 보여준 보상은 그 화면에서 확인 표시하므로 여기에는 남지 않는다
     * 구독 실패(로그아웃 후 권한 거부, 색인 미배포 등)는 보상 지급과 무관하므로 로그만 남김
     * 유저가 없을 때의 세션 만료 알림은 init의 checkUserAndLoadData가 보내므로, 두 번 가지 않도록 현재 값을 직접 읽음
     */
    private fun observeUnseenStudyRewards() {
        val uid = userRepository.currentUser.value?.uid ?: return
        viewModelScope.launch {
            studyingRepository.observeUnseenStudyRewards(uid)
                .catch { e -> Log.e("HomeViewModel", "쌓인 학습 보상 구독 실패", e) }
                .collect { rewards -> _unseenStudyRewards.value = rewards }
        }
    }

    /** 쌓인 보상 창 확인 — 표시한 기록들의 rewardSeen = true (기기 캐시에 바로 반영되어 창이 닫힘) */
    fun confirmUnseenStudyRewards() {
        val shown = _unseenStudyRewards.value
        if (shown.isEmpty()) return
        // 쓰기 결과를 기다리는 동안 창이 다시 그려지지 않도록 먼저 비운다 (구독이 곧 같은 결과를 보냄)
        _unseenStudyRewards.value = emptyList()
        viewModelScope.launch {
            ensureCurrentUserUseCase { user ->
                studyingRepository.markStudyRewardsSeen(user.uid, shown.map { it.ref })
            }
        }
    }
    private fun checkUserAndLoadData() {
        viewModelScope.launch {
            ensureCurrentUserUseCase { user ->
                _userName.value = user.nickname
                _attendanceUiState.value = user.monthCheck.toAttendanceUiState(serverDateTracker.today())
                _userItem.value = user.item

                selectedPotId.value = user.lastSelectedPotId
                // 로딩 해제는 첫 화분을 받은 뒤 loadActivePot 안에서 한다 (#487)
                loadActivePot(uid = user.uid)
            } ?: loaded() // 현재 유저 없음: 세션 만료 처리는 ensureCurrentUserUseCase가 하고, 로딩만 해제
        }
    }

    private fun maybeShowAutomaticAttendanceDialog() {
        if (_recoverySession.value != null) return

        val today = serverDateTracker.today()
        if (lastAutoAttendanceDate == today) return

        lastAutoAttendanceDate = today
        if (!_attendanceUiState.value.isAttendanceCompleted) {
            _showAttendanceDialog.value = true
            warmUpAttendance()
        }
    }

    fun openAttendanceDialog() {
        _showAttendanceDialog.value = true
        warmUpAttendance()
    }

    /**
     * 출석 창이 열릴 때 출석 함수를 미리 깨워, "출석하기"를 누른 뒤 기다리는 시간을 줄인다 (#1027)
     * 결과를 기다리거나 화면에 알리지 않는다. 실패해도 "출석하기"는 그대로 동작한다 (실패 로그는 Repository가 남김)
     */
    private fun warmUpAttendance() {
        if (_attendanceUiState.value.isAttendanceCompleted || !networkMonitor.isOnline()) return

        val now = deviceClock.elapsedMs()
        if (lastAttendanceWarmUpMs?.let { now - it < ATTENDANCE_WARM_UP_INTERVAL_MS } == true) return

        lastAttendanceWarmUpMs = now
        viewModelScope.launch { userRepository.warmUpAttendance() }
    }

    fun closeAttendanceDialog() {
        _showAttendanceDialog.value = false
    }

    /**
     * 홈이 보일 때마다(ON_RESUME) 호출 — 첫 진입 포함
     * 1. 저장되지 않은 학습 세션 확인 (결과 화면에서 돌아올 때는 ViewModel이 유지되어 init이 다시 실행되지 않음)
     * 2. 복구 확인이 끝난 뒤에 자동 출석 판단 (두 창이 겹치지 않도록 순서 고정)
     * 복구 처리 중에는 지워지기 전의 백업을 다시 읽어 창이 되살아나지 않도록 건너뜀
     */
    fun onHomeResumed() {
        // 공부 중 최근 앱에서 밀어 닫은 뒤 다시 켜면 타이머가 도는 채로 홈이 열린다. 도는 타이머는 멈추지 않고
        // 진행 중인 학습(ongoingStudy)으로 보여준다. 이미 끝난 세션과 24시간 안내만 정리한다 (#883)
        studySessionController.onHomeShown()
        // 출석 함수를 부를 때 토큰 발급을 기다리지 않게 미리 받아 둔다 (#882)
        // 오프라인에서는 새로 발급받을 수 없으므로 건너뛴다
        if (networkMonitor.isOnline()) appCheckTokenPrefetcher.prefetch()
        // 알림을 눌러 학습 화면으로 가는 중 — 갈 세션이 없으면 MainActivity가 이 함수를 다시 부른다 (#883)
        if (studySessionController.isOpenRequested.value) return
        if (_isRecovering.value) return
        recoveryCheckJob?.cancel()
        recoveryCheckJob = viewModelScope.launch {
            if (findOngoingSession() == null) getRecoverySessionUseCase()
                .onSuccess { backup ->
                    // 확인하는 사이 알림에서 재개했거나 알림을 눌렀으면 복구 창을 띄우지 않는다 (#883)
                    val session = backup.takeIf { findOngoingSession() == null && !studySessionController.isOpenRequested.value }
                    // 창이 저장/폐기 모드로 먼저 그려지지 않도록 세션보다 먼저 바꾼다
                    // 기준은 FinishStudyingUseCase의 사전 검사와 같은 StudyLog.isTooOldToSave (기기 시계 기준, 시작 시각 0도 true)
                    _isRecoverySessionTooOld.value =
                        session != null && StudyLog.isTooOldToSave(session.startedAt, System.currentTimeMillis())
                    _recoverySession.value = session
                }
            // 조회가 실패해도 판단을 진행한다. 실패 종류는 UnknownUser(아래 decideAutomaticAttendance가 currentUser null로 조용히 반환)
            // 와 로컬 읽기 실패(이번 복귀에는 복구 창을 못 띄우며, 이후 백업이 발견되면 HomeScreen의 recoverySession == null 조건이 출석 창을 숨김)
            // 초기 로딩이 끝난 뒤(첫 화분 반영 후) 출석을 판단해, 로딩 화면 위에 출석 창이 먼저 뜨지 않게 한다 (#487)
            isLoading.first { !it }
            decideAutomaticAttendance()
        }
    }

    private fun decideAutomaticAttendance() {
        // 같은 날 복귀는 아직 갱신되지 않은 유저 정보가 방금 한 출석 상태를 덮어쓰지 않도록 건너뛴다
        if (lastAutoAttendanceDate == serverDateTracker.today()) return

        // 복구 세션 조회(getRecoverySessionUseCase)가 이미 ensureCurrentUserUseCase로 세션 만료를 알렸으므로
        // 이벤트 중복을 막기 위해 여기서는 현재 값을 직접 읽고, 값이 없으면 이벤트 없이 반환한다
        val user = userRepository.currentUser.value ?: return
        _attendanceUiState.update { user.monthCheck.toAttendanceUiStateKeeping(it, serverDateTracker.today()) }
        maybeShowAutomaticAttendanceDialog()
    }

    private fun observeUserItem() {
        viewModelScope.launch {
            userRepository.currentUser.collect { currentUser ->
                currentUser?.let {
                    _userItem.value = it.item
                    _userName.value = it.nickname

                    _attendanceUiState.update { currentUiState ->
                        it.monthCheck.toAttendanceUiStateKeeping(currentUiState, serverDateTracker.today())
                    }
                }
            }
        }
    }

    /**
     * 복구 저장 (#453)
     * - 저장됨 / 이미 저장됨: 창 닫기 (같은 세션 ID라 중복 저장 없음)
     * - 대기 중(오프라인): 창 닫기, 백업은 유지 — 연결되면 자동 전송되고 다음 홈 복귀에서 서버 반영을 확인해 정리
     * - 다시 보내도 안 되는 거부: 사유 안내 후 창 닫기 (백업은 유즈케이스가 지움)
     * - 저장 실패(서버 상태 확인 불가 등): 창을 유지해 다시 선택할 수 있게 함
     */
    fun recoverSession() {
        val session = _recoverySession.value ?: return
        if (_isRecovering.value) return
        recoveryCheckJob?.cancel()
        _isRecovering.value = true
        // 저장하는 동안 알림에서 같은 세션을 다시 시작하지 않게 먼저 내려놓는다 (#883)
        studySessionController.close()
        viewModelScope.launch {
            recoverStudySessionUseCase(session)
                .onSuccess { result ->
                    _recoverySession.value = null
                    maybeShowAutomaticAttendanceDialog()
                    sendToast(
                        when (result) {
                            StudySaveResult.Saved, StudySaveResult.AlreadySaved -> "학습 기록이 저장되었어요."
                            StudySaveResult.Pending -> "네트워크에 연결되면 학습 기록이 자동으로 저장돼요."
                            is StudySaveResult.Rejected -> result.reason.message
                        }
                    )
                    deleteStudyingUserInfo()
                }
                .onFailure { error ->
                    when (error) {
                        is AppError.UnknownUser -> ensureCurrentUserUseCase()
                        else -> sendToast(error.message)
                    }
                }
            _isRecovering.value = false
        }
    }

    /** 로컬 백업만 지우면 바로 끝나므로 네트워크 상태와 상관없이 창을 닫음 */
    fun discardSession() {
        if (_isRecovering.value) return
        recoveryCheckJob?.cancel()
        _isRecovering.value = true
        studySessionController.close()
        viewModelScope.launch {
            studyingRepository.clearLocalSession()
                .onSuccess {
                    _recoverySession.value = null
                    maybeShowAutomaticAttendanceDialog()
                    deleteStudyingUserInfo()
                }
                .onFailure { error -> sendToast(error.message) }
            _isRecovering.value = false
        }
    }

    /**
     * "공부 중" 표시(studying/{uid}) 삭제 — 오프라인이면 연결 후 반영되므로 완료를 기다리지 않음
     * 실패해도 복구·폐기 결과에는 영향이 없어 별도 처리 없음 (에러 로그는 레포지토리에서 찍고 있음)
     */
    private fun deleteStudyingUserInfo() {
        viewModelScope.launch { studyingRepository.deleteStudyingUserInfo() }
    }

    /**
     * 공부 중 화분 목록을 구독해 대표 화분을 고르고, 첫 화분(화분이 없으면 Pot.EMPTY)을 반영한 뒤 초기 로딩을 해제한다 (#487)
     * 실시간 구독이라 collect가 끝나지 않으므로 해제는 collect 안에서 한다.
     * 조회에 실패하면 Flow가 끝나므로, collect가 끝난 뒤에도 해제해 로딩에 갇히지 않게 하고
     * 받은 목록이 없으면 실패로 표시한다 (#873)
     */
    private fun loadActivePot(uid: String){
        potsJob?.cancel()
        potsJob = viewModelScope.launch {
            safeRunCatching {
                getPotListUseCase.getStudyingPots(uid = uid)
                    .collect { result ->
                        val pots = result.getOrNull() ?: return@collect // 실패 로그는 Repository에서 남긴다
                        hasReceivedPots = true
                        _isPotLoadFailed.value = false
                        _studyingPots.value = pots

                        val pot = getActivePotUseCase(pots, selectedPotId.value)
                        val previousPotId = _displayPot.value.id
                        _displayPot.value = pot
                        updateProgressAndCondition(pot)
                        if (pot.id.isNotEmpty() && pot != Pot.EMPTY) {
                            // 화분 목록이 다시 방출됐는데(어느 화분 문서든 바뀌면) 대표 화분이 그대로면 조회하는 동안 지금 값을 그대로 둔다
                            // 다른 화분으로 바뀌었으면 이전 화분의 시간이 보이지 않게 조회 중으로 돌린다 (#584)
                            fetchTodayStudyTime(uid, pot.id, keepCurrent = pot.id == previousPotId)
                        } else {
                            todayStudyTimeJob?.cancel()
                            _todayStudyTime.value = ZERO_STUDY_TIME
                        }
                        // 화분을 반영한 뒤 해제해야 첫 화면에 기본 화면(Pot.EMPTY)이 그려지지 않는다
                        // 두 번째 방출부터는 이미 해제된 상태라 변화 없음
                        loaded()
                    }
            }.onFailure { throwable ->
                Log.e("HomeViewModel", "화분 목록 처리 실패", throwable)
            }
            _isPotLoadFailed.value = !hasReceivedPots
            // 목록을 받지 못하고 끝났거나(조회 실패, uid 없음) 예외로 끝난 경우의 해제
            loaded()
        }
    }

    /** 화분 카드 실패 안내의 "다시 시도" (#873). 결과가 올 때까지 첫 로딩과 같은 로딩 화면을 보여 준다 */
    fun retryLoadPots() {
        if (!_isPotLoadFailed.value || isLoading.value) return
        _isLoading.value = true
        ensureCurrentUserUseCase { user -> loadActivePot(user.uid) } ?: loaded()
    }

    private fun sendToast(message: String) {
        viewModelScope.launch {
            _eventChannel.send(HomeEvent.ShowToast(message))
        }
    }

    /**
     * 화분 하나의 오늘 학습 시간 조회
     * keepCurrent = false면 조회 중(null)으로 돌려 이전 값이 보이지 않게 한다 (첫 진입·화분 변경)
     * 실패하면 다른 상태와 같은 형식의 0을 보여주고 토스트로 안내한다
     */
    private fun fetchTodayStudyTime(uid: String, potId: String, keepCurrent: Boolean = false) {
        todayStudyTimeJob?.cancel()
        if (!keepCurrent) _todayStudyTime.value = null
        todayStudyTimeJob = viewModelScope.launch {
            getTodayTotalStudyTimeUseCase(uid, potId)
                .onSuccess { totalMillis ->
                    _todayStudyTime.value = TimeFormatter.formatToHoursMinutes(totalMillis)
                }
                .onFailure { error ->
                    _todayStudyTime.value = ZERO_STUDY_TIME
                    sendToast(error.message)
                }
        }
    }

    fun confirmPotChange(pot: Pot) {
        if (pot.id.isEmpty() || pot == Pot.EMPTY) return

        val isSamePot = pot.id == _displayPot.value.id
        // 화분 목록이 다시 방출될 때도 이 화분을 고르도록 먼저 바꾼다 (#582)
        selectedPotId.value = pot.id
        _displayPot.value = pot

        if (!isSamePot) {
            // 다른 화분이면 새 화분 조회가 끝나기 전에 이전 화분의 시간이 보이지 않도록 조회 중으로 돌린다 (#584)
            todayStudyTimeJob?.cancel()
            _todayStudyTime.value = null
        }

        updateProgressAndCondition(pot)
        _showPotChangeDialog.value = false

        ensureCurrentUserUseCase { user ->
            fetchTodayStudyTime(user.uid, pot.id, keepCurrent = isSamePot)
            scheduleSaveLastSelectedPot(pot.id)
        }
    }

    private fun scheduleSaveLastSelectedPot(potId: String) {
        saveLastPotJob?.cancel()
        saveLastPotJob = viewModelScope.launch {
            delay(1_000L)
            // 실패해도 화면은 selectedPotId로 선택한 화분을 유지하므로 결과를 따로 처리하지 않는다 (로그는 Repository가 남김)
            ensureCurrentUserUseCase { user ->
                userRepository.updateLastSelectedPot(user.uid, potId)
            }
        }
    }

    fun setShowPotChangeDialog(show: Boolean) {
        if (show && potsJob?.isActive != true) {
            ensureCurrentUserUseCase { user ->
                loadActivePot(user.uid)
            }
        }
        _showPotChangeDialog.value = show
    }

    fun checkAttendance() {
        if (_attendanceUiState.value.isChecking) return
        // 출석은 서버 시각으로만 판정하므로 오프라인에서는 요청하지 않는다 (#531)
        if (!networkMonitor.isOnline()) {
            sendToast(ATTENDANCE_OFFLINE_MESSAGE)
            return
        }

        viewModelScope.launch {
            _attendanceUiState.update { it.copy(isChecking = true) }

            try {
                ensureCurrentUserUseCase { user ->
                    // 사용자는 서버가 로그인 토큰으로 확인한다. 여기서는 세션 만료만 먼저 확인한다
                    userRepository.checkAttendance()
                        .onSuccess { decision -> applyAttendanceDecision(decision) }
                        .onFailure { error ->
                            when (error) {
                                is AppError.UnknownUser -> ensureCurrentUserUseCase()
                                // 응답만 못 받았고 서버에서는 처리됐을 수 있다.
                                // 출석판은 유저 문서 구독(observeUserItem의 currentUser)이 서버 값으로 갱신한다
                                is AppError.Network ->
                                    _eventChannel.send(HomeEvent.ShowToast(ATTENDANCE_NETWORK_ERROR_MESSAGE))
                                else -> _eventChannel.send(HomeEvent.ShowToast(error.message))
                            }
                        }
                }
            } finally {
                _attendanceUiState.update { it.copy(isChecking = false) }
            }
        }
    }

    /**
     * 서버가 판정한 출석 결과를 출석판에 반영한다.
     * 이미 출석했거나 이번 달을 다 채운 경우도 버튼을 완료 상태로 바꾼다 (#882)
     */
    private fun applyAttendanceDecision(decision: AttendanceDecision) {
        // 기기 날짜로 기억해 둔 자동 출석 판단 날짜를 서버 날짜로 맞춘다
        // (기기 날짜가 하루 빨랐다면, 그대로 두면 실제 다음 날의 판단을 이미 한 것으로 보고 건너뛴다)
        lastAutoAttendanceDate = serverDateTracker.today()

        when (decision) {
            is AttendanceDecision.Success -> _attendanceUiState.update {
                it.copy(
                    count = decision.newCount,
                    buttonText = if (decision.isMonthCompleted) {
                        ATTENDANCE_MONTH_DONE_TEXT
                    } else {
                        ATTENDANCE_TODAY_DONE_TEXT
                    },
                    isAttendanceCompleted = true,
                    reward = decision.reward
                )
            }

            AttendanceDecision.AlreadyChecked -> {
                // 응답에는 횟수가 없어 저장된 출석 정보로 다시 계산한다 (기기 날짜가 다음 달이라 0칸으로 보이던 것도 바로잡는다)
                // 유저 문서가 아직 갱신되지 않았으면 실제보다 적을 수 있고, 갱신되면 observeUserItem이 바로잡는다
                val savedCount = userRepository.currentUser.value?.monthCheck
                    ?.toAttendanceUiState(serverDateTracker.today())?.count
                _attendanceUiState.update {
                    it.copy(
                        count = savedCount ?: it.count,
                        buttonText = ATTENDANCE_TODAY_DONE_TEXT,
                        isAttendanceCompleted = true
                    )
                }
                sendToast(ATTENDANCE_ALREADY_CHECKED_MESSAGE)
            }

            AttendanceDecision.MonthCompleted -> {
                _attendanceUiState.update {
                    it.copy(
                        count = MONTHLY_ATTENDANCE_LIMIT,
                        buttonText = ATTENDANCE_MONTH_DONE_TEXT,
                        isAttendanceCompleted = true
                    )
                }
                sendToast(ATTENDANCE_MONTH_COMPLETED_MESSAGE)
            }
        }
    }

    /**
     * 출석 보상 창을 닫는다. 오늘 출석이 끝났으면 뒤에 있는 출석 창도 함께 닫는다 (#882)
     * 보상 창을 띄운 채 자정이 지나 새 날의 출석 창으로 바뀌었으면 출석할 수 있게 남겨 둔다
     */
    fun dismissAttendanceReward() {
        if (_attendanceUiState.value.isAttendanceCompleted) _showAttendanceDialog.value = false
        _attendanceUiState.update { it.copy(reward = null) }
    }

    // 홈 아이템 칸의 보너스 박스 클릭 — 개봉 중이면 무시, 박스가 없으면 안내, 있으면 개수 선택 다이얼로그를 연다
    fun onBonusBoxClick() {
        if (_isBoxOpening.value) return
        if (_userItem.value.box <= 0) {
            sendToast(NO_BONUS_BOX_MESSAGE)
        } else {
            viewModelScope.launch { _eventChannel.send(HomeEvent.OpenBonusBoxDialog) }
        }
    }

    fun openBoxes(count: Int) {
        if (count <= 0) return
        if (_isBoxOpening.value) return

        val requestId = pendingBoxRequest?.takeIf { it.count == count }?.requestId
            ?: UUID.randomUUID().toString()
        pendingBoxRequest = PendingBoxRequest(count, requestId)

        viewModelScope.launch {
            _isBoxOpening.value = true
            try {
                openBonusBoxUseCase(count, requestId)
                    .onSuccess { droppedItem ->
                        pendingBoxRequest = null
                        // 비어 있어도 보낸다: 화면이 이 이벤트로 개봉 다이얼로그를 닫는다
                        _eventChannel.send(HomeEvent.BonusBoxResult(droppedItem))
                    }
                    .onFailure { error ->
                        // 연결 끊김·서버 오류는 서버에서 처리됐을 수도 있으므로 다음 시도에 같은 requestId를 쓴다
                        // 박스 부족 등 서버가 거절한 경우는 처리되지 않았으므로 버린다
                        if (error !is AppError.Network && error !is AppError.Server) {
                            pendingBoxRequest = null
                        }
                        when (error) {
                            // OpenBonusBoxUseCase가 이미 ensureCurrentUserUseCase로 세션 만료를 알렸다
                            is AppError.UnknownUser -> Unit
                            else -> sendToast(error.message)
                        }
                    }
            } finally {
                _isBoxOpening.value = false
            }
        }
    }

    // 레벨업 재검증
    private fun recheckLevelUpCondition(pot: Pot) {
        val ready = pot.id.isNotEmpty() &&
                pot != Pot.EMPTY &&
                checkLevelUpConditionUseCase(pot.potLevel, pot.potTotalStudyingTime)

        _uiState.update { it.copy(levelUpReady = ready) }
    }

    /**
     * 레벨업 다이얼로그 표시 내용을 화분·보유 아이템 최신 값으로 다시 만든다 (#678)
     * - 열린 사이 아이템 수가 바뀌면(학습 보상, 다른 기기 사용 등) 바뀐 보유 개수로 다시 그린다
     * - 연 화분이 아니거나(삭제 등으로 대표 화분이 바뀜) 레벨이 달라지면(레벨업 반영, 다른 기기에서 레벨업) 닫는다
     *   → 이 기기의 레벨업도 기기 캐시에 반영되는 즉시 레벨이 바뀌어 결과를 받기 전에 닫힌다 (처리 중 표시는 LoadingDialog가 이어서 함)
     * - 완료 화분·최고 레벨이 되면(buildLevelUpDialogUiState가 null) 닫는다
     */
    private fun observeLevelUpDialog() {
        viewModelScope.launch {
            combine(levelUpDialogTarget, _displayPot, _userItem) { target, pot, item ->
                target
                    ?.takeIf { pot.id == it.potId && pot.potLevel == it.level }
                    ?.let { buildLevelUpDialogUiState(pot, item) }
            }.collect { dialog ->
                if (dialog == null) levelUpDialogTarget.value = null
                _uiState.update { it.copy(levelUpDialog = dialog) }
            }
        }
    }

    /**
     * 홈 "화분 레벨업" 버튼 (#678): 바로 요청하지 않고 필요한 재료·학습 시간을 보여주는 확인 다이얼로그를 연다
     * 최고 레벨·완료 화분은 다이얼로그 대신 지금처럼 안내만 한다 (문구는 LevelUpPotUseCase와 같음)
     */
    fun onLevelUpClick() {
        val pot = _displayPot.value
        if (pot.id.isEmpty() || pot == Pot.EMPTY) return
        if (_uiState.value.isLoading) return
        when {
            pot.isCompleted -> sendToast(LevelUpPotUseCase.COMPLETED_POT_MESSAGE)
            PotLevelConditions.getMinHours(pot.potLevel) == null -> sendToast(LevelUpPotUseCase.MAX_LEVEL_MESSAGE)
            else -> levelUpDialogTarget.value = LevelUpDialogTarget(pot.id, pot.potLevel)
        }
    }

    /** 레벨업 다이얼로그 닫기 — 처리 중에는 닫지 않는다 (다이얼로그 취소 버튼·바깥 터치도 막혀 있음) */
    fun onLevelUpDialogDismiss() {
        if (_uiState.value.isLoading) return
        levelUpDialogTarget.value = null
    }

    // 레벨업 다이얼로그의 "레벨업" 버튼 (#456, #678)
    // 조건이 부족해 보이면(버튼이 흐림) 요청하지 않고 부족한 내용만 안내한다
    // 충족해 보이면 LevelUpPotUseCase가 기기 캐시 값으로 다시 확인한 뒤 요청한다 (그 사이 바뀐 경우 UseCase 문구로 안내)
    // 레벨 이미지·아이템 개수는 화분·유저 실시간 구독이 기기 캐시 반영 즉시 갱신하므로 직접 바꾸지 않는다
    // (서버에서 거부되면 캐시가 되돌아가 구독이 원래 값으로 다시 그린다)
    fun onLevelUpConfirm() {
        // 처리 중 연타 가드 — 같은 레벨업 batch가 두 번 가지 않게 한다 (두 번 가도 규칙이 두 번째를 거부함)
        if (_uiState.value.isLoading) return
        val dialog = _uiState.value.levelUpDialog ?: return
        dialog.notReadyMessage?.let { message ->
            sendToast(message)
            return
        }
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            levelUpPotUseCase(dialog.potId)
                .onSuccess { result ->
                    levelUpDialogTarget.value = null
                    _uiState.update { it.copy(isLoading = false) }
                    // 새 레벨은 요청한 다이얼로그의 레벨 + 1
                    // UseCase는 요청 시점의 기기 캐시 화분 레벨로 요청하므로, 누른 뒤 요청 전에 레벨이 바뀌지 않았다는 전제다
                    _eventChannel.send(
                        HomeEvent.LevelUpSuccess(
                            newLevel = dialog.newLevel,
                            isPending = result == SaveResult.Pending
                        )
                    )
                }
                .onFailure { e ->
                    // 다이얼로그를 직접 닫지 않는다
                    // - 쓰기가 기기 캐시에 반영되기 전에 끝난 실패(UseCase 사전 확인·화분 조회 실패 등)는 열린 채 남아 다시 시도할 수 있다
                    // - 서버 거부는 캐시 반영으로 레벨이 바뀌어 이미 닫힌 뒤라 토스트만 뜬다 (캐시가 되돌아가도 다시 열지 않음)
                    //   (캐시 반영이 서버 응답보다 먼저 화분 구독에 닿는다는 전제)
                    _uiState.update { it.copy(isLoading = false) }
                    when (e) {
                        // LevelUpPotUseCase가 이미 ensureCurrentUserUseCase로 세션 만료를 알렸다
                        is AppError.UnknownUser -> Unit
                        else -> sendToast(e.message)
                    }
                }
        }
    }

    //바 계산 & 레벨업 조건 검증 일괄 처리용
    private fun updateProgressAndCondition(pot: Pot) {
        // 진행 바는 레벨마다 0~100%, 100% = 레벨업 가능 (#679)
        val progress = buildLevelUpProgress(pot)
        _uiState.update {
            it.copy(
                levelUpProgress = progress.progress,
                levelUpProgressText = progress.text
            )
        }
        recheckLevelUpCondition(pot)
    }
}
