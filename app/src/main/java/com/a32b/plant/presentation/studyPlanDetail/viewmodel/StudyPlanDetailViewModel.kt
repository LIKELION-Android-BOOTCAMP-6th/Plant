package com.a32b.plant.presentation.studyPlanDetail.viewmodel

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.NETWORK_SLOW_MESSAGE
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.usecase.pot.*
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studyLog.*
import com.a32b.plant.presentation.studying.session.StudySessionController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed class StudyPlanDetailEvent {
    data class ShowToast(val message: String) : StudyPlanDetailEvent()
}

/** 학습 기록 목록의 불러오기 상태 — "기록 없음"([LOADED] + 빈 목록)과 "불러오기 실패"를 구분한다 (#873) */
enum class StudyLogsLoadState { LOADING, LOADED, FAILED }

@HiltViewModel
class StudyPlanDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val getPotDetailUseCase: GetPotDetailUseCase,
    private val getStudyLogsUseCase: GetStudyLogsUseCase,
    private val updatePotNameUseCase: UpdatePotNameUseCase,
    private val deleteStudyLogUseCase: DeleteStudyLogUseCase,
    private val deleteEntirePotUseCase: DeleteEntirePotUseCase,
    private val completeStudyPlanUseCase: CompleteStudyPlanUseCase,
    private val restoreCompletedPotUseCase: RestoreCompletedPotUseCase,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase,
    private val studySessionController: StudySessionController
) : BaseViewModel() {
    // Navigation에서 넘겨준 potId (Routes.StudyPlanDetail). 단위 테스트에서도 만들 수 있게 toRoute 대신 이름으로 읽는다
    private val potId: String = savedStateHandle["potId"] ?: ""
    private var userId: String = ""

    private val _potDetail = MutableStateFlow<Pot?>(null)
    val potDetail = _potDetail.asStateFlow()

    private val _studyLogs = MutableStateFlow<List<StudyLog>>(emptyList())
    val studyLogs = _studyLogs.asStateFlow()

    private val _studyLogsLoadState = MutableStateFlow(StudyLogsLoadState.LOADING)
    val studyLogsLoadState = _studyLogsLoadState.asStateFlow()

    // 이름 수정 다이얼로그 출력 여부
    private val _isEditDialogShown = MutableStateFlow(false)
    val isEditDialogShown = _isEditDialogShown.asStateFlow()

    // 이름 저장 중 여부 — 저장 중에는 다시 보내지 않고 다이얼로그에 로딩 표시 (#563)
    private val _isRenaming = MutableStateFlow(false)
    val isRenaming = _isRenaming.asStateFlow()

    private val _event = Channel<StudyPlanDetailEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    private val _isDeleteDialogShown = MutableStateFlow(false)
    val isDeleteDialogShown = _isDeleteDialogShown.asStateFlow()
    private var pendingDeleteLogID: String = ""

    private val _isPotDeleteDialogShown = MutableStateFlow(false)
    val isPotDeleteDialogShown = _isPotDeleteDialogShown.asStateFlow()

    private val _selectedStudyLog = MutableStateFlow<StudyLog?>(null)
    val selectedStudyLog = _selectedStudyLog.asStateFlow()

    private val _isCompleteDialogShown = MutableStateFlow(false)
    val isCompleteDialogShown = _isCompleteDialogShown.asStateFlow()

    // 완료한 화분 다시 키우기 확인 다이얼로그 (#887)
    private val _isRestoreDialogShown = MutableStateFlow(false)
    val isRestoreDialogShown = _isRestoreDialogShown.asStateFlow()

    // 기록 삭제·화분 삭제·완료·다시 키우기 중 여부 — 진행 중에는 다시 보내지 않고, 다이얼로그를 닫지 않으며 로딩 표시 (#455)
    private val _isWriting = MutableStateFlow(false)
    val isWriting = _isWriting.asStateFlow()

    init {
        checkUseAndLoadData()
    }

    private fun checkUseAndLoadData(){
        viewModelScope.launch {
            ensureCurrentUserUseCase { user ->
                userId = user.uid
                if(userId.isNotEmpty() && potId.isNotEmpty()){
                    // 화분 상세 + 학습 기록 첫 결과가 모두 도착할 때까지 LoadableScreen 유지
                    val studyLogsFirstLoaded = CompletableDeferred<Unit>()
                    val potDetailJob = loadPotDetail()
                    loadStudyLogs(studyLogsFirstLoaded)
                    potDetailJob?.join()
                    studyLogsFirstLoaded.await()
                }
            }
            loaded() // BaseViewModel: 성공/실패 모두 최초 시도 후 LoadableScreen 해제
        }
    }
    private fun loadPotDetail(): Job? {
        if (userId.isEmpty() || potId.isEmpty()){
            Log.e("StudyPlanDetailVM", "ERROR: userId or potId is empty!")
            return null
        }
        return viewModelScope.launch {
            safeRunCatching {
                getPotDetailUseCase(userId,potId)
            }.onSuccess { pot ->
                _potDetail.value = pot
            }.onFailure { error ->
                Log.e("StudyPlanDetailVM", "Failed to load pot detail: ${error.message}", error)
            }
        }
    }

    /** [firstLoaded]: 첫 결과(성공/실패) 수신 또는 방출 없이 종료 시 complete — 초기 로딩 해제 대기용 */
    private fun loadStudyLogs(firstLoaded: CompletableDeferred<Unit>? = null) {
        if (userId.isEmpty() || potId.isEmpty()) {
            firstLoaded?.complete(Unit)
            return
        }
        _studyLogsLoadState.value = StudyLogsLoadState.LOADING
        viewModelScope.launch {
            safeRunCatching {
                getStudyLogsUseCase(userId, potId)
            }.onSuccess { flow ->
                // flow를 collect하여 실제 List<StudyLog>를 대입
                flow.collect { result ->
                    result.onSuccess { logs ->
                        _studyLogs.value = logs
                        _studyLogsLoadState.value = StudyLogsLoadState.LOADED
                    } // 실패 로그는 Repository에서 남긴다. 화면 표시는 아래에서 구독이 끝난 뒤 정한다
                    firstLoaded?.complete(Unit)
                }
            }.onFailure { error ->
                Log.e("StudyPlanDetailVM", "Failed to collect study logs flow: ${error.message}")
            }
            // 목록을 받지 못하고 끝났으면 실패로 표시한다. 받은 뒤 끊겼으면 받은 목록을 그대로 둔다 (#873)
            if (_studyLogsLoadState.value == StudyLogsLoadState.LOADING) {
                _studyLogsLoadState.value = StudyLogsLoadState.FAILED
            }
            // 방출 없이 Flow가 끝나거나 실패한 경우에도 대기 해제
            firstLoaded?.complete(Unit)
        }
    }

    /** 학습 기록 실패 안내의 "다시 시도" (#873). 실패는 이전 구독이 끝난 뒤에만 표시되므로 구독이 겹치지 않는다 */
    fun retryStudyLogs() {
        if (_studyLogsLoadState.value == StudyLogsLoadState.FAILED) loadStudyLogs()
    }

    fun setEditDialogShown(show: Boolean){
        // 저장 중에는 닫지 않는다 (결과에 따라 닫거나 유지)
        if (!show && _isRenaming.value) return
        _isEditDialogShown.value = show
    }

    fun updatePotName(newName: String){
        val pot = _potDetail.value ?: return
        if (potId.isEmpty() || _isRenaming.value) return
        _isRenaming.value = true

        viewModelScope.launch {
            try {
                updatePotNameUseCase(potId, pot.name, newName)
                    .onSuccess { result ->
                        // 오프라인(Pending)이어도 기기 캐시에는 이미 반영됐으므로 다시 불러오면 새 이름이 보인다
                        loadPotDetail()
                        _isRenaming.value = false
                        setEditDialogShown(false)
                        _event.send(StudyPlanDetailEvent.ShowToast(result.noticeOrNull() ?: POT_NAME_SAVED_MESSAGE))
                    }
                    .onFailure { error ->
                        // 세션 만료는 UseCase에서 처리(세션 만료 안내)하므로 토스트를 띄우지 않는다
                        if (error !is AppError.UnknownUser) {
                            _event.send(StudyPlanDetailEvent.ShowToast(error.message))
                        }
                    }
            } finally {
                _isRenaming.value = false
            }
        }
    }

    fun showDeleteDialog(logId: String){
        pendingDeleteLogID = logId
        _isDeleteDialogShown.value = true
    }

    fun dismissDeleteDialog() {
        // 삭제 중에는 닫지 않는다 (결과에 따라 닫거나 유지)
        if (_isWriting.value) return
        _isDeleteDialogShown.value = false
        pendingDeleteLogID = ""
    }

    // 차감할 학습 시간은 화면 값이 아니라 저장된 기록에서 읽는다 (Repository, #455)
    fun confirmDelete() {
        val logId = pendingDeleteLogID
        if (logId.isEmpty() || potId.isEmpty()) return

        runWrite(
            write = { deleteStudyLogUseCase(potId, logId) },
            onSaved = { result ->
                // 오프라인(Pending)이어도 기기 캐시에는 이미 반영됐으므로 다시 불러오면 줄어든 시간이 보인다
                dismissDeleteDialog()
                loadPotDetail()
                _event.send(StudyPlanDetailEvent.ShowToast(result.noticeOrNull() ?: STUDY_LOG_DELETED_MESSAGE))
            }
        )
    }

    fun setPotDeleteDialogShown(show: Boolean){
        // 삭제 중에는 닫지 않는다 (결과에 따라 닫거나 유지)
        if (!show && _isWriting.value) return
        if (show && blockIfStudying()) return
        _isPotDeleteDialogShown.value = show
    }

    /**
     * 공부 중인 화분이면 완료·삭제를 막고 안내한다 — 막았으면 true (#883)
     * 완료·삭제한 화분에는 학습 기록을 저장할 수 없어, 그대로 두면 공부한 시간을 잃는다
     * 확인 창을 연 사이 알림에서 재개할 수 있으므로 창을 열 때와 확정할 때 모두 확인한다
     */
    private fun blockIfStudying(): Boolean {
        if (!studySessionController.isOngoingPot(potId)) return false
        viewModelScope.launch { _event.send(StudyPlanDetailEvent.ShowToast(STUDYING_POT_MESSAGE)) }
        return true
    }

    /**
     * 끝내지 않은 학습이 로컬 백업에만 남은 화분이면 [write]를 보내지 않고 안내한다 (#883). 이유는 [blockIfStudying]과 같다
     * 백업을 읽는 동안의 연타도 막히도록 [runWrite] 안에서 부른다
     */
    private suspend fun writeUnlessUnfinished(write: suspend () -> Result<SaveResult>): Result<SaveResult> =
        if (studySessionController.hasUnfinishedSession(potId)) Result.Failure(AppError.Custom(UNFINISHED_STUDY_MESSAGE)) else write()

    /**
     * 화분 삭제. 차감할 학습 시간은 화면 값이 아니라 저장된 화분에서 읽는다 (Repository, #455).
     * [onDeleted]: 화면을 닫기 전에 보여줄 안내(오프라인이면 [NETWORK_SLOW_MESSAGE], 아니면 [POT_DELETED_MESSAGE]).
     * 화면을 닫으면 이벤트를 받을 수 없으므로 이벤트 대신 콜백으로 넘긴다
     */
    fun confirmDeleteEntirePot(onDeleted: (message: String) -> Unit){
        if (potId.isEmpty()) return
        if (blockIfStudying()) return setPotDeleteDialogShown(false)

        runWrite(
            write = { writeUnlessUnfinished { deleteEntirePotUseCase(potId) } },
            onSaved = { result ->
                setPotDeleteDialogShown(false)
                onDeleted(result.noticeOrNull() ?: POT_DELETED_MESSAGE)
            }
        )
    }

    fun onStudyLogClicked(log: StudyLog){
        _selectedStudyLog.value = log
    }

    fun onDismissLogDialog() {
        _selectedStudyLog.value = null
    }

    fun setCompleteDialogShown(show: Boolean){
        // 완료 처리 중에는 닫지 않는다 (결과에 따라 닫거나 유지)
        if (!show && _isWriting.value) return
        if (show && blockIfStudying()) return
        _isCompleteDialogShown.value = show
    }

    /**
     * 화분 완료 (#455). 이미 완료된 화분이면 다시 보내지 않고 성공 처리된다 (UseCase·Repository).
     * [onCompleted]: [confirmDeleteEntirePot]과 같은 이유로 안내를 콜백으로 넘긴다 (오프라인이면 [NETWORK_SLOW_MESSAGE], 아니면 null)
     */
    fun completeStudyPlan(onCompleted: (notice: String?) -> Unit){
        if (potId.isEmpty()) return
        if (blockIfStudying()) return setCompleteDialogShown(false)

        runWrite(
            write = { writeUnlessUnfinished { completeStudyPlanUseCase(potId) } },
            onSaved = { result ->
                setCompleteDialogShown(false)
                onCompleted(result.noticeOrNull())
            }
        )
    }

    fun setRestoreDialogShown(show: Boolean){
        // 다시 키우기 처리 중에는 닫지 않는다 (결과에 따라 닫거나 유지)
        if (!show && _isWriting.value) return
        _isRestoreDialogShown.value = show
    }

    /**
     * 완료한 화분 다시 키우기 (#887). 이미 완료가 아닌 화분이면 다시 보내지 않고 성공 처리된다 (UseCase·Repository).
     * [onRestored]: 성공하면 완료처럼 목록으로 돌아가므로, [completeStudyPlan]과 같은 이유로 안내를 콜백으로 넘긴다
     */
    fun restoreCompletedPot(onRestored: (notice: String?) -> Unit){
        if (potId.isEmpty()) return

        runWrite(
            write = { restoreCompletedPotUseCase(potId) },
            onSaved = { result ->
                setRestoreDialogShown(false)
                onRestored(result.noticeOrNull())
            }
        )
    }

    /**
     * 기록 삭제·화분 삭제·완료·다시 키우기 공통 처리 (#455, #887).
     * - 진행 중이면 다시 보내지 않고, 다이얼로그를 닫지 않으며 다이얼로그에 로딩을 표시한다 ([isWriting])
     *   (오프라인이면 서버 응답을 최대 5초 기다리므로 그동안 닫히면 다른 다이얼로그가 대신 닫히거나 화면이 갑자기 닫힘)
     * - 성공(오프라인 Pending 포함)이면 [onSaved]
     * - 실패면 안내 토스트만 띄우고 다이얼로그는 그대로 둔다 (다시 시도할 수 있게)
     *   세션 만료는 UseCase에서 처리(세션 만료 안내)하므로 토스트를 띄우지 않는다
     */
    private fun runWrite(
        write: suspend () -> Result<SaveResult>,
        onSaved: suspend (SaveResult) -> Unit
    ) {
        if (_isWriting.value) return
        _isWriting.value = true
        viewModelScope.launch {
            try {
                val result = write()
                // onSaved의 다이얼로그 닫기가 진행 중이라는 이유로 무시되지 않도록 먼저 해제
                _isWriting.value = false
                result
                    .onSuccess { saved -> onSaved(saved) }
                    .onFailure { error ->
                        if (error !is AppError.UnknownUser) {
                            _event.send(StudyPlanDetailEvent.ShowToast(error.message))
                        }
                    }
            } finally {
                // 화면을 나가 작업이 취소된 경우에도 해제
                _isWriting.value = false
            }
        }
    }

    private fun SaveResult.noticeOrNull(): String? =
        if (this == SaveResult.Pending) NETWORK_SLOW_MESSAGE else null

    private companion object {
        const val POT_NAME_SAVED_MESSAGE = "화분 이름을 저장했어요."
        const val STUDY_LOG_DELETED_MESSAGE = "학습 기록을 삭제했어요."
        const val POT_DELETED_MESSAGE = "화분을 삭제했어요."
        const val STUDYING_POT_MESSAGE = "공부 중인 화분이에요. 학습을 종료한 뒤 다시 시도해 주세요."
        const val UNFINISHED_STUDY_MESSAGE = "저장하지 않은 학습 기록이 있는 화분이에요. 홈에서 먼저 처리해 주세요."
    }
}
