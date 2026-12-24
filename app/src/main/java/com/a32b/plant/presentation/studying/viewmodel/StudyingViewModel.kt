package com.a32b.plant.presentation.studying.viewmodel

import com.a32b.plant.domain.type.PotType
import android.os.SystemClock
import android.widget.Toast
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.BuildConfig
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.type.StudySaveRejection
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studying.ClaimDailyNotificationGuideUseCase
import com.a32b.plant.domain.usecase.studying.FinishStudyingUseCase
import com.a32b.plant.domain.usecase.studying.GetRecoverySessionUseCase
import com.a32b.plant.domain.usecase.studying.GetStudyingGoalDraftUseCase
import com.a32b.plant.domain.usecase.studying.GetStudyingUsersUseCase
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUserCountUseCase
import com.a32b.plant.domain.usecase.studying.ObserveStudyingUsersUseCase
import com.a32b.plant.domain.usecase.studying.SaveStudyingGoalDraftUseCase
import com.a32b.plant.presentation.core.type.StudyingGoalCheckMode
import com.a32b.plant.presentation.goalPresets.viewmodel.GOAL_PRESET_POT_MISSING_MESSAGE
import com.a32b.plant.presentation.studying.NotificationAccess
import com.a32b.plant.presentation.studying.StudyingConstants.MAX_STUDY_LOG_SIZE
import com.a32b.plant.presentation.studying.StudyingConstants.STUDY_LOG_LIMIT_MESSAGE
import com.a32b.plant.presentation.studying.StudyingConstants.STUDY_LOG_LIMIT_TOAST_INTERVAL_MS
import com.a32b.plant.presentation.studying.session.StudySessionController
import com.a32b.plant.presentation.studying.session.StudySessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StudyLogUi(
    val log: String = "",
    val isCompleted: Boolean = false
)
data class StudyingUiState(
    // 화분의 태그 이름. 공부 중 배지·결과 화면에 보인다
    val tag: String,
    // 함께 공부 중 목록을 묶는 대분류 이름 (#893). 화분 태그에서 정해지고 바뀌지 않는다
    val studyingCategory: String = "",
    val title: String,
    val level: String,
    // 화분 종류 id (#889). 결과 화면으로 그대로 넘긴다
    val potType: String = PotType.DEFAULT_ID,
    val timer: Long = 0L,
    val isStudying: Boolean = false, //스톱워치 가동을 위한 공부중 여부 체크
    val buttonText: String = "일시정지",
    // 같은 분류로 공부 중인 사람 — 카드에 보일 인원보다 1명 더 받는다 ("더 보기"를 보일지 판단, #893)
    val studyingUsers: List<StudyingUser> = emptyList(),
    // 나를 뺀 공부 중인 사람이 목록에 있는지 — 있으면 카드에 인원·목록을 보인다 (#893)
    val hasOtherStudyingUsers: Boolean = false,
    // 서버에서 확인한 목록에 나 말고 아무도 없는지 — 빈 상태 안내는 이때만 보인다
    // 받기 전·오프라인·구독이 끊긴 동안에는 false라 혼자라고 안내하지 않는다 (#1028)
    val isStudyingAlone: Boolean = false,
    // 같은 분류 전체 인원 (나 포함). 한 번도 세지 못했으면 null → 인원 수만 숨김 (#893)
    val studyingUserCount: Int? = null,
    // "더 보기" 창 (#893): 열려 있는 동안만 불러온다
    val isMoreStudyingUsersShown: Boolean = false,
    val isMoreStudyingUsersLoading: Boolean = false,
    val moreStudyingUsers: List<StudyingUser> = emptyList(),
    val moreStudyingUsersError: String? = null,
    val studyLog: List<StudyLogUi> = emptyList(),
    val isLocalSaved: Boolean = true, // 로컬 저장 성공 여부 체크
    val startedAt: Long = 0L,
    val isLoading: Boolean = false,
    val isFinished: Boolean = false, // 종료 확정 여부 — 종료 저장을 시작하면 화면을 떠날 때까지 true 유지
    val error: String? = null,
    val isGoalInputDialogShown: Boolean = true, //학습 목표 입력
    val goalCheckMode: StudyingGoalCheckMode? = null,
    val wasStudyingBeforeGoalInputDialog: Boolean = true,
    val wasStudyingBeforeGoalCheckDialog: Boolean = false,
    val isEditing: Boolean = false,
    val logIndex: Int? = null,
    // 목표 입력 창에서 작성 중인 글 — 창 안 remember에 두면 화면 재생성·닫기로 사라지므로 ViewModel이 들고 있음
    val goalDraft: List<String> = listOf(""),
    val isGoalDiscardConfirmShown: Boolean = false, // 작성 중인 글이 있는 상태에서 닫기를 눌렀을 때 버릴지 확인
    val goalPresetPicker: StudyingGoalPresetPicker? = null, // 자주 쓰는 목표 불러오기 창 (#895). null이면 닫힘
    val isNotificationGuideShown: Boolean = false, // 알림이 꺼져 있어 설정 화면으로 안내 (#610)
    val isTimeLimitNoticeShown: Boolean = false, // 최대 학습 시간(24시간)에 도달해 일시정지했다는 안내 (#623)
)

sealed class StudyingEvent{
    data class NavigateToStudyResult(
        val timestamp: String, //날짜 시작시간 ~ 종료 시간
        val tag: String,
        val title: String,
        val log: List<String>,
        val completed: List<Boolean>,
        val time: Long,
        val potId: String,
        val level: String,
        val sessionId: String,
        // 오프라인 등으로 서버 반영을 확인하지 못함 — 결과 화면에서 "연결되면 보상 지급" 안내
        val isSavePending: Boolean
        ): StudyingEvent()

    object NavigateToHome : StudyingEvent()
    data class ShowToast(val message: String, val duration: Int) : StudyingEvent()
    object OpenNotificationSettings : StudyingEvent()
}
@HiltViewModel
class StudyingViewModel @Inject constructor(
    private val repository: StudyingRepository,
    private val studySessionController: StudySessionController,
    private val finishStudyingUseCase: FinishStudyingUseCase,
    private val getRecoverySessionUseCase: GetRecoverySessionUseCase,
    private val userRepository: UserRepository,
    private val potRepository: PotRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase,
    private val saveStudyingGoalDraftUseCase: SaveStudyingGoalDraftUseCase,
    private val getStudyingGoalDraftUseCase: GetStudyingGoalDraftUseCase,
    private val observeStudyingUsersUseCase: ObserveStudyingUsersUseCase,
    private val observeStudyingUserCountUseCase: ObserveStudyingUserCountUseCase,
    private val getStudyingUsersUseCase: GetStudyingUsersUseCase,
    private val claimDailyNotificationGuideUseCase: ClaimDailyNotificationGuideUseCase,
    savedStateHandle: SavedStateHandle
) : BaseViewModel() {
    private val _eventChannel = Channel<StudyingEvent>(Channel.BUFFERED)
    val event = _eventChannel.receiveAsFlow()

    private val potId: String = savedStateHandle["potId"] ?: ""
    private val tagId: String = savedStateHandle["tagId"] ?: ""

    private val _uiState = MutableStateFlow(StudyingUiState(
        tag = savedStateHandle["tagName"] ?: "",
        // 대분류가 아닌 태그(이전되지 않은 예전 태그 등)면 "기타" (#893)
        studyingCategory = TagCategory.of(tagId).name,
        title = savedStateHandle["title"] ?: "",
        level = savedStateHandle["level"] ?: "",
        potType = savedStateHandle["potType"] ?: PotType.DEFAULT_ID
        )
    )
    val uiState = _uiState.asStateFlow()


    private var savedGoalCheckMode: StudyingGoalCheckMode? = null
    // 최대 개수 안내 토스트를 마지막으로 띄운 시각 (elapsedRealtime 기준, 아직 안 띄웠으면 null)
    private var lastStudyLogLimitToastMs: Long? = null
    // 목표 임시 글 저장 작업 — 입력마다 쓰지 않도록 마지막 입력 후 일정 시간 뒤에 저장
    private var goalDraftSaveJob: Job? = null
    // 이 학습 세션의 ID — 학습 기록 문서 ID로 쓰여 같은 세션이 여러 번 저장 요청돼도 한 번만 반영된다 (#453)
    // 이어서 공부하는 세션이면 그 세션의 값으로 바꾼다
    private var sessionId: String = StudyingSession.newSessionId()
    // "더 보기" 목록 불러오기 (#893) — 창을 닫거나 다시 시도하면 이전 요청을 그만둔다
    private var moreStudyingUsersJob: Job? = null
    // 자주 쓰는 목표 불러오기 (#895) — 창을 닫으면 그만둔다
    private var goalPresetJob: Job? = null

    init {
        viewModelScope.launch {
            // 종료 세션 차단과 이어서 공부 복원이 같은 백업을 보도록 한 번만 읽음 — 읽기 실패는 백업 없음과 같이 새 세션으로 시작
            val backup = repository.readLocalSession().getOrNull()
            // 알림으로 돌아왔거나 홈의 진행 중인 학습에서 들어옴 — 메모리에 있는 세션을 그대로 이어서 보여준다 (#883)
            // 백업을 읽는 동안 알림에서 재개했을 수 있으므로 읽은 뒤에 확인한다
            val ongoing = studySessionController.activeSession?.takeIf { it.time > 0L || !it.isPaused }
            if (ongoing != null) {
                // 다른 화분에서 진행 중인 학습을 새 세션이 덮어쓰지 않게 한다 (홈은 진행 중인 학습으로 보내므로 보통은 오지 않음)
                if (ongoing.potId != potId) {
                    sendToast("진행 중인 학습이 있어 홈으로 이동해요.")
                    _eventChannel.send(StudyingEvent.NavigateToHome)
                    return@launch
                }
                showSession(ongoing)
                noticeIfTimeLimitReached()
                observeSession()
                loaded()
                return@launch
            }
            // 종료했지만 저장되지 않은 세션을 새 공부가 덮어쓰지 않도록, 시작하지 않고 홈 복구 창으로 보냄
            if (isUnsavedFinishedSession(backup)) {
                sendToast("저장되지 않은 학습 기록이 있어 홈으로 이동해요.")
                _eventChannel.send(StudyingEvent.NavigateToHome)
                return@launch
            }
            openSession(backup)
            observeSession()
            // 세션(타이머·목표 다이얼로그 표시 여부)이 확정된 뒤 화면 노출
            loaded()
        }
        observeStudyingUsers()
    }

    /**
     * 홈 복구 창이 처리할 종료 세션인지 — 복구 대상 기준은 홈 복구 창과 같은 StudyingSession.isRecoverableBy 사용
     * 유저 정보가 없으면 막지 않고 진행 (기존과 동일). 세션 만료 알림은 이어지는 세션 저장(StudySessionController.open)이 보내므로
     * 여기와 openSession에서는 ensureCurrentUserUseCase 대신 현재 값을 직접 읽음
     *
     * 종료 세션이면 홈 복구 창과 같은 판단(GetRecoverySessionUseCase)으로 한 번 더 확인한다 (#453)
     * - 저장 요청이 대기열에 남은 세션(오프라인 종료)은 연결되면 자동 저장되므로 막지 않는다
     *   → 오프라인에서도 이어서 여러 세션을 공부할 수 있다 (새 세션 백업이 덮어써도 대기열의 저장은 그대로 전송됨)
     * - 이미 서버에 저장된 세션은 판단 중에 백업이 지워지므로 막지 않는다
     */
    private suspend fun isUnsavedFinishedSession(session: StudyingSession?): Boolean {
        if (session == null || session.status != StudyingSessionStatus.FINISHED) return false
        val uid = userRepository.currentUser.value?.uid ?: return false
        if (!session.isRecoverableBy(uid)) return false
        return getRecoverySessionUseCase().getOrNull()?.status == StudyingSessionStatus.FINISHED
    }

    /** 같은 화분에서 공부하던 백업이 있으면 이어서, 없으면 새 세션으로 연다 */
    private suspend fun openSession(backup: StudyingSession?) {
        // 종료한 세션은 이어서 공부하지 않으므로 공부 중이던 세션만 복원
        val session = backup?.takeIf { it.potId == potId && it.status == StudyingSessionStatus.STUDYING }
        // 이어서 공부하는 세션은 같은 세션 ID를 쓴다 (이전 버전 백업은 값이 없어 새 ID 유지)
        if (session != null && session.sessionId.isNotBlank()) sessionId = session.sessionId
        val userId = userRepository.currentUser.value?.uid.orEmpty()
        val state = _uiState.value
        val startedAt = state.startedAt.takeIf { it != 0L } ?: System.currentTimeMillis()

        // 목표 입력 단계(0초, 목표 없음)에서 앱이 종료된 세션 — 처음 시작할 때처럼 타이머를 멈춘 채
        // 목표 입력 창을 다시 띄우고 작성 중이던 글을 복원 (시간이 쌓인 세션은 아래에서 이어서 복원, #253)
        if (session == null || (session.time == 0L && session.log.orEmpty().none { it.isNotBlank() })) {
            if (session != null) restoreGoalDraft()
            studySessionController.open(
                StudyingSession(
                    userId = userId,
                    tag = state.tag,
                    title = state.title,
                    potId = potId,
                    time = 0L,
                    log = emptyList(),
                    startedAt = startedAt,
                    isPaused = true,
                    status = StudyingSessionStatus.STUDYING,
                    sessionId = sessionId,
                    completed = emptyList(),
                    tagId = tagId,
                    level = state.level,
                    potType = state.potType
                )
            )
            return
        }

        val restored = session.copy(
            userId = userId,
            // 24시간을 넘긴 백업(타이머가 24시간에서 멈추기 전 버전)은 24시간으로 맞춘다 (#623)
            time = StudyLog.capStudyingTime(session.time),
            startedAt = session.startedAt.takeIf { it != 0L } ?: startedAt,
            sessionId = sessionId,
            // 이전 버전 백업에는 화분 정보가 없으므로 화면이 받은 값으로 채운다 (#883)
            tagId = tagId,
            level = state.level,
            potType = state.potType
        )
        showSession(restored)
        studySessionController.open(restored)
        // 일시정지 중이던 세션도 재개를 누르기 전에 저장할 수 있는 세션인지 먼저 확인한다 (#633)
        if (studySessionController.stopIfTooOld()) return
        // 24시간에 도달한 세션은 공부 중이던 백업이어도 일시정지 상태로 두고 안내한다 (#623)
        if (noticeIfTimeLimitReached()) return
        // 일시정지 중이었으면 사용자가 재개할 때까지 타이머를 시작하지 않는다
        if (!session.isPaused) startStopwatch()
    }

    /** 진행 중이던 세션을 화면에 보여준다 — 목표 입력 창은 띄우지 않는다 */
    private fun showSession(session: StudyingSession) {
        sessionId = session.sessionId
        _uiState.update {
            it.copy(
                timer = session.time,
                startedAt = session.startedAt,
                // 완료 체크도 함께 복원 (이전 버전 백업은 완료 상태가 없어 미완료)
                studyLog = session.log
                    ?.mapIndexed { index, log -> StudyLogUi(log = log, isCompleted = session.completed.getOrNull(index) ?: false) }
                    ?.filter { it.log.isNotBlank() }
                    ?: emptyList(),
                isGoalInputDialogShown = false,
                isStudying = !session.isPaused
            )
        }
    }

    /**
     * 공통 관리자의 세션 상태를 화면에 반영한다 (#883)
     * 화면 버튼, 알림 버튼, 타이머 서비스 중 어디에서 바뀌어도 여기로 들어온다
     */
    private fun observeSession() {
        viewModelScope.launch {
            studySessionController.state.collect(::applySession)
        }
    }

    private fun applySession(state: StudySessionState?) {
        // 종료가 확정된 뒤에는 결과 화면으로 넘길 값을 바꾸지 않는다
        if (_uiState.value.isFinished) return
        if (state == null || state.session.sessionId != sessionId) {
            // 로그아웃·세션 만료 등으로 세션이 정리됨
            _uiState.update { it.copy(isStudying = false) }
            return
        }
        if (state.isTooOld) {
            onSessionTooOld()
            return
        }
        val session = state.session
        val wasStudying = _uiState.value.isStudying
        _uiState.update {
            it.copy(
                timer = session.time,
                startedAt = session.startedAt,
                isStudying = state.isRunning,
                isLocalSaved = state.isLocalSaved,
                // 종료 확인 창이 열린 사이 알림에서 재개했으면, 그 뒤 다시 일시정지해도 창을 닫을 때 재개하지 않는다
                // 멈춰 있다가 도는 중으로 바뀔 때만 지운다 — 창을 열며 일시정지할 때도 도는 중 상태(시간 반영)가 한 번 먼저 온다
                wasStudyingBeforeGoalCheckDialog = it.wasStudyingBeforeGoalCheckDialog && !(state.isRunning && !it.isStudying)
            )
        }
        // 공부 중에 24시간에 도달해 스스로 멈췄으면 안내한다 (#623)
        if (wasStudying && !state.isRunning) noticeIfTimeLimitReached()
    }

    /** 같은 계정·같은 화분에서 작성 중이던 목표 임시 글을 입력 창에 복원 — 읽기 실패나 글이 없으면 빈 입력 창 그대로 */
    private suspend fun restoreGoalDraft() {
        getStudyingGoalDraftUseCase(potId).getOrNull()?.let { logs ->
            _uiState.update { it.copy(goalDraft = logs.take(MAX_STUDY_LOG_SIZE)) }
        }
    }

    /** 목표 입력 창 글 변경 — 처음 입력 창의 글만 로컬에 임시 저장 (수정 창은 재진입 시 다시 열리지 않으므로 저장하지 않음) */
    fun onGoalDraftChange(logs: List<String>) {
        _uiState.update { it.copy(goalDraft = logs) }
        if (_uiState.value.isEditing) return
        goalDraftSaveJob?.cancel()
        goalDraftSaveJob = viewModelScope.launch {
            delay(GOAL_DRAFT_SAVE_DELAY_MS)
            saveStudyingGoalDraftUseCase(potId, logs) // 실패해도 입력·공부에는 영향 없으므로 별도 처리 없음
        }
    }

    /** 목표 임시 글 삭제 — 대기 중인 저장이 삭제 뒤에 실행돼 글이 되살아나지 않도록 먼저 취소 */
    private fun clearGoalDraft() {
        val pendingSave = goalDraftSaveJob
        goalDraftSaveJob = null
        viewModelScope.launch {
            pendingSave?.cancelAndJoin()
            repository.clearLocalGoalDraft() // 실패해도 다음 입력에서 덮어쓰고, 다른 화분·계정 글은 조회 시 걸러지므로 별도 처리 없음
        }
    }

    /** 목표 입력 창 닫기 버튼 — 작성한 내용이 있으면 버릴지 먼저 확인 */
    fun onGoalInputDialogCloseRequest() {
        val state = _uiState.value
        // 불러오기와 닫기를 거의 동시에 눌러 불러오기 창이 먼저 열렸으면 무시 (버리기 확인 창이 겹쳐 뜨지 않게)
        if (state.goalPresetPicker != null) return
        val hasContent = if (state.isEditing) {
            // 수정 창은 기존 목표가 채워져 있으므로 원래 글에서 바뀌었을 때만 확인
            val index = state.logIndex
            index != null && state.goalDraft.getOrNull(index).orEmpty() != state.studyLog.getOrNull(index)?.log.orEmpty()
        } else {
            state.goalDraft.any { it.isNotBlank() }
        }
        if (hasContent) _uiState.update { it.copy(isGoalDiscardConfirmShown = true) }
        else onGoalInputDialogChange(false)
    }

    /** 버리기 확인 창에서 취소 — 입력 창과 작성 중인 글 유지 */
    fun onGoalDiscardCancel() = _uiState.update { it.copy(isGoalDiscardConfirmShown = false) }

    /** 버리기 확인 창에서 버리기 — 입력 창을 닫고 임시 글 삭제 */
    fun onGoalDiscardConfirm() {
        _uiState.update { it.copy(isGoalDiscardConfirmShown = false) }
        onGoalInputDialogChange(false)
    }

    /**
     * 자주 쓰는 목표 불러오기 창 열기 (#895). [index]: 지금 보고 있는 칸 — 고른 목표가 이 칸을 덮어쓴다
     * 이 기기에서 저장한 목표는 기기 캐시에 바로 반영되므로 캐시에서 먼저 읽는다 (오프라인에서도 열림)
     */
    fun onGoalPresetPickerOpen(index: Int) {
        val state = _uiState.value
        // 닫기·완료와 거의 동시에 눌러 입력 창이 먼저 닫혔거나 버리기 확인 창이 떴으면 무시
        if (!state.isGoalInputDialogShown || state.isGoalDiscardConfirmShown || state.goalPresetPicker != null) return
        _uiState.update { it.copy(goalPresetPicker = StudyingGoalPresetPicker(targetIndex = index)) }
        goalPresetJob = viewModelScope.launch {
            val user = ensureCurrentUserUseCase().getOrNull()
            if (user == null) { // 세션 만료 안내는 유즈케이스가 보낸다
                closeGoalPresetPicker()
                return@launch
            }
            potRepository.getPotPreferringCache(user.uid, potId)
                .onSuccess { pot ->
                    updateGoalPresetPicker {
                        it.copy(
                            isLoading = false,
                            presets = pot?.goalPresets.orEmpty(),
                            errorMessage = if (pot == null) GOAL_PRESET_POT_MISSING_MESSAGE else null
                        )
                    }
                }
                .onFailure { e -> updateGoalPresetPicker { it.copy(isLoading = false, errorMessage = e.message) } }
        }
    }

    /** 목표를 고르면 지금 칸을 바꾸고 창을 닫는다. 직접 입력할 때처럼 다른 칸과 같은 목표도 넣을 수 있다 */
    fun onGoalPresetSelect(preset: String) {
        val picker = _uiState.value.goalPresetPicker ?: return
        val logs = _uiState.value.goalDraft.withLoadedPreset(picker.targetIndex, preset)
        closeGoalPresetPicker()
        onGoalDraftChange(logs)
    }

    fun onGoalPresetPickerDismiss() = closeGoalPresetPicker()

    private fun closeGoalPresetPicker() {
        goalPresetJob?.cancel()
        goalPresetJob = null
        _uiState.update { it.copy(goalPresetPicker = null) }
    }

    private fun updateGoalPresetPicker(transform: (StudyingGoalPresetPicker) -> StudyingGoalPresetPicker) =
        _uiState.update { it.copy(goalPresetPicker = it.goalPresetPicker?.let(transform)) }

    /**
     * 학습 시작 시각 기록 — 아직 값이 없을 때만 넣는다
     * 화면이 다시 그려질 때마다 호출되므로, 이어서 공부하는 세션이 백업에서 복원한 시작 시각을
     * 화면을 연 시각으로 덮어쓰지 않게 한다 (덮어쓰면 startedAt + 학습 시간이 미래가 되어 보안 규칙이 저장을 거부, #453)
     */
    fun onStartedAtChange(value : Long) = _uiState.update { if (it.startedAt == 0L) it.copy(startedAt = value) else it }

    /** 화면의 학습 목표를 세션에 반영하고 로컬에 저장한다 */
    private fun saveGoals() {
        val goals = _uiState.value.studyLog
        studySessionController.updateGoals(log = goals.map { it.log }, completed = goals.map { it.isCompleted })
    }

    /**
     * db에서 같은 분류로 공부중인 사용자 데이터 가져오기 — 유령(강제 종료로 남은 문서)은 유즈케이스가 뺀다 (#618)
     * 부를 때마다 새 수집을 시작하므로 init에서만 부른다 (#730)
     * 분류는 savedStateHandle의 화분 태그로 init 시점에 정해지고, 이어서 공부하기 복원(openSession)도 바꾸지 않는다
     * 목록과 전체 인원은 따로 모은다 — 인원 세기(서버 요청)가 늦거나 실패해도 목록 갱신은 막히지 않는다 (#893)
     */
    private fun observeStudyingUsers(){
        val category = _uiState.value.studyingCategory
        val users = observeStudyingUsersUseCase(category, ObserveStudyingUsersUseCase.MAX_DISPLAY_COUNT + 1)
            .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)
        viewModelScope.launch(Dispatchers.IO) {
            users.collect { snapshot ->
                // 화면 표시용 판단이라 세션 만료 알림을 보내지 않도록 현재 값을 직접 읽는다 (유저가 없으면 모두 남으로 봄)
                val myUid = userRepository.currentUser.value?.uid
                val hasOthers = snapshot.users.any { user -> user.uid != myUid }
                _uiState.update {
                    it.copy(
                        studyingUsers = snapshot.users,
                        hasOtherStudyingUsers = hasOthers,
                        isStudyingAlone = snapshot.isFromServer && !hasOthers
                    )
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            observeStudyingUserCountUseCase(category, users.map { it.users }).collect { count ->
                _uiState.update { it.copy(studyingUserCount = count) }
            }
        }
    }

    /** "더 보기" 창 열기 — 열 때마다 새로 불러온다 (#893) */
    fun onMoreStudyingUsersClick() {
        if (_uiState.value.isMoreStudyingUsersShown) return
        _uiState.update { it.copy(isMoreStudyingUsersShown = true) }
        loadMoreStudyingUsers()
    }

    /** "더 보기" 창에서 다시 시도 */
    fun onMoreStudyingUsersRetry() {
        if (!_uiState.value.isMoreStudyingUsersShown || _uiState.value.isMoreStudyingUsersLoading) return
        loadMoreStudyingUsers()
    }

    /** "더 보기" 창 닫기 — 불러오는 중이면 그만둔다 */
    fun onMoreStudyingUsersDismiss() {
        moreStudyingUsersJob?.cancel()
        moreStudyingUsersJob = null
        _uiState.update {
            it.copy(isMoreStudyingUsersShown = false, isMoreStudyingUsersLoading = false, moreStudyingUsers = emptyList(), moreStudyingUsersError = null)
        }
    }

    private fun loadMoreStudyingUsers() {
        moreStudyingUsersJob?.cancel()
        // 이전 목록·실패 문구는 로딩 시작과 같은 update로 비운다 (로딩 중에는 로딩 표시만)
        _uiState.update { it.copy(isMoreStudyingUsersLoading = true, moreStudyingUsers = emptyList(), moreStudyingUsersError = null) }
        moreStudyingUsersJob = viewModelScope.launch(Dispatchers.IO) {
            getStudyingUsersUseCase(_uiState.value.studyingCategory)
                .onSuccess { list ->
                    _uiState.update { it.copy(isMoreStudyingUsersLoading = false, moreStudyingUsers = list) }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isMoreStudyingUsersLoading = false, moreStudyingUsersError = error.message) }
                }
        }
    }

    /**
     * [DEBUG] 타이머에 1시간(3,600,000ms) 추가, 단 24시간을 넘기지 않는다 (#623) — 보상 테스트용, 디버그 빌드에서만 동작한다
     * 사용자용(릴리즈) 빌드에서는 버튼을 그리지 않고, 다른 곳에서 불러도 아무것도 바꾸지 않고 반환한다 (#590)
     * 시작 시각도 실제로 더한 만큼 앞당긴다. 타이머만 늘리면 startedAt + 학습 시간이 실제 시각보다 더한 만큼 늦어져
     * 보안 규칙이 "미래 종료"로 저장을 거부한다 (#453)
     */
    fun addDebugTime() {
        if (!BuildConfig.DEBUG) return
        studySessionController.addDebugTime(3_600_000L)
    }

    private fun startStopwatch() {
        // 저장할 수 없는 세션(#633)이면 시작하지 않고 applySession이 안내한다
        if (!studySessionController.start()) noticeIfTimeLimitReached()
    }

    /**
     * 시작한 지 오프라인 동기화 허용 기간(StudyLog.MAX_OFFLINE_SYNC_DAYS)이 지나 저장할 수 없는 세션이라 멈춤 — 안내하고 백업을 지운다 (#633)
     * 확인은 StudySessionController가 타이머 시작·재개와 공부 중 주기마다 한다
     * isFinished를 먼저 바꿔 재개와 목표 저장을 막은 뒤에 백업을 지운다
     */
    private fun onSessionTooOld() {
        closeGoalPresetPicker()
        _uiState.update {
            it.copy(
                isStudying = false,
                isFinished = true,
                goalCheckMode = null,
                isGoalInputDialogShown = false,
                isGoalDiscardConfirmShown = false,
                isTimeLimitNoticeShown = false
            )
        }
        viewModelScope.launch {
            // 다시 보내도 저장되지 않으므로 종료 시 거부(Rejected)와 같이 백업을 지워 복구 창이 반복되지 않게 함
            clearLocalBackup()
            _uiState.update { it.copy(error = StudySaveRejection.TOO_OLD.message) }
        }
    }

    /**
     * 최대 학습 시간(24시간)에 도달해 멈춘 세션이면 안내한다 — 안내했으면 true (#623)
     * 종료 확정(isFinished)과 달리 일반 일시정지처럼 두어, 이어서 목표를 고치고 종료하면 24시간으로 저장된다
     */
    private fun noticeIfTimeLimitReached(): Boolean {
        val session = studySessionController.activeSession ?: return false
        if (session.time < StudyLog.MAX_STUDYING_TIME_MS) return false
        _uiState.update { it.copy(isStudying = false, isTimeLimitNoticeShown = true) }
        return true
    }

    /** 24시간 도달 안내 닫기(확인·뒤로가기·바깥 터치) — 같은 내용을 화면에서 확인했으므로 도달 안내 알림도 지운다 (#623) */
    fun onTimeLimitNoticeDismiss() {
        _uiState.update { it.copy(isTimeLimitNoticeShown = false) }
        studySessionController.dismissTimeLimitNotification()
    }

    /** 공부중 상태 변경 t: studying f:!studying */
    fun onStudyingStatusChange(studying: Boolean = !_uiState.value.isStudying) {
        // 종료가 확정된 뒤(종료 저장 중, 저장할 수 없는 세션이라 멈춤)에는 목표 창 닫기 등으로 타이머가 다시 켜지지 않게 무시
        if (_uiState.value.isFinished) return
        if (studying) startStopwatch() else studySessionController.pause()
    }

    /**  학습 목표 설정 */
    fun setStudyLog(studyLog: List<String>) {
        if (studyLog.isEmpty()) return
        val current = _uiState.value.studyLog

        _uiState.update {
            it.copy(studyLog = studyLog
                .mapIndexed { index, string ->
                    val existing = current.getOrNull(index)
                    StudyLogUi(log = string, isCompleted = existing?.isCompleted ?: false)
                }
                .filter { studyLog -> studyLog.log.isNotBlank() }
            )
        }
        saveGoals()
    }

    fun onStartEditing(index: Int) {
        // 연타 등으로 이미 편집 다이얼로그가 열려 있으면 무시 — 두 번째 호출이 savedGoalCheckMode를 null로 덮어쓰는 것도 방지
        if (_uiState.value.isEditing) return
        // savedGoalCheckMode 저장 / 확인 다이얼로그 닫기보다 먼저 막아야 확인 다이얼로그가 그대로 유지됨
        if (index == -1 && blockIfStudyLogFull()) return
        savedGoalCheckMode = _uiState.value.goalCheckMode
        _uiState.update { state ->
            val newState = if (index == -1) {
                val newLog = state.studyLog + StudyLogUi()
                state.copy(studyLog = newLog, isEditing = true, logIndex = newLog.lastIndex)
            } else {
                state.copy(isEditing = true, logIndex = index)
            }
            newState.copy(
                isGoalInputDialogShown = true,
                goalCheckMode = null,
                goalDraft = newState.studyLog.map { it.log }
            )
        }
    }

    /** 학습 목표 설정 다이얼로그 표출 여부 제어*/
    fun onGoalInputDialogChange(value: Boolean) {
        closeGoalPresetPicker() // 불러오기 창은 입력 창 위에만 뜬다 (#895)
        if (!_uiState.value.isEditing) {
            if (value) {
                val wasStudying = _uiState.value.isStudying
                _uiState.update { it.copy(
                    isGoalInputDialogShown = true,
                    wasStudyingBeforeGoalInputDialog = wasStudying,
                    goalDraft = it.studyLog.map { log -> log.log }.ifEmpty { listOf("") }
                ) }
                onStudyingStatusChange(false)
            } else {
                val restore = _uiState.value.wasStudyingBeforeGoalInputDialog
                _uiState.update { it.copy(isGoalInputDialogShown = false, goalDraft = listOf("")) }
                // 완료·닫기 모두 입력이 끝났으므로 임시 글 삭제
                clearGoalDraft()
                onStudyingStatusChange(restore)
            }
        } else {
            if (value) {
                savedGoalCheckMode = _uiState.value.goalCheckMode
                _uiState.update { it.copy(
                    isGoalInputDialogShown = true,
                    goalCheckMode = null
                )}
            } else {
                _uiState.update { it.copy(
                    isGoalInputDialogShown = false,
                    goalCheckMode = savedGoalCheckMode,
                    goalDraft = listOf("")
                )}
                savedGoalCheckMode = null
                finishEditing()
                saveGoals()
            }
        }
    }

    /** 학습 목표 확인 다이얼로그 표출 모드 제어*/
    fun onChangeGoalCheckMode(mode: StudyingGoalCheckMode?) {
        // 종료 저장 중·저장 후 뒤로 가기 등으로 확인 창이 다시 열려 종료가 한 번 더 실행되지 않도록 무시
        // 닫기(null)도 막음 — 통과하면 종료 후 타이머가 재개되고 FINISHED 백업이 STUDYING으로 덮임
        if (_uiState.value.isFinished) return
        if (mode != null) {
            if (mode == StudyingGoalCheckMode.FINISH) {
                val wasStudying = _uiState.value.isStudying
                _uiState.update { it.copy(goalCheckMode = mode, wasStudyingBeforeGoalCheckDialog = wasStudying) }
                if (wasStudying) onStudyingStatusChange(false)
            } else {
                _uiState.update { it.copy(goalCheckMode = mode) }
            }
        } else {
            val previousMode = _uiState.value.goalCheckMode
            val restore = _uiState.value.wasStudyingBeforeGoalCheckDialog
            _uiState.update { it.copy(goalCheckMode = null) }
            if (previousMode == StudyingGoalCheckMode.FINISH && restore) {
                onStudyingStatusChange(true)
            }
        }
    }

    /** 편집 종료 — 방금 새로 추가한 목표를 저장하지 않고 닫았으면(빈 목표) 마지막 목표 제거 */
    private fun finishEditing() {
        _uiState.update { state ->
            val isUnsavedNewLog = state.logIndex == state.studyLog.lastIndex && state.studyLog.lastOrNull()?.log?.isBlank() == true
            state.copy(
                studyLog = if (isUnsavedNewLog) state.studyLog.dropLast(1) else state.studyLog,
                isEditing = false,
                logIndex = null
            )
        }
    }

    /**
     * 최대 개수 이상이면 새 목표 추가를 막고 안내 토스트 발송 — 막았으면 true 반환
     * (복구 등으로 이미 초과한 목록은 지우지 않고 추가만 막음)
     * 연타 시 토스트가 쌓이지 않도록 이전 안내가 떠 있는 동안(LENGTH_LONG)은 토스트만 생략하고 추가는 계속 막음
     */
    private fun blockIfStudyLogFull(): Boolean {
        if (_uiState.value.studyLog.size < MAX_STUDY_LOG_SIZE) return false
        val now = SystemClock.elapsedRealtime()
        val last = lastStudyLogLimitToastMs
        if (last == null || now - last >= STUDY_LOG_LIMIT_TOAST_INTERVAL_MS) {
            lastStudyLogLimitToastMs = now
            sendToast(STUDY_LOG_LIMIT_MESSAGE, Toast.LENGTH_LONG)
        }
        return true
    }

    /**
     * 목표 수정 함수
     * 완료 체크(log = null)는 바로 백업한다 — 주기 저장은 시간만 쓰기 때문 (#668)
     * 내용 수정(log != null)은 이어서 부르는 onGoalInputDialogChange(false)가 저장하므로 여기서는 저장하지 않는다
     */
    fun onStudyLogChanged(index: Int, completed: Boolean? = null, log: String? = null) {
        updateStudyLog(index, completed, log)
        if (log == null) saveGoals()
    }

    private fun updateStudyLog(index: Int, completed: Boolean?, log: String?) = _uiState.update {
        it.copy(
            // 공백만 입력한 목표도 빈 입력과 같이 삭제 — 완료 체크는 log = null로 호출되므로 삭제 대상 아님
            studyLog = if (log != null && log.isBlank()) {
                it.studyLog.filterIndexed { i, _ -> i != index }
            } else {
                it.studyLog.mapIndexed { i, item ->
                    if (i == index) {
                        item.copy(
                            isCompleted = completed ?: item.isCompleted,
                            log = log ?: item.log
                        )
                    } else {
                        item
                    }
                }
            }
        )
    }

    /** 학습 완전 종료 시 (= 다이얼로그에서도 기록 입력 후 종료 버튼 클릭했을 때)    */
    fun onIsStudyFinishChange() {
        // 종료 버튼 연타 시 학습 기록·학습 시간이 두 번 저장되지 않도록 한 번만 실행
        // isLoading은 저장이 끝나면 풀리므로(결과 화면 이동 전) 별도 플래그로 막음
        if (_uiState.value.isFinished) return
        saveGoals()
        _uiState.update { it.copy(isLoading = true, isFinished = true, goalCheckMode = null) }
        onFinishStudyingClick()
    }

    /** 학습 내역 저장 및 결과창으로 이동 */
    private fun onFinishStudyingClick() {
        val endedAt = System.currentTimeMillis()
        viewModelScope.launch {
            // 저장 요청 전에 종료 상태로 백업한다. 저장 요청이 대기열에 남아 있으면 홈 복구 창이 서버 반영을 확인한 뒤 처리한다
            val session = studySessionController.finish()
            if (session == null) {
                // 세션이 이미 정리됨 — 로그아웃·세션 만료면 안내와 화면 이동은 MainActivity가 한다
                // 유저가 있으면 겹쳐 뜬 다른 화면에서 끝낸 세션이다. 이 화면에 갇히지 않게 홈으로 보낸다 (#883)
                _uiState.update { it.copy(isLoading = false) }
                if (userRepository.currentUser.value != null) _eventChannel.send(StudyingEvent.NavigateToHome)
                return@launch
            }
            // 개별 학습 기록의 제목 — 날짜는 시작일 기준이라 자정을 넘겨도 시작 시각과 맞음 (#874, 복구 저장과 같은 기준)
            val timestamp = TimeFormatter.formatStudyPeriod(session.startedAt, endedAt)
            val resultTimestamp = TimeFormatter.formatStudyPeriod(session.startedAt, endedAt, withDayOfWeek = true)

            val state = _uiState.value
            var isSavePending = false
            var canShowResult = true
            finishStudyingUseCase(
                potId = potId,
                sessionId = sessionId,
                timestamp = timestamp,
                log = state.studyLog.map { it.log },
                completed = state.studyLog.map { it.isCompleted },
                time = session.time,
                startedAt = session.startedAt
            )
                .onSuccess { result ->
                    when (result) {
                        StudySaveResult.Saved, StudySaveResult.AlreadySaved -> clearLocalBackup()
                        // 실패가 아니다: 기기에는 이미 반영됐고 연결되면 자동 전송된다. 백업은 서버 반영 확인 전까지 유지
                        StudySaveResult.Pending -> {
                            isSavePending = true
                            sendToast(SAVE_PENDING_MESSAGE, Toast.LENGTH_LONG)
                        }
                        // 다시 보내도 저장되지 않으므로 백업을 지워 복구 창이 반복되지 않게 함
                        is StudySaveResult.Rejected -> {
                            canShowResult = false
                            clearLocalBackup()
                            _uiState.update { it.copy(error = result.reason.message) }
                        }
                    }
                }
                .onFailure { e ->
                    // 백업은 남겨 홈 복구 창에서 다시 저장할 수 있게 함 (같은 세션 ID라 중복 저장되지 않음)
                    canShowResult = false
                    when (e){
                        is AppError.UnknownUser -> ensureCurrentUserUseCase()
                        else -> _uiState.update { it.copy(error = e.message) }
                    }
                }

            _uiState.update { it.copy(isLoading = false) }

            if (canShowResult){
                _eventChannel.send(StudyingEvent.NavigateToStudyResult(
                    timestamp = resultTimestamp,
                    tag = state.tag,
                    potId = potId,
                    title = state.title,
                    log = state.studyLog.map { it.log },
                    completed = state.studyLog.map { it.isCompleted },
                    time = session.time,
                    level = state.level,
                    sessionId = sessionId,
                    isSavePending = isSavePending
                ))
            }

        }
    }

    private suspend fun clearLocalBackup(){
        repository.clearLocalSession()
            .onFailure { sendToast("자동 저장된 학습 기록이 지워지지 않았어요.") }
    }

    /** 학습 화면이 보임(ON_START) */
    fun onScreenStarted() = studySessionController.onScreenVisibilityChanged(visible = true)

    /** 학습 화면이 안 보이게 됨(ON_STOP) — 관리자가 "공부 중" 표시 삭제를 앞당기고(#667) 로컬에 저장한다(#668) */
    fun onScreenStopped() = studySessionController.onScreenVisibilityChanged(visible = false)

    /**
     * 에러 다이얼로그 확인 — 기다리지 않고 바로 홈으로 이동
     * "공부 중" 표시 삭제는 종료 시 이미 요청했지만, 연결이 끊긴 사이 실패했을 수 있어 다시 요청만 함
     * 로컬 백업은 저장 실패면 복구용으로 남아 있고, 다시 보내도 안 되는 거부면 이미 지워졌다
     */
    fun onErrorConfirmClicked(){
        studySessionController.closeAndDeleteStudyingUser()
        _uiState.update { it.copy(error = null) }
        viewModelScope.launch { _eventChannel.send(StudyingEvent.NavigateToHome) }
    }

    /**
     * 화면이 알림 상태를 확인한 결과 (#610) — 알림이 안 보여도 타이머·저장은 그대로 진행한다
     * - 첫 거절: 다음 진입 때 시스템이 다시 물으므로 짧게 이유만 알린다
     * - 요청 창으로 켤 수 없다고 판단(BLOCKED): 하루 1번만 설정 화면 안내 (같은 날 재진입·일시정지·복구 후에는 띄우지 않음)
     */
    fun onNotificationAccessChecked(access: NotificationAccess) {
        when (access) {
            NotificationAccess.ALLOWED -> Unit
            NotificationAccess.DENIED_CAN_ASK_AGAIN -> sendToast(NOTIFICATION_DENIED_MESSAGE, Toast.LENGTH_LONG)
            NotificationAccess.BLOCKED -> viewModelScope.launch {
                if (claimDailyNotificationGuideUseCase()) {
                    _uiState.update { it.copy(isNotificationGuideShown = true) }
                }
            }
        }
    }

    fun onNotificationGuideDismiss() {
        _uiState.update { it.copy(isNotificationGuideShown = false) }
    }

    /** 설정에서 돌아와도 다시 확인하지 않으므로, 허용하지 않고 돌아와도 안내가 바로 다시 뜨지 않는다 */
    fun onNotificationGuideSettingsClick() {
        _uiState.update { it.copy(isNotificationGuideShown = false) }
        viewModelScope.launch { _eventChannel.send(StudyingEvent.OpenNotificationSettings) }
    }

    private fun sendToast(message: String, duration: Int = Toast.LENGTH_SHORT) {
        viewModelScope.launch { _eventChannel.send(StudyingEvent.ShowToast(message, duration)) }
    }

    companion object {
        // 마지막 입력 후 임시 저장까지 기다리는 시간
        private const val GOAL_DRAFT_SAVE_DELAY_MS = 500L
        private const val SAVE_PENDING_MESSAGE = "네트워크에 연결되면 학습 기록이 자동으로 저장돼요."
        private const val NOTIFICATION_DENIED_MESSAGE = "알림을 허용하면 다른 앱을 쓰는 중에도 학습 시간을 볼 수 있어요."
    }

}
