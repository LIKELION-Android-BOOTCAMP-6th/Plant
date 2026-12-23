package com.a32b.plant.presentation.community.viewmodel

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.domain.community.PostUpdate
import com.a32b.plant.domain.community.PostUpdateNotifier
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.usecase.community.CreatePostUseCase
import com.a32b.plant.domain.service.PostCooldownManager
import com.a32b.plant.domain.type.PotSortType
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studyLog.GetSelectedStudyLogUseCase
import com.a32b.plant.domain.usecase.studyLog.GetStudyLogsUseCase
import com.a32b.plant.domain.util.PostProfanityRule
import com.a32b.plant.domain.util.sortedByType
import com.a32b.plant.presentation.community.CommunityConstants
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

import javax.inject.Inject

data class CommunityPostUiState(
    val postId: String? = null,
    val title: String = "",
    val content: String? = null,
    val extraContent: String? = null,
    val selected: Tag? = null,
    // 불러온 공부 기록과 그 화분 (#894). 수정 화면에서는 potId 없이 글에 저장된 기록만 있다
    val potId: String? = null,
    val studyLogs: List<StudyLog>? = null,
    // 기록을 불러올 때 화분 이름으로 자동으로 채운 제목. 제목이 이 값 그대로면 다른 화분을 불러올 때 새 이름으로 바꾼다
    val autoTitle: String? = null,
    // 기록을 불러와 제목을 채운 횟수 — 제목 입력란은 처음 값만 읽으므로 화면이 이 값으로 입력란을 다시 만든다
    val titleRevision: Int = 0,
    val isEditMode: Boolean = false,
    // 공부 기록 불러오기 시트. null이면 닫힘
    val picker: StudyLogPicker? = null,
    val isDismissDialogShow: Boolean = false,
    val isShared: Boolean = false,
    // 고를 수 있는 태그: 대분류 10개 (#893). Firestore Tags를 읽지 않는다
    val tags: List<Tag> = TagCategory.ALL,
    val isTagSheetShown: Boolean = false,
    val isSubmitting: Boolean = false
)
sealed class CommunityPostEvent{
    data class NavigateToDetail(val postId: String) : CommunityPostEvent()
    data class ShowToast(val message: String) : CommunityPostEvent()
    object NavigateBack : CommunityPostEvent()
}

internal const val NO_STUDY_LOG_SELECTED_MESSAGE = "공유할 기록을 선택해주세요."
internal const val STUDY_LOG_RESTORE_FAILED_MESSAGE = "불러온 기록 중 찾을 수 없는 기록이 있어요."

@HiltViewModel
class CommunityPostViewModel @Inject constructor(
    private val repository: CommunityRepository,
    private val createPostUseCase: CreatePostUseCase,
    private val postCooldownManager: PostCooldownManager,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase,
    private val getPotListUseCase: GetPotListUseCase,
    private val getStudyLogsUseCase: GetStudyLogsUseCase,
    private val getSelectedStudyLogUseCase: GetSelectedStudyLogUseCase,
    private val postUpdateNotifier: PostUpdateNotifier,
    private val networkMonitor: NetworkMonitor,
    private val savedStateHandle: SavedStateHandle,
) : BaseViewModel() {

    // Routes.CommunityPost 인자
    private var postId: String? = savedStateHandle["postId"]
    private val initialPotId: String? = savedStateHandle["potId"]

    private val _uiState = MutableStateFlow(initialUiState())
    val uiState = _uiState.asStateFlow()

    private val _eventChannel = Channel<CommunityPostEvent>(Channel.BUFFERED)
    val event = _eventChannel.receiveAsFlow()

    // 커뮤니티 쓰기는 온라인 전용 (#641). 오프라인이면 등록·수정 버튼을 비활성처럼 표시한다
    val isOnline: StateFlow<Boolean> = networkMonitor.observeIsOnline()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), networkMonitor.isOnline())

    private var pickerPotsJob: Job? = null
    private var pickerLogsJob: Job? = null

    init {
        val savedLogIds = savedStateHandle.get<ArrayList<String>>(KEY_LOG_IDS)
        val savedPotId = savedStateHandle.get<String>(KEY_POT_ID)
        when {
            // 수정 모드: 기존 게시글 로드 후 getPost()에서 loaded()
            postId != null -> getPost(postId!!)
            // 프로세스 복원: 불러왔던 기록을 다시 읽은 뒤 loaded()
            savedLogIds != null && savedPotId != null -> restoreStudyLogs(savedPotId, savedLogIds)
            else -> {
                loaded()
                // 화분 상세에서 왔으면 그 화분의 기록 선택부터. 이미 닫은 적이 있으면(프로세스 복원) 다시 열지 않는다
                if (initialPotId != null && savedStateHandle.get<Boolean>(KEY_PICKER_CLOSED) != true) {
                    openPicker(initialPotId)
                }
            }
        }
    }

    private fun initialUiState(): CommunityPostUiState {
        val state = CommunityPostUiState(isEditMode = postId != null).withDraft()
        // 새 글이면 태그 시트를 펼쳐 둔다
        return state.copy(isTagSheetShown = postId == null && state.selected == null)
    }

    fun onIsTagSheetShownChange() {
        if (!_uiState.value.isShared) {
            _uiState.update { it.copy(isTagSheetShown = !_uiState.value.isTagSheetShown) }
        }
    }

    // ✅ 기존 글을 불러오는 함수
    private fun getPost(postId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            // 수정할 대상을 못 불러오면 빈 폼으로 기존 글을 덮어쓸 수 있으므로 이전 화면으로 복귀
            // 토스트가 화면 이탈 전에 처리되도록 sendToast(launch) 대신 순서대로 직접 send
            // 성공 시에만 loaded() — 이탈 경로는 로딩 화면 유지(이탈 애니메이션 중 빈 폼 노출 방지)
            repository.getPostDetail(postId)
                .onSuccess { post ->
                    if (post == null) {
                        _eventChannel.send(CommunityPostEvent.ShowToast("삭제된 게시글이에요."))
                        _eventChannel.send(CommunityPostEvent.NavigateBack)
                        return@onSuccess
                    }
                    // 상세 화면을 연 뒤에 숨겨진 글 — 서버가 내용을 비워 빈 폼이 열리고 저장도 규칙이 거부한다 (#635)
                    if (post.isBlind) {
                        _eventChannel.send(CommunityPostEvent.ShowToast("숨김 처리된 게시글은 수정할 수 없어요"))
                        _eventChannel.send(CommunityPostEvent.NavigateBack)
                        return@onSuccess
                    }
                    if (post.isShared?:false){
                        _uiState.update { it.copy(isShared = true, postId = post.postId, title = post.title, studyLogs = post.studyLogs, selected = TagCategory.of(post.tag.id), extraContent = post.content).withDraft() }
                    }
                    else{
                        // 대분류가 아닌 태그(이전되지 않은 예전 글)는 "기타"로 선택해 둔다. 수정을 저장하면 글 태그도 "기타"가 된다 (#893)
                        _uiState.update { it.copy( postId = post.postId,title = post.title, content = post.content, selected = TagCategory.of(post.tag.id)).withDraft() }
                    }
                    loaded() // BaseViewModel: 기존 글 로드 후 LoadableScreen 해제
                }
                .onFailure { e ->
                    // 실패 로그는 Repository에서 이미 기록
                    _eventChannel.send(CommunityPostEvent.ShowToast(e.message))
                    _eventChannel.send(CommunityPostEvent.NavigateBack)
                }
        }
    }

    /** 불러왔던 기록을 다시 읽는다. 찾지 못한 기록(삭제·조회 실패)은 빼고, 하나도 남지 않으면 일반 글로 돌린다 */
    private fun restoreStudyLogs(potId: String, logIds: List<String>) {
        viewModelScope.launch {
            val user = ensureCurrentUserUseCase().getOrNull()
            if (user != null) { // 세션 만료는 UseCase 내부에서 이미 알림
                val logs = logIds.mapNotNull { id -> getSelectedStudyLogUseCase(user.uid, potId, id) }
                _uiState.update { it.copy(isShared = true, potId = potId, studyLogs = logs) }
                if (logs.isEmpty()) detachStudyLogs()
                if (logs.size < logIds.size) sendToast(STUDY_LOG_RESTORE_FAILED_MESSAGE)
            }
            loaded() // 모든 경로에서 호출 — 빠지면 무한 로딩
        }
    }

    fun onTitleChange(title: String) = updateDraft { it.copy(title = title) }
    fun onContentChange(content: String) = updateDraft { it.copy(content = content) }
    fun onExtraContentChange(content: String) = updateDraft { it.copy(extraContent = content) }

    fun onSelectedTagChange(tag:Tag) {
        if (!_uiState.value.isShared) {
            updateDraft { it.copy(selected = tag, isTagSheetShown = false) }
        }
    }
    fun onIsDismissDialogShowChange() = _uiState.update { it.copy(isDismissDialogShow = !it.isDismissDialogShow) }

    // ---- 공부 기록 불러오기 (#894) ----

    fun onPickerOpen() = openPicker(potId = null)

    /** [potId]를 넣으면 화분 목록을 받는 대로 그 화분의 기록 선택 단계로 넘어간다 (목록에 없으면 화분 선택부터) */
    private fun openPicker(potId: String?) {
        val state = _uiState.value
        if (state.isEditMode || state.isSubmitting || state.picker != null) return
        _uiState.update { it.copy(picker = StudyLogPicker()) }
        pickerPotsJob = viewModelScope.launch {
            val user = ensureCurrentUserUseCase().getOrNull()
            if (user == null) { // 세션 만료는 UseCase 내부에서 이미 알림
                closePicker()
                return@launch
            }
            var requestedPotId = potId
            getPotListUseCase(user.uid).collect { result ->
                val pots = result.getOrNull() ?: return@collect // 실패는 아래 isPotsFailed로 안내
                // 최근에 만든 순, 공부 중인 화분 먼저 (sortedBy는 같은 값끼리 순서를 유지)
                updatePicker { it.copy(pots = pots.sortedByType(PotSortType.DEFAULT).sortedBy(Pot::isCompleted)) }
                val requested = pots.find { it.id == requestedPotId }
                requestedPotId = null
                if (requested != null) onPickerPotSelect(requested)
            }
            // 구독이 목록 없이 끝나면(조회 실패) 로딩 대신 실패 안내
            updatePicker { it.copy(isPotsFailed = it.pots == null) }
        }
    }

    fun onPickerPotSelect(pot: Pot) {
        pickerLogsJob?.cancel()
        updatePicker { it.copy(pot = pot, logs = null, logsErrorMessage = null, selectedLogIds = emptySet()) }
        pickerLogsJob = viewModelScope.launch {
            val user = ensureCurrentUserUseCase().getOrNull()
            if (user == null) {
                closePicker()
                return@launch
            }
            getStudyLogsUseCase(user.uid, pot.id).collect { result ->
                result
                    .onSuccess { logs ->
                        // 고르는 사이 지워진 기록은 선택에서도 뺀다
                        val ids = logs.map { it.id }.toSet()
                        updatePicker { it.copy(logs = logs, selectedLogIds = it.selectedLogIds intersect ids) }
                    }
                    .onFailure { e -> updatePicker { it.copy(logsErrorMessage = e.message) } }
            }
        }
    }

    fun onPickerBackToPots() {
        pickerLogsJob?.cancel()
        updatePicker { it.copy(pot = null, logs = null, logsErrorMessage = null, selectedLogIds = emptySet()) }
    }

    fun onPickerLogToggle(logId: String) = updatePicker {
        it.copy(selectedLogIds = if (logId in it.selectedLogIds) it.selectedLogIds - logId else it.selectedLogIds + logId)
    }

    fun onPickerSelectAllChange(selected: Boolean) = updatePicker {
        it.copy(selectedLogIds = if (selected) it.logs.orEmpty().map(StudyLog::id).toSet() else emptySet())
    }

    /** 시트만 닫는다. 글쓰기 화면은 열기 전 상태 그대로 */
    fun onPickerDismiss() = closePicker()

    fun onPickerConfirm() {
        val picker = _uiState.value.picker ?: return
        val pot = picker.pot ?: return
        val logs = picker.logs.orEmpty().filter { it.id in picker.selectedLogIds }
        if (logs.isEmpty()) {
            sendToast(NO_STUDY_LOG_SELECTED_MESSAGE)
            return
        }
        closePicker()
        attachStudyLogs(pot, logs)
    }

    /**
     * 공유 모드로 바꾼다. 이미 공유 모드면 기록과 태그를 새로 고른 것으로 바꾸고 추가 내용은 그대로 둔다
     * - 태그: 화분의 태그로 바꾸고 잠근다. 대분류가 아닌 태그(이전되지 않은 예전 태그 등)면 "기타"로 (#893)
     * - 제목: 비어 있거나 전에 자동으로 채운 그대로면 화분 이름으로
     * - 본문: 추가 내용으로 옮긴다
     */
    private fun attachStudyLogs(pot: Pot, logs: List<StudyLog>) = updateDraft {
        val fillsTitle = it.title.isBlank() || it.title == it.autoTitle
        it.copy(
            isShared = true,
            potId = pot.id,
            studyLogs = logs,
            selected = TagCategory.of(pot.tagId),
            isTagSheetShown = false,
            title = if (fillsTitle) pot.name else it.title,
            autoTitle = if (fillsTitle) pot.name else null,
            titleRevision = if (fillsTitle) it.titleRevision + 1 else it.titleRevision,
            extraContent = if (it.isShared) it.extraContent else it.content?.ifBlank { null },
            content = null
        )
    }

    /** 불러오기 취소 — 일반 글로 돌아간다. 태그는 잠금만 풀고 제목과 함께 그대로 둔다 */
    fun onStudyLogsRemove() {
        val state = _uiState.value
        if (state.isEditMode || state.isSubmitting || !state.isShared) return
        detachStudyLogs()
    }

    private fun detachStudyLogs() = updateDraft {
        it.copy(isShared = false, potId = null, studyLogs = null, content = it.extraContent, extraContent = null)
    }

    private fun updatePicker(transform: (StudyLogPicker) -> StudyLogPicker) =
        _uiState.update { it.copy(picker = it.picker?.let(transform)) }

    private fun closePicker() {
        savedStateHandle[KEY_PICKER_CLOSED] = true
        _uiState.update { it.copy(picker = null) }
        pickerLogsJob?.cancel()
        pickerPotsJob?.cancel()
    }

    // ---- 작성 중인 내용 보관 ----

    /**
     * 작성 중인 내용을 바꾸고 SavedStateHandle에도 둔다 — 시스템이 백그라운드에서 앱 프로세스를 정리한 뒤 돌아와도 남는다
     * 기록은 크기를 알 수 없어 id만 저장하고 [restoreStudyLogs]에서 다시 읽는다
     */
    private fun updateDraft(transform: (CommunityPostUiState) -> CommunityPostUiState) {
        _uiState.update(transform)
        val state = _uiState.value
        savedStateHandle[KEY_HAS_DRAFT] = true
        savedStateHandle[KEY_TITLE] = state.title
        savedStateHandle[KEY_AUTO_TITLE] = state.autoTitle
        savedStateHandle[KEY_CONTENT] = state.content
        savedStateHandle[KEY_EXTRA_CONTENT] = state.extraContent
        savedStateHandle[KEY_TAG_ID] = state.selected?.id
        savedStateHandle[KEY_POT_ID] = state.potId
        // 수정 화면의 기록은 글에서 다시 읽으므로 저장하지 않는다
        savedStateHandle[KEY_LOG_IDS] =
            if (state.isEditMode) null else state.studyLogs?.mapTo(ArrayList()) { it.id }
    }

    /** 저장해 둔 작성 내용이 있으면 덮어쓴다 (수정 화면은 기존 글을 읽은 뒤에 한 번 더 부른다) */
    private fun CommunityPostUiState.withDraft(): CommunityPostUiState {
        if (savedStateHandle.get<Boolean>(KEY_HAS_DRAFT) != true) return this
        return copy(
            title = savedStateHandle[KEY_TITLE] ?: title,
            autoTitle = savedStateHandle[KEY_AUTO_TITLE],
            content = savedStateHandle[KEY_CONTENT],
            extraContent = savedStateHandle[KEY_EXTRA_CONTENT],
            selected = savedStateHandle.get<String>(KEY_TAG_ID)?.let(TagCategory::of) ?: selected
        )
    }

    fun savePost() {
        if (_uiState.value.isSubmitting) return
        // 오프라인이면 쓰기를 보내지 않는다 — 대기열에 남은 쓰기는 화면을 나가도 연결되면 반영돼 사용자가 결과를 알 수 없음 (#641)
        if (!networkMonitor.isOnline()) {
            sendToast(CommunityConstants.OFFLINE_WRITE_MESSAGE)
            return
        }
        profanityMessage(_uiState.value)?.let { message ->
            sendToast(message)
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }

            val isShared = _uiState.value.isShared
            val selectedTag = _uiState.value.selected ?: run {
                _uiState.update { it.copy(isSubmitting = false) }
                return@launch
            }

            if (postId != null) {
                repository.updatePost(
                    isShared = isShared,
                    postId = postId!!,
                    title = _uiState.value.title,
                    content = if (isShared) _uiState.value.extraContent else _uiState.value.content,
                    tag = if (isShared) null else selectedTag
                ).onSuccess { saveResult ->
                    // 목록 화면 복귀 시 서버 재조회 없이 변경된 제목/내용/태그가 즉시 반영되도록 알림
                    // Pending이어도 기기에는 이미 반영됐고 연결되면 전송되므로 똑같이 알린다
                    postUpdateNotifier.notifyPostUpdated(
                        PostUpdate(
                            postId = postId!!,
                            title = _uiState.value.title,
                            content = if (isShared) _uiState.value.extraContent else _uiState.value.content,
                            tag = if (isShared) null else selectedTag,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    // Pending이어도 상세 화면으로 이동한다 (#641). 화면에 남겨 두면 뒤로가기 시 "작성된 게시글은 저장되지 않아요"
                    // 다이얼로그가 뜨고, 이전 상세 화면은 수정 전 제목을 보여 줘 수정이 사라진 것처럼 보인다.
                    // 새로 여는 상세 화면은 기기에 반영된 수정 내용을 읽는다
                    val message = if (saveResult == SaveResult.Saved) "수정되었어요!" else CommunityConstants.WRITE_PENDING_MESSAGE
                    _eventChannel.send(CommunityPostEvent.ShowToast(message))
                    _eventChannel.send(CommunityPostEvent.NavigateToDetail(postId!!))
                }.onFailure { e ->
                    Log.e("CommunityPostVM", "게시글 수정 실패: ${e.message}")
                    _eventChannel.send(CommunityPostEvent.ShowToast("수정에 실패했어요."))
                }
            } else {
                // 쿨다운은 글을 등록한 계정 기준이므로 요청 시점의 uid로 확인/기록
                // (이번 등록 동작 안에서만 쓰는 지역변수라 유저 정보 캐싱에 해당하지 않음)
                val uid = when (val result = ensureCurrentUserUseCase()) {
                    is Result.Success -> result.data.uid
                    is Result.Failure -> {
                        _uiState.update { it.copy(isSubmitting = false) }
                        return@launch // 세션 만료는 UseCase 내부에서 이미 알림
                    }
                }

                if (!postCooldownManager.canPost(uid)) {
                    val remaining = postCooldownManager.getRemainingSeconds(uid)
                    sendToast("게시글 작성은 ${remaining}초 후에 가능해요")
                    _uiState.update { it.copy(isSubmitting = false) }
                    return@launch
                }

                createPostUseCase(
                    isShared = isShared,
                    title = _uiState.value.title,
                    content = if (isShared) _uiState.value.extraContent else _uiState.value.content,
                    studyLogs = _uiState.value.studyLogs,
                    tag = selectedTag
                ).onSuccess { created ->
                    // Pending이어도 글은 대기열에 있어 연결되면 등록되므로 쿨다운을 기록한다
                    postCooldownManager.recordPost(uid)
                    postId = created.postId
                    // 상세에서 목록으로 돌아왔을 때 목록이 새 글을 다시 불러오도록 알림 (#669)
                    // Pending이어도 기기에는 이미 반영됐으므로 수정과 똑같이 알린다
                    postUpdateNotifier.notifyPostCreated(created.postId)
                    // Pending이어도 상세 화면으로 이동한다 (#641). 이 화면에 남으면 다시 눌렀을 때 새 문서 ID로 글이 하나 더 생긴다.
                    // 상세 화면은 기기에 반영된 새 글을 읽는다
                    val message = if (created.saveResult == SaveResult.Saved) "성공적으로 등록되었어요!" else CommunityConstants.WRITE_PENDING_MESSAGE
                    _eventChannel.send(CommunityPostEvent.ShowToast(message))
                    _eventChannel.send(CommunityPostEvent.NavigateToDetail(created.postId))
                }.onFailure { e ->
                    Log.e("CommunityPostVM", "게시글 등록 실패: ${e.message}")
                    _eventChannel.send(CommunityPostEvent.ShowToast("등록에 실패했어요."))
                }
            }

            _uiState.update { it.copy(isSubmitting = false) }
        }
    }

    /** 욕설이 있으면 어느 부분인지 알리는 문구, 없으면 null (#891) */
    private fun profanityMessage(state: CommunityPostUiState): String? {
        val part = PostProfanityRule.findProfanePart(
            title = state.title,
            autoTitle = state.autoTitle,
            content = if (state.isShared) state.extraContent else state.content,
            isShared = state.isShared,
            // 수정에서는 기록을 바꿀 수 없고 저장하지도 않으므로 검사하지 않는다 (검사하면 예전 글을 고칠 방법이 없음)
            studyLogs = if (state.isEditMode) null else state.studyLogs
        ) ?: return null
        val action = if (state.isEditMode) "수정" else "게시"
        return "${part.label}에 부적절한 표현이 있어 ${action}할 수 없어요."
    }

    private fun sendToast(message: String) {
        viewModelScope.launch { _eventChannel.send(CommunityPostEvent.ShowToast(message)) }
    }

    private companion object {
        const val KEY_HAS_DRAFT = "draftSaved"
        const val KEY_TITLE = "draftTitle"
        const val KEY_AUTO_TITLE = "draftAutoTitle"
        const val KEY_CONTENT = "draftContent"
        const val KEY_EXTRA_CONTENT = "draftExtraContent"
        const val KEY_TAG_ID = "draftTagId"
        const val KEY_POT_ID = "draftPotId"
        const val KEY_LOG_IDS = "draftStudyLogIds"
        const val KEY_PICKER_CLOSED = "studyLogPickerClosed"
    }
}
