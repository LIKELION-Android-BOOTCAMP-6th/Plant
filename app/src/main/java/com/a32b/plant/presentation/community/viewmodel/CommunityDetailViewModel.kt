package com.a32b.plant.presentation.community.viewmodel

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.NETWORK_SLOW_MESSAGE
import com.a32b.plant.core.util.withSlowNotice
import com.a32b.plant.domain.community.PostUpdate
import com.a32b.plant.domain.community.PostUpdateNotifier
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.error.COMMENT_ALREADY_DELETED_MESSAGE
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommentUser
import com.a32b.plant.domain.model.HiddenPostContent
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.result.map
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.type.ReportReason
import com.a32b.plant.domain.usecase.community.AddCommentUseCase
import com.a32b.plant.domain.usecase.community.BlockUserUseCase
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.domain.usecase.community.CreateCommunityReportUseCase
import com.a32b.plant.domain.usecase.community.ToggleBookmarkUseCase
import com.a32b.plant.domain.usecase.community.ToggleLikeUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.presentation.community.BlockedContentFilter
import com.a32b.plant.presentation.community.CommunityConstants
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

data class CommunityDetailUiState(
    val comment: String = "",
    val commentList: List<Comment> = emptyList(),
    val tags: List<String> = emptyList(),
    val isShared: Boolean = false,
    val studyLogs: List<StudyLog>? = emptyList(),
    val currentUid: String = "",
    val currentNickname: String = "",
    val currentProfileImg: String = "",
    val isRefreshing: Boolean = false,

    // 숨긴 내 글·댓글의 원래 내용 (#635) — 작성자 본인에게만 안내와 함께 보여 준다
    // null이거나 댓글 ID가 없으면(내 것이 아님·조회 실패) 숨김 문구를 표시한다
    val myHiddenPost: HiddenPostContent? = null,
    val myHiddenComments: Map<String, String> = emptyMap(),

    // 댓글 수정 상태
    val editingCommentId: String? = null,
    val editingCommentText: String = "",
    // 저장 요청이 진행 중인 commentId 모음 — 여러 댓글을 번갈아 수정해도 각자 독립적으로 추적
    val editingSubmittingCommentIds: Set<String> = emptySet(),

    // 댓글 삭제 대상 ID
    val deletingCommentId: String? = null,

    val isPostNotFound: Boolean = false,
    // 최초 게시글 조회 실패 — 게시글이 없는 상태에서만 의미 있음 (refresh 실패로는 true가 되지 않음)
    val isLoadFailed: Boolean = false,
    // 차단 목록을 한 번도 받지 못하고 실패함 (#873) — 차단한 사용자의 글·댓글을 가릴 수 없으므로 내용 대신 실패 안내를 보여 준다
    val isBlockedUsersFailed: Boolean = false,
    // 차단 목록을 다시 불러오는 중. 결과가 올 때까지 isBlockedUsersFailed도 true로 두어 내용을 계속 가린다
    val isBlockedUsersRetrying: Boolean = false,

    // 신고 BottomSheet
    val showReportSheet: Boolean = false,
    val reportTargetType: String = "",
    val reportTargetId: String = "",
    val selectedReportReason: ReportReason? = null,
    val reportDetailText: String = "",
    val isReportSubmitting: Boolean = false,

    // 사용자 차단 확인 다이얼로그 (#660) — null이면 닫힘
    val blockTarget: BlockTarget? = null,
    val isBlockSubmitting: Boolean = false
)

/** 차단할 게시글·댓글 작성자 — 닉네임·프로필은 차단 목록 화면 표시용으로 함께 저장한다 */
data class BlockTarget(
    val uid: String,
    val nickname: String,
    val profileImg: String
)

sealed class CommunityDetailEvent {
    data class ShowToast(val message: String) : CommunityDetailEvent()
    object NavigateBack : CommunityDetailEvent()
}

@HiltViewModel
class CommunityDetailViewModel @Inject constructor(
    private val repository: CommunityRepository,
    private val addCommentUseCase: AddCommentUseCase,
    private val toggleLikeUseCase: ToggleLikeUseCase,
    private val toggleBookmarkUseCase: ToggleBookmarkUseCase,
    private val createCommunityReportUseCase: CreateCommunityReportUseCase,
    private val blockUserUseCase: BlockUserUseCase,
    private val observeBlockedUsersUseCase: ObserveBlockedUsersUseCase,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase,
    private val postUpdateNotifier: PostUpdateNotifier,
    private val networkMonitor: NetworkMonitor,
    savedStateHandle: SavedStateHandle
) : BaseViewModel() {

    companion object {
        private val LIKE_DEBOUNCE = 500.milliseconds
        private val BOOKMARK_DEBOUNCE = 500.milliseconds
        // 빈 댓글·블라인드 차단 Toast 연타 방지 디바운스
        private val COMMENT_TOAST_DEBOUNCE = 1000.milliseconds
        private const val BLANK_COMMENT_MESSAGE = "댓글 내용을 입력해주세요"
        private const val BLIND_POST_COMMENT_EDIT_BLOCKED_MESSAGE = "숨김 처리된 게시글의 댓글은 수정할 수 없어요"
        private const val BLIND_COMMENT_EDIT_BLOCKED_MESSAGE = "숨김 처리된 댓글은 수정할 수 없어요"
        private const val BLOCKED_MESSAGE = "차단했어요"
        // 첫 로드에서 차단 목록을 기다리는 최대 시간 — 보통 기기 캐시에서 바로 오고, 못 받아도 도착하면 그때 숨겨진다
        private const val BLOCKED_USERS_WAIT_MS = 2_000L
    }

    private val _uiState = MutableStateFlow(CommunityDetailUiState())
    val uiState = _uiState.asStateFlow()

    private val _eventChannel = Channel<CommunityDetailEvent>(Channel.BUFFERED)
    val event = _eventChannel.receiveAsFlow()

    // 커뮤니티 쓰기는 온라인 전용 (#641). 오프라인이면 댓글 등록·수정 저장 버튼을 비활성처럼 표시한다
    val isOnline: StateFlow<Boolean> = networkMonitor.observeIsOnline()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), networkMonitor.isOnline())

    val postId: String = savedStateHandle.get<String>("postId") ?: ""
    private val _showDeleteDialog = mutableStateOf(false)
    val showDeleteDialog: State<Boolean> = _showDeleteDialog
    // 게시글 삭제 요청 진행 중 (#672) — 화면에 보여 주지 않고 deletePost() 중복 호출만 막는다
    private var isDeleting = false

    private val _post = MutableStateFlow<Post?>(null)
    val post: StateFlow<Post?> = _post.asStateFlow()

    // 차단한 사용자 uid (#660). null = 아직 차단 목록을 받지 못함
    // init에서 화면이 구독하기 전(loadInitial)부터 받아 첫 표시 전에 기다릴 수 있게 한다
    // 실패(Failure)면 누구를 차단했는지 알 수 없으므로 화면은 내용 대신 실패 안내를 표시한다 (#873)
    private val blockedUids = MutableStateFlow<Result<Set<String>>?>(null)
    private var blockedUsersJob: Job? = null

    // 화면에 보일 댓글 — 차단한 사용자의 댓글을 뺀다. commentList(전체)는 댓글 수 계산·임시 댓글 병합에 그대로 쓴다
    // 아래 두 값은 Eagerly: 화면이 구독하기 전부터 계산해, 첫 화면이 초기값(빈 댓글·차단 아님)으로 한 번 그려지지 않게 한다
    val visibleComments: StateFlow<List<Comment>> = combine(_uiState, blockedUids) { state, blocked ->
        if (blocked is Result.Failure) emptyList()
        else BlockedContentFilter.visibleComments(state.commentList, blocked?.getOrNull().orEmpty())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // 차단한 사용자의 글로 직접 들어온 경우(내 활동 등) — 화면은 내용 대신 안내를 표시한다
    val isPostAuthorBlocked: StateFlow<Boolean> = combine(_post, blockedUids) { post, blocked ->
        post != null && BlockedContentFilter.isBlocked(post, blocked?.getOrNull().orEmpty())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // 좋아요/북마크 디바운스 상태
    private var likeDebounceJob: Job? = null
    private var bookmarkDebounceJob: Job? = null
    // delay 구간에서만 true — 디바운스 중 재진입 차단(커밋 중은 XXXCommitInFlight가 담당) + commitXXX() 시작 직전 false로 해제
    private var likePendingCommit = false
    private var bookmarkPendingCommit = false
    // commitXXX()가 실제 서버 호출 중인 구간에서만 true
    // 1. refresh()가 아직 커밋되지 않은 값을 서버의 이전 값으로 덮어쓰는 것을 막기 위함
    // 2. 커밋 중 탭 차단(toggleLike/toggleBookmark) — 커밋이 겹치면 activity 존재 확인과 삭제가 엇갈려 activity가 사라짐
    // (likePendingCommit은 디바운스 호출 직전 false가 되므로, 그 이후 실제 네트워크 왕복 구간은 이 플래그로 별도 보호)
    private var likeCommitInFlight = false
    private var bookmarkCommitInFlight = false

    // 삭제 요청이 진행 중인 댓글 ID — 확인 다이얼로그는 응답 후에야 닫히므로 연타로 인한 중복 삭제/알림을 막기 위함
    // (다이얼로그를 닫고 다른 댓글을 삭제하는 것은 막지 않도록 댓글별로 관리)
    private val deletingInFlightCommentIds = mutableSetOf<String>()

    // 등록 요청이 아직 끝나지 않은 임시 댓글 — refresh()로 목록이 교체돼도 사라지지 않도록 병합하기 위함
    private val pendingComments = mutableListOf<Comment>()
    // 대기 중인 임시 댓글에 대해 느린 네트워크 안내를 이미 띄웠는지 — 연속 등록 시 안내가 댓글마다 쌓이지 않도록 하기 위함
    private var isSlowNoticeShownForPending = false

    // blank 상태에서 연타 시 Toast가 줄줄이 쌓이는 것을 막기 위한 디바운스
    private var commentBlankToastJob: Job? = null
    private var editBlankToastJob: Job? = null
    // 블라인드 게시글 입력창 연타 시 Toast가 줄줄이 쌓이는 것을 막기 위한 디바운스
    private var blindCommentToastJob: Job? = null

    // 진행 중인 새로고침 — 새로고침이 겹치면 늦게 끝난 이전 결과가 최신 결과를 덮어쓰지 않도록 이전 것을 취소하기 위함
    private var refreshJob: Job? = null

    init {
        ensureCurrentUserUseCase { user -> _uiState.update { it.copy(currentUid = user.uid, currentNickname = user.nickname, currentProfileImg = user.profileImg) } }
        observeBlockedUsers()
        loadInitial()
    }

    private fun observeBlockedUsers() {
        blockedUsersJob?.cancel()
        blockedUsersJob = viewModelScope.launch {
            observeBlockedUsersUseCase().collect { result ->
                blockedUids.value = result.map { users -> users.map { it.uid }.toSet() }
                _uiState.update {
                    it.copy(isBlockedUsersFailed = result is Result.Failure, isBlockedUsersRetrying = false)
                }
            }
        }
    }

    /** 차단 목록을 다시 불러온다 (#873) */
    fun retryBlockedUsers() {
        val state = _uiState.value
        if (!state.isBlockedUsersFailed || state.isBlockedUsersRetrying) return
        _uiState.update { it.copy(isBlockedUsersRetrying = true) }
        observeBlockedUsers()
    }

    /** 첫 진입 시 데이터 로딩 — isRefreshing을 건드리지 않아 pull-to-refresh 인디케이터가 나타나지 않음 */
    private fun loadInitial() {
        viewModelScope.launch {
            val postDeferred = async { repository.getPostDetail(postId) }
            val commentsDeferred = async { repository.getComments(postId) }

            postDeferred.await()
                .onSuccess { post ->
                    _post.value = post
                    onIsSharedChange()
                    if (post == null) {
                        _uiState.update { it.copy(isPostNotFound = true) }
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(isLoadFailed = true) }
                    sendToast(e.message)
                }

            // 차단 목록을 받기 전에 보여 주면 차단한 사용자의 글·댓글이 잠깐 보였다 사라지므로 잠시 기다린다
            withTimeoutOrNull(BLOCKED_USERS_WAIT_MS) { blockedUids.filterNotNull().first() }

            commentsDeferred.await()
                .onSuccess { comments ->
                    _uiState.update { it.copy(commentList = comments) }
                    // 방금 댓글을 쓰고 목록을 새로고침한 뒤 들어온 경우처럼 서버 값이 아직 이전 값이면 목록 화면도 맞춤
                    val serverCount = _post.value?.commentCount
                    applyCommentCountFromList(comments.size)
                    if (serverCount != null && serverCount != comments.size) {
                        postUpdateNotifier.notifyPostUpdated(PostUpdate(postId = postId, commentCount = comments.size))
                    }
                }
                .onFailure { e -> sendToast(e.message) }

            loadMyHiddenContents()

            loaded() // BaseViewModel: 성공/실패 모두 최초 시도 후 LoadableScreen 해제
        }
    }

    /**
     * 숨긴 내 글·댓글이 있으면 원래 내용을 받는다 (#635). 없으면 조회하지 않고, 숨김이 풀렸으면 비운다.
     * 실패하면 안내 없이 숨김 문구로 보여 준다 (이미 받은 내용은 유지)
     */
    private suspend fun loadMyHiddenContents() {
        val uid = _uiState.value.currentUid
        val post = _post.value

        if (post != null && post.isBlind && post.author.id == uid) {
            repository.getMyHiddenPost(postId)
                .onSuccess { hidden -> _uiState.update { it.copy(myHiddenPost = hidden) } }
        } else {
            _uiState.update { it.copy(myHiddenPost = null) }
        }

        if (_uiState.value.commentList.any { it.isBlind && it.user.uid == uid }) {
            repository.getMyHiddenComments(postId)
                .onSuccess { hidden -> _uiState.update { it.copy(myHiddenComments = hidden) } }
        } else {
            _uiState.update { it.copy(myHiddenComments = emptyMap()) }
        }
    }

    //공유 여부 체크
    fun onIsSharedChange(){
        if (!_post.value?.studyLogs.isNullOrEmpty())
            _uiState.update { it.copy(isShared = true) }
    }

    /** 게시글·댓글을 다시 불러온다 (당겨서 새로고침 인디케이터 표시). 진행 중인 새로고침은 취소되고 마지막 호출 결과만 반영된다 */
    fun refresh() {
        // 취소된 이전 새로고침은 마지막의 isRefreshing = false까지 가지 못하지만,
        // 아래 새 새로고침이 끝날 때 해제하므로 인디케이터가 계속 도는 상태로 남지 않음
        refreshJob?.cancel()
        retryBlockedUsers() // 차단 목록도 실패한 상태면 함께 다시 받는다 (#873)
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }

            val postDeferred = async { repository.getPostDetail(postId) }
            val commentsDeferred = async { repository.getComments(postId) }
            // 게시글을 다시 받아왔을 때만 목록 화면에 알림 — 댓글 수까지 맞춘 뒤 한 번에 보내려고 댓글 처리 뒤로 미룸
            var shouldNotifyPost = false

            postDeferred.await()
                .onSuccess { fetchedPost ->
                    // 조회 자체는 성공 → "다시 시도"로 복구된 경우 실패 상태 해제 (실패 경로에서는 건드리지 않음)
                    _uiState.update { it.copy(isLoadFailed = false) }
                    if (fetchedPost == null) {
                        _post.value = null
                        onIsSharedChange()
                        // 삭제된 게시글 안내 화면에서는 수정 UI가 없으므로 수정 상태도 정리
                        // (남아 있으면 BackHandler가 뒤로가기 1번을 아무 반응 없이 소비함)
                        _uiState.update { it.copy(isPostNotFound = true, editingCommentId = null, editingCommentText = "") }
                    } else {
                        // 좋아요/북마크가 디바운스 대기 중이거나 서버 커밋이 진행 중이면, 아직 반영되지 않은
                        // 서버의 이전 값으로 덮어쓰지 않고 로컬에서 들고 있던 값을 그대로 유지한다.
                        // 댓글 수는 항상 화면에 보이던 값을 유지하고 아래 댓글 목록 조회가 성공했을 때만 바꾼다 (#528)
                        // (서버 commentCount는 트리거 반영 전 이전 값일 수 있어, 댓글 목록 조회만 실패하면 숫자가 내려가 보임)
                        val current = _post.value
                        val merged = fetchedPost.copy(
                            isLiked = if (isLikeUncommitted()) current?.isLiked ?: fetchedPost.isLiked else fetchedPost.isLiked,
                            likeCount = if (isLikeUncommitted()) current?.likeCount ?: fetchedPost.likeCount else fetchedPost.likeCount,
                            isBookmarked = if (isBookmarkUncommitted()) current?.isBookmarked ?: fetchedPost.isBookmarked else fetchedPost.isBookmarked,
                            bookmarkCount = if (isBookmarkUncommitted()) current?.bookmarkCount ?: fetchedPost.bookmarkCount else fetchedPost.bookmarkCount,
                            commentCount = current?.commentCount ?: fetchedPost.commentCount
                        )
                        _post.value = merged
                        onIsSharedChange()
                        shouldNotifyPost = true
                    }
                }
                .onFailure { e -> sendToast(e.message) }

            commentsDeferred.await()
                .onSuccess { comments ->
                    // 수정 중인 댓글이 다른 곳에서 삭제됐거나 블라인드돼 수정 UI가 사라졌다면 수정 상태도 정리
                    // (남아 있으면 BackHandler가 뒤로가기 1번을 아무 반응 없이 소비함)
                    // 저장 완료 후 refresh()는 editingCommentId가 이미 null이라 여기에 해당하지 않음
                    val editingId = _uiState.value.editingCommentId
                    val editingComment = editingId?.let { id -> comments.firstOrNull { it.commentId == id } }
                    val isEditingCommentDeleted = editingId != null && editingComment == null
                    // 게시글이 블라인드되면 댓글 저장이 항상 차단되므로 수정 모드에 머물지 않게 함
                    // (게시글 결과가 위에서 먼저 반영되므로 _post.value로 판정)
                    val isEditBlockedByBlindPost = editingId != null && !isEditingCommentDeleted && _post.value?.isBlind == true
                    val shouldCancelEdit = isEditingCommentDeleted || isEditBlockedByBlindPost || editingComment?.isBlind == true
                    val mergedComments = mergePendingComments(comments)

                    _uiState.update {
                        if (shouldCancelEdit) {
                            it.copy(commentList = mergedComments, editingCommentId = null, editingCommentText = "")
                        } else {
                            it.copy(commentList = mergedComments)
                        }
                    }
                    // 등록 중인 임시 댓글도 목록에 보이므로 개수에 포함 (등록 시점의 +1과 같은 기준)
                    applyCommentCountFromList(mergedComments.size)
                    if (isEditingCommentDeleted) sendToast(COMMENT_ALREADY_DELETED_MESSAGE)
                    else if (isEditBlockedByBlindPost) sendToast(BLIND_POST_COMMENT_EDIT_BLOCKED_MESSAGE)
                }
                .onFailure { e -> sendToast(e.message) }

            // 댓글 작성/삭제/수정, 신고, 좋아요·북마크 보정 등 상호작용 결과를 목록 화면에 즉시 반영
            // (아래 조회를 기다리는 동안 화면을 나가도 빠지지 않게 먼저 알린다)
            if (shouldNotifyPost) _post.value?.let { notifyPostChanged(it) }

            loadMyHiddenContents()

            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    fun onCommentChange(newText: String) { _uiState.update { it.copy(comment = newText) } }

    fun openDeleteDialog() { _showDeleteDialog.value = true }
    fun closeDeleteDialog() { _showDeleteDialog.value = false }

    // 진행 중인 디바운스 Job이 있으면 Toast를 다시 보내지 않고 그 Job을 유지, 없으면 새로 보내고 새 Job을 반환
    private fun sendDebouncedToast(job: Job?, message: String): Job {
        if (job?.isActive == true) return job
        sendToast(message)
        return viewModelScope.launch { delay(COMMENT_TOAST_DEBOUNCE) }
    }

    /** 블라인드 게시글의 댓글 입력창을 눌렀을 때 차단 안내 (입력창은 비활성처럼만 보이고 탭은 받음) */
    fun onBlockedCommentInputClick() {
        blindCommentToastJob = sendDebouncedToast(blindCommentToastJob, CommunityConstants.BLIND_POST_COMMENT_BLOCKED_MESSAGE)
    }

    fun addComment() {
        // 블라인드 게시글에는 새 댓글을 받지 않는다
        // 입력 중에 블라인드로 바뀐 경우에도 입력한 텍스트는 지우지 않음
        if (_post.value?.isBlind == true) {
            onBlockedCommentInputClick()
            return
        }
        // 등록 즉시 입력창을 비우므로 연타는 아래 blank 디바운스에 걸려 같은 내용이 중복 등록되지 않음
        val state = _uiState.value
        if (state.comment.isBlank()) {
            commentBlankToastJob = sendDebouncedToast(commentBlankToastJob, BLANK_COMMENT_MESSAGE)
            return
        }
        // 오프라인이면 쓰기를 보내지 않고 입력 내용을 그대로 둔다 (#641)
        if (!networkMonitor.isOnline()) {
            sendToast(CommunityConstants.OFFLINE_WRITE_MESSAGE)
            return
        }

        // 유저 확인 실패 시 세션 만료 처리 후 종료 — 입력 내용은 비우기 전이라 그대로 남고,
        // UseCase까지 가지 않으므로 세션 만료 알림이 중복으로 뜨지 않음
        val user = ensureCurrentUserUseCase { it } ?: return

        // 낙관적 UI: 서버 응답을 기다리지 않고 입력창을 비우고 임시 댓글을 목록 맨 아래에 먼저 표시
        // 임시 댓글은 저장할 댓글과 같은 ID를 쓴다 — 조회 결과에서 같은 댓글을 ID로 찾는다 (mergePendingComments, #624)
        val content = state.comment
        val pendingComment = Comment.createPending(
            commentId = repository.newCommentId(postId),
            user = CommentUser(user.uid, user.nickname, user.profileImg),
            content = content,
            createdAt = System.currentTimeMillis()
        )
        pendingComments.add(pendingComment)
        _uiState.update { it.copy(comment = "", commentList = it.commentList + pendingComment) }
        // 댓글 수도 등록 시점에 +1 (성공 시점에 올리면 연속 등록 중 refresh()가 받아온 값 —
        // 아직 반영 안 된 다른 댓글의 증가분까지 포함된 값 — 에 한 번 더 더해져 실제보다 커짐)
        notifyCommentCountChanged(1)

        viewModelScope.launch {
            // NonCancellable: 화면 이탈 후에도 등록 요청과 결과 처리(실패 시 댓글 수 롤백 알림)를 끝까지 수행
            // NonCancellable은 dispatcher를 바꾸지 않아, 블록 안에 끝나지 않은 자식 코루틴이 없으면 withContext는 끝날 때
            // 바깥 취소를 확인하지 않고 이어진다(블록 밖 코드도 이탈 후 실행됨). 이 동작에 기대지 않도록 결과 처리는 블록 안에 둔다
            // (이탈 후에는 viewModelScope가 취소돼 sendToast/refresh는 no-op)
            withContext(NonCancellable) {
                // 오프라인이면 쓰기는 로컬 큐에 남아 재연결 시 반영되므로 임시 댓글을 유지한 채 안내만 표시
                withSlowNotice(onSlow = { sendSlowNoticeForPending() }) {
                    addCommentUseCase(postId, pendingComment.commentId, _post.value?.title ?: "", content)
                }
                    .onSuccess {
                        // 임시 댓글은 목록에 남겨 두고 병합 대상에서만 제외 → refresh() 결과(실제 댓글)로 자연스럽게 교체
                        removePendingComment(pendingComment)
                        refresh()
                    }
                    .onFailure { e ->
                        rollbackPendingComment(pendingComment)
                        when (e) {
                            // 세션 만료 처리는 UseCase의 ensureCurrentUserUseCase()가 이미 수행
                            // (쓰기 자체가 시도되지 않았으므로 목록 재조회 불필요)
                            is AppError.UnknownUser -> Unit
                            else -> {
                                sendToast(e.message)
                                // 거절된 쓰기가 빠진 서버 상태로 다시 맞춤 (목록의 같은 ID 댓글은 rollbackPendingComment가 이미 뺐다)
                                refresh()
                            }
                        }
                    }
            }
        }
    }

    /** 등록 실패한 임시 댓글을 목록에서 제거하고, 작성 내용을 입력창에 복원 (새로 입력 중인 내용은 덮어쓰지 않음) */
    private fun rollbackPendingComment(pendingComment: Comment) {
        removePendingComment(pendingComment)
        _uiState.update {
            it.copy(
                commentList = it.commentList.filterNot { comment -> comment.commentId == pendingComment.commentId },
                comment = if (it.comment.isEmpty()) pendingComment.content else it.comment
            )
        }
        notifyCommentCountChanged(-1)
    }

    private fun removePendingComment(pendingComment: Comment) {
        pendingComments.remove(pendingComment)
        // 대기 중인 댓글이 모두 끝났으면 다음 등록의 느린 네트워크 안내를 다시 허용
        if (pendingComments.isEmpty()) isSlowNoticeShownForPending = false
    }

    // 임시 댓글이 여러 개 대기 중이어도 느린 네트워크 안내는 한 번만 표시
    // (대기 중인 댓글은 "등록 중"으로 표시되므로 댓글마다 안내를 반복할 필요 없음)
    private fun sendSlowNoticeForPending() {
        if (isSlowNoticeShownForPending) return
        isSlowNoticeShownForPending = true
        sendToast(NETWORK_SLOW_MESSAGE)
    }

    /**
     * 조회한 댓글 목록에 아직 등록 요청이 끝나지 않은 임시 댓글을 병합한다.
     * Firestore 조회 결과에는 서버 반영 전 로컬 쓰기도 포함될 수 있어, 임시 댓글과 같은 ID의 댓글이 이미 있으면
     * 그 댓글을 실제 댓글로 보고 임시 댓글은 붙이지 않는다 (중복 표시 방지).
     * 대신 요청이 끝나기 전이므로 isPending으로 표시해 수정/삭제/신고를 막는다.
     * ID로 찾으므로 작성 시각(서버 시각)과 기기 시계가 달라도 맞고, 같은 내용을 연속 등록해도 하나씩 대응된다 (#624).
     * 짝이 없는 임시 댓글은 목록 맨 아래에 이어 붙인다.
     */
    private fun mergePendingComments(fetched: List<Comment>): List<Comment> {
        if (pendingComments.isEmpty()) return fetched
        val pendingIds = pendingComments.map { it.commentId }.toSet()
        val merged = fetched.map { comment -> if (comment.commentId in pendingIds) comment.copy(isPending = true) else comment }
        val fetchedIds = fetched.map { it.commentId }.toSet()
        return merged + pendingComments.filter { it.commentId !in fetchedIds }
    }

    fun deletePost() {
        // 삭제 중 확인 연타 무시 — 삭제 요청과 NavigateBack이 두 번 가지 않게 한다 (#672).
        // 다이얼로그는 isLoading으로 막지 않는다. 응답이 느릴 때 뒤로가기로 다이얼로그를 닫고 화면을 나갈 수 있어야 하고,
        // 나가도 아래 NonCancellable 블록이 삭제와 목록 알림을 끝까지 처리한다 (#712)
        if (isDeleting) return
        isDeleting = true
        viewModelScope.launch {
            try {
                // NonCancellable: 응답 전에 화면을 나가도(느림 안내를 보고 뒤로가기) 삭제 성공 시 목록에 알리기 위함 (#712)
                // 알림은 블록 안에 둔다. NonCancellable은 dispatcher를 바꾸지 않아, 블록 안에 끝나지 않은 자식 코루틴이 없으면
                // withContext는 끝날 때 바깥 취소를 확인하지 않고 이어지지만(블록 밖 코드도 이탈 후 실행됨) 이 동작에 기대지 않기 위함.
                // 이탈해 ViewModel이 정리된 뒤에는 블록 밖의 Toast가 취소된 viewModelScope의 launch라 나가지 않는다.
                // 화면 이동 이벤트(NavigateBack)는 화면이 맨 위일 때만 pop하므로, 이미 뒤로가기로 나갔으면 무시된다 (#672)
                withContext(NonCancellable) {
                    withSlowNotice(onSlow = { sendToast(NETWORK_SLOW_MESSAGE) }) {
                        repository.deletePost(postId, _post.value?.activityId ?: "")
                    }
                        // 목록은 상호작용이 없으면 60초 안의 복귀에서 다시 불러오지 않으므로, 삭제를 알려 바로 빼게 한다
                        .onSuccess { postUpdateNotifier.notifyPostDeleted(postId) }
                }
                    .onSuccess { _eventChannel.send(CommunityDetailEvent.NavigateBack) }
                    .onFailure { e ->
                        when (e) {
                            is AppError.UnknownUser -> ensureCurrentUserUseCase()
                            else -> sendToast(e.message)
                        }
                    }
                closeDeleteDialog()
            } finally {
                // 실패하면 다시 삭제할 수 있도록, 화면을 나가 취소된 경우에도 풀어 둔다
                isDeleting = false
            }
        }
    }

    fun toggleLike() {
        val currentPost = _post.value ?: return
        if (currentPost.author.id == _uiState.value.currentUid) return
        // 커밋 진행 중 탭도 무시 — 커밋이 겹치면 다음 커밋의 activity 존재 확인이 이전 커밋이 지울 activity를 보고 생성을 건너뛰어 activity가 사라짐
        if (isLikeUncommitted()) return

        // 낙관적 UI: 로컬 즉시 토글
        val newIsLiked = !currentPost.isLiked
        val delta = if (newIsLiked) 1 else -1
        val newLikeCount = (currentPost.likeCount + delta).coerceAtLeast(0)
        _post.value = currentPost.copy(isLiked = newIsLiked, likeCount = newLikeCount)
        // 목록 화면 복귀 시 서버 재조회 없이 즉시 반영되도록 낙관적 결과를 바로 알림
        postUpdateNotifier.notifyPostUpdated(
            PostUpdate(postId = postId, isLiked = newIsLiked, likeCount = newLikeCount)
        )

        likePendingCommit = true
        likeDebounceJob = viewModelScope.launch {
            delay(LIKE_DEBOUNCE)
            // onCleared()가 먼저 실행됐다면 flag가 이미 false → 중복 커밋 방지
            if (!likePendingCommit) return@launch
            likePendingCommit = false
            commitLike()
        }
    }

    fun toggleBookmark() {
        val currentPost = _post.value ?: return
        // 커밋 진행 중 탭도 무시 (toggleLike와 같은 이유)
        if (isBookmarkUncommitted()) return

        val newIsBookmarked = !currentPost.isBookmarked
        val delta = if (newIsBookmarked) 1 else -1
        val newBookmarkCount = (currentPost.bookmarkCount + delta).coerceAtLeast(0)
        _post.value = currentPost.copy(isBookmarked = newIsBookmarked, bookmarkCount = newBookmarkCount)
        postUpdateNotifier.notifyPostUpdated(
            PostUpdate(postId = postId, isBookmarked = newIsBookmarked, bookmarkCount = newBookmarkCount)
        )

        bookmarkPendingCommit = true
        bookmarkDebounceJob = viewModelScope.launch {
            delay(BOOKMARK_DEBOUNCE)
            if (!bookmarkPendingCommit) return@launch
            bookmarkPendingCommit = false
            commitBookmark()
        }
    }

    // 내 활동에 남길 제목 — 숨긴 글은 서버가 제목을 비우므로(#635) 빈 줄로 보이지 않게 숨김 문구를 넣는다
    private fun Post.activityTitle(): String = if (isBlind) CommunityConstants.BLIND_TITLE_MESSAGE else title

    private suspend fun commitBookmark() {
        val post = _post.value ?: return
        val localIsBookmarked = post.isBookmarked
        bookmarkCommitInFlight = true
        try {
            // NonCancellable: viewModelScope 취소(화면 이탈) 후에도 Firestore 쓰기가 완료되도록 보장 (Case B)
            withContext(NonCancellable) {
                toggleBookmarkUseCase(postId, post.activityTitle())
            }.onSuccess { wasBookmarked ->
                    val serverFinal = !wasBookmarked
                    // 커밋 이후 사용자가 또 탭했다면(localIsBookmarked != 현재값) 덮어쓰지 않음
                    // → 다른 기기에서 상태가 바뀐 케이스만 보정
                    if (_post.value?.isBookmarked == localIsBookmarked && _post.value?.isBookmarked != serverFinal) {
                        val delta = if (serverFinal) 1 else -1
                        val correctedCount = ((_post.value?.bookmarkCount ?: 0) + delta).coerceAtLeast(0)
                        _post.value = _post.value?.copy(isBookmarked = serverFinal, bookmarkCount = correctedCount)
                        postUpdateNotifier.notifyPostUpdated(
                            PostUpdate(postId = postId, isBookmarked = serverFinal, bookmarkCount = correctedCount)
                        )
                    }
                }
                .onFailure { e ->
                    when (e) {
                        is AppError.UnknownUser -> {
                            // onCleared 경로(viewModelScope 취소됨): 화면 없으므로 세션 복구 불필요
                            if (viewModelScope.isActive) ensureCurrentUserUseCase()
                        }
                        else -> {
                            // 화면 이탈 후 실행(onCleared 경로)이면 viewModelScope가 취소돼 sendToast/refresh는 no-op
                            sendToast(e.message)
                            refresh()
                        }
                    }
                }
        } finally {
            bookmarkCommitInFlight = false
        }
    }

    private suspend fun commitLike() {
        val post = _post.value ?: return
        val localIsLiked = post.isLiked
        likeCommitInFlight = true
        try {
            // NonCancellable: viewModelScope 취소(화면 이탈) 후에도 Firestore 쓰기가 완료되도록 보장 (Case B)
            withContext(NonCancellable) {
                toggleLikeUseCase(postId, post.author.id, post.activityTitle())
            }.onSuccess { wasLiked ->
                    // 서버가 실제로 반영한 최종 상태 (wasLiked=true이면 취소됐으니 최종은 false)
                    val serverFinal = !wasLiked
                    // 커밋 이후 사용자가 또 탭했다면(localIsLiked != 현재값) 덮어쓰지 않음
                    // → 다른 기기에서 상태가 바뀐 케이스만 보정
                    if (_post.value?.isLiked == localIsLiked && _post.value?.isLiked != serverFinal) {
                        val delta = if (serverFinal) 1 else -1
                        val correctedCount = ((_post.value?.likeCount ?: 0) + delta).coerceAtLeast(0)
                        _post.value = _post.value?.copy(isLiked = serverFinal, likeCount = correctedCount)
                        postUpdateNotifier.notifyPostUpdated(
                            PostUpdate(postId = postId, isLiked = serverFinal, likeCount = correctedCount)
                        )
                    }
                }
                .onFailure { e ->
                    when (e) {
                        is AppError.UnknownUser -> {
                            // onCleared 경로(viewModelScope 취소됨): 화면 없으므로 세션 복구 불필요
                            if (viewModelScope.isActive) ensureCurrentUserUseCase()
                        }
                        else -> {
                            // 화면 이탈 후 실행(onCleared 경로)이면 viewModelScope가 취소돼 sendToast/refresh는 no-op
                            sendToast(e.message)
                            // 정확한 롤백값을 모르므로 서버 상태 재조회로 정합성 확보
                            refresh()
                        }
                    }
                }
        } finally {
            likeCommitInFlight = false
        }
    }

    private fun isLikeUncommitted() = likePendingCommit || likeCommitInFlight
    private fun isBookmarkUncommitted() = bookmarkPendingCommit || bookmarkCommitInFlight

    // 댓글 수정 관련 함수
    fun startEditComment(comment: Comment) {
        // 등록 요청이 끝나기 전 댓글(isPending)은 수정 불가 (화면에서도 아이콘을 숨김)
        if (comment.isPending) return
        // 블라인드 게시글의 댓글은 게시글 수정 차단과 같은 기준으로 수정 진입 차단 (삭제는 허용)
        if (_post.value?.isBlind == true) {
            sendToast(BLIND_POST_COMMENT_EDIT_BLOCKED_MESSAGE)
            return
        }
        // 숨긴 댓글은 내용이 비워져 있고 규칙도 수정을 거부한다 (#635, 화면에서도 아이콘을 숨김)
        if (comment.isBlind) {
            sendToast(BLIND_COMMENT_EDIT_BLOCKED_MESSAGE)
            return
        }
        _uiState.update {
            it.copy(editingCommentId = comment.commentId, editingCommentText = comment.content)
        }
    }

    // 댓글 수정 관련 함수
    fun onEditCommentTextChange(text: String) {
        _uiState.update { it.copy(editingCommentText = text) }
    }

    // 댓글 수정 관련 함수
    fun cancelEditComment() {
        _uiState.update { it.copy(editingCommentId = null, editingCommentText = "") }
    }

    // 댓글 수정 관련 함수
    fun submitEditComment() {
        val state = _uiState.value
        val commentId = state.editingCommentId ?: return
        if (commentId in state.editingSubmittingCommentIds) return
        // 화면을 거치지 않는 호출 대비 — 수정 중 블라인드 전환은 refresh()에서 수정 모드를 해제함
        if (_post.value?.isBlind == true) {
            sendToast(BLIND_POST_COMMENT_EDIT_BLOCKED_MESSAGE)
            return
        }
        if (state.editingCommentText.isBlank()) {
            editBlankToastJob = sendDebouncedToast(editBlankToastJob, BLANK_COMMENT_MESSAGE)
            return
        }
        // 오프라인이면 쓰기를 보내지 않고 수정 모드·입력 내용을 그대로 둔다 (#641)
        if (!networkMonitor.isOnline()) {
            sendToast(CommunityConstants.OFFLINE_WRITE_MESSAGE)
            return
        }

        // 수정 중 다른 곳에서 삭제돼 목록에서 사라진 댓글 — 저장해도 실패하므로 수정 모드를 닫고 목록을 갱신
        val comment = state.commentList.firstOrNull { it.commentId == commentId }
        if (comment == null) {
            cancelEditComment()
            sendToast(COMMENT_ALREADY_DELETED_MESSAGE)
            refresh()
            return
        }

        viewModelScope.launch {
            // 저장 중 화면을 이탈해도 반영되려면 updateComment의 batch가 첫 중단점 전에 SDK에 적재돼야 함
            // → 이 코루틴에서 updateComment 호출 앞에 suspend 지점을 추가하지 말 것
            _uiState.update { it.copy(editingSubmittingCommentIds = it.editingSubmittingCommentIds + commentId) }

            // updateComment()가 safeRunCatching으로 감싸져 항상 Result를 반환한다는 전제로,
            // 아래 editingSubmittingCommentIds 제거가 항상 실행됨. 이 함수가 예외를 던지도록 바뀌면
            // commentId가 Set에 영구히 남아 해당 댓글의 저장/취소 버튼이 계속 비활성 상태로 고정됨
            // 서버 응답은 제한 시간만큼만 기다린다 — 시간이 지나면 Pending으로 끝나 버튼이 풀린다 (#641)
            val newContent = state.editingCommentText
            repository.updateComment(postId, commentId, newContent, comment.activityId)
                .onSuccess { saveResult ->
                    // 기기에는 이미 반영됐으므로 아래 refresh() 응답을 기다리지 않고 목록의 내용을 먼저 바꾼다
                    _uiState.update {
                        it.copy(commentList = it.commentList.map { c -> if (c.commentId == commentId) c.copy(content = newContent) else c })
                    }
                    if (saveResult == SaveResult.Pending) sendToast(CommunityConstants.WRITE_PENDING_MESSAGE)
                }
                .onFailure { e ->
                    when (e) {
                        is AppError.UnknownUser -> ensureCurrentUserUseCase()
                        else -> sendToast(e.message)
                    }
                }
            _uiState.update {
                // 응답을 받는 동안 다른 댓글 수정으로 전환됐다면 그 상태를 덮어쓰지 않음
                val stillEditingSame = it.editingCommentId == commentId
                it.copy(
                    editingCommentId = if (stillEditingSame) null else it.editingCommentId,
                    editingCommentText = if (stillEditingSame) "" else it.editingCommentText,
                    editingSubmittingCommentIds = it.editingSubmittingCommentIds - commentId
                )
            }
            refresh()
        }
    }

    // 댓글 삭제 관련 함수
    fun openCommentDeleteDialog(commentId: String) {
        _uiState.update { it.copy(deletingCommentId = commentId) }
    }

    // 댓글 삭제 관련 함수
    fun closeCommentDeleteDialog() {
        _uiState.update { it.copy(deletingCommentId = null) }
    }

    // 댓글 삭제 관련 함수
    fun deleteComment() {
        val commentId = _uiState.value.deletingCommentId ?: return
        if (!deletingInFlightCommentIds.add(commentId)) return

        viewModelScope.launch {
            try {
                // 댓글·activity 삭제는 repository의 트랜잭션 하나로 처리돼 화면 이탈과 무관하게 완료된다.
                // NonCancellable은 이탈 후에도 삭제 성공 시 목록 화면의 댓글 수 갱신 알림을 보내기 위한 용도.
                withContext(NonCancellable) {
                    withSlowNotice(onSlow = { sendToast(NETWORK_SLOW_MESSAGE) }) {
                        repository.deleteComment(postId, commentId)
                    }
                        // 이미 다른 곳에서 지워진 댓글이면(false) 댓글 수가 이미 반영됐으므로 알리지 않음
                        .onSuccess { deleted -> if (deleted) notifyCommentCountChanged(-1) }
                }
                    .onFailure { e ->
                        when (e) {
                            is AppError.UnknownUser -> ensureCurrentUserUseCase()
                            else -> sendToast(e.message)
                        }
                    }
                // 응답을 받는 동안 다른 댓글의 삭제 다이얼로그로 전환됐다면 그 상태를 닫지 않음
                _uiState.update {
                    it.copy(deletingCommentId = if (it.deletingCommentId == commentId) null else it.deletingCommentId)
                }
                refresh()
            } finally {
                deletingInFlightCommentIds.remove(commentId)
            }
        }
    }

    // 댓글 등록(+1)·등록 실패 롤백(-1)·삭제(-1) 시 댓글 수를 로컬 값 기준으로 먼저 반영하고 목록 화면에 알림
    // 이탈 후에는 refresh()가 실행되지 않아 목록이 바뀐 댓글 수를 모르기 때문
    // (화면에 머물러 있으면 뒤이은 refresh()가 댓글 목록 개수로 다시 알려 보정)
    private fun notifyCommentCountChanged(delta: Int) {
        val post = _post.value ?: return
        val updatedCount = (post.commentCount + delta).coerceAtLeast(0)
        _post.value = post.copy(commentCount = updatedCount)
        postUpdateNotifier.notifyPostUpdated(PostUpdate(postId = postId, commentCount = updatedCount))
    }

    // 상세 화면의 댓글 수는 서버 commentCount 대신 불러온 댓글 목록 개수로 표시한다 (#528)
    // commentCount는 댓글 생성·삭제 트리거(functions)가 나중에 세어 저장하므로,
    // 작성·삭제 직후 refresh()에서 받은 게시글에는 아직 이전 값이 들어 있을 수 있다.
    // 트리거도 같은 comments 문서 개수를 세므로 반영이 끝나면 두 값은 같아진다
    // 서버 commentCount는 화면에 게시글이 아직 없을 때(처음 로딩, 처음 로딩 실패 후 다시 시도) 댓글 목록 조회가
    // 실패한 경우에만 남는다 (refresh()는 화면에 보이던 값을 유지하고 댓글 목록 조회가 성공했을 때만 이 함수로 바꿈)
    private fun applyCommentCountFromList(count: Int) {
        _post.update { it?.copy(commentCount = count) }
    }

    override fun onCleared() {
        // 디바운스 delay 중 화면 이탈 시 viewModelScope가 취소되기 전에 펜딩 커밋을 독립 스코프로 실행 (Case A)
        // flag를 먼저 false로 리셋 → delay가 이미 만료돼 큐에 올라간 debounce 연속체가
        // if (!likePendingCommit) guard에 걸려 중복 커밋하지 않도록 방지
        if (likePendingCommit) {
            likePendingCommit = false
            likeDebounceJob?.cancel()
            CoroutineScope(SupervisorJob()).launch { commitLike() }
        }
        if (bookmarkPendingCommit) {
            bookmarkPendingCommit = false
            bookmarkDebounceJob?.cancel()
            CoroutineScope(SupervisorJob()).launch { commitBookmark() }
        }
        super.onCleared()
    }

    fun openPostReportSheet() {
        _uiState.update {
            it.copy(
                showReportSheet = true,
                reportTargetType = "post",
                reportTargetId = postId,
                selectedReportReason = null,
                reportDetailText = ""
            )
        }
    }

    fun openCommentReportSheet(commentId: String) {
        _uiState.update {
            it.copy(
                showReportSheet = true,
                reportTargetType = "comment",
                reportTargetId = commentId,
                selectedReportReason = null,
                reportDetailText = ""
            )
        }
    }

    fun closeReportSheet() {
        _uiState.update { it.copy(showReportSheet = false) }
    }

    fun selectReportReason(reason: ReportReason) {
        _uiState.update {
            it.copy(
                selectedReportReason = reason,
                reportDetailText = if (reason.allowsDetail) it.reportDetailText else ""
            )
        }
    }

    fun onReportDetailChange(text: String) {
        _uiState.update { it.copy(reportDetailText = text) }
    }

    fun submitReport() {
        val state = _uiState.value
        val reason = state.selectedReportReason ?: return
        if (state.isReportSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isReportSubmitting = true) }

            val parentPostId = if (state.reportTargetType == "comment") postId else null

            createCommunityReportUseCase(
                targetType = state.reportTargetType,
                targetId = state.reportTargetId,
                parentPostId = parentPostId,
                reason = reason,
                detail = state.reportDetailText
            )
                .onSuccess {
                    _uiState.update { it.copy(showReportSheet = false) }
                    sendToast("신고가 접수되었어요.")
                    refresh()
                }
                .onFailure { e ->
                    when (e) {
                        is AppError.UnknownUser -> Unit
                        else -> sendToast(e.message)
                    }
                }

            _uiState.update { it.copy(isReportSubmitting = false) }
        }
    }

    /** 게시글 작성자 차단 확인 창 — 내 글이면 열지 않는다 (화면도 차단 메뉴를 보여 주지 않음) */
    fun openPostAuthorBlockDialog() {
        val author = _post.value?.author ?: return
        openBlockDialog(BlockTarget(author.id, author.nickname, author.profileImg))
    }

    /** 댓글 작성자 차단 확인 창 — 내 댓글, 서버 반영 전 임시 댓글이면 열지 않는다 (신고·수정 아이콘과 같은 기준) */
    fun openCommentAuthorBlockDialog(comment: Comment) {
        if (comment.isPending) return
        openBlockDialog(BlockTarget(comment.user.uid, comment.user.nickname, comment.user.profileImg))
    }

    private fun openBlockDialog(target: BlockTarget) {
        if (target.uid.isBlank() || target.uid == _uiState.value.currentUid) return
        _uiState.update { it.copy(blockTarget = target) }
    }

    fun closeBlockDialog() {
        // 처리 중에는 닫지 않는다 (다이얼로그도 isLoading으로 바깥 터치·뒤로가기를 막음)
        if (_uiState.value.isBlockSubmitting) return
        _uiState.update { it.copy(blockTarget = null) }
    }

    /**
     * 차단 확인 — 성공하면 그 사용자의 글·댓글이 차단 목록 구독으로 바로 숨겨진다.
     * 오프라인이어도 기기 캐시에 먼저 반영돼 바로 숨겨지고, 연결되면 서버에 저장된다 (Pending).
     * 게시글 작성자를 차단했으면 이 화면에 남을 내용이 없으므로 목록으로 돌아간다.
     */
    fun confirmBlock() {
        val state = _uiState.value
        val target = state.blockTarget ?: return
        if (state.isBlockSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBlockSubmitting = true) }
            blockUserUseCase(uid = target.uid, nickname = target.nickname, profileImg = target.profileImg)
                .onSuccess { saveResult ->
                    _uiState.update { it.copy(blockTarget = null, isBlockSubmitting = false) }
                    // 같은 코루틴에서 안내를 먼저 보낸다 — sendToast()는 따로 launch해 화면 이동 뒤에 도착할 수 있고,
                    // 그러면 화면이 닫혀 이벤트 수신이 멈춘 뒤라 안내가 뜨지 않는다
                    _eventChannel.send(
                        CommunityDetailEvent.ShowToast(
                            if (saveResult == SaveResult.Saved) BLOCKED_MESSAGE else CommunityConstants.WRITE_PENDING_MESSAGE
                        )
                    )
                    if (target.uid == _post.value?.author?.id) _eventChannel.send(CommunityDetailEvent.NavigateBack)
                }
                .onFailure { e ->
                    _uiState.update { it.copy(isBlockSubmitting = false) }
                    when (e) {
                        // 세션 만료 안내는 UseCase의 유저 확인에서 이미 보냈다
                        is AppError.UnknownUser -> _uiState.update { it.copy(blockTarget = null) }
                        else -> sendToast(e.message)
                    }
                }
        }
    }

    private fun sendToast(message: String) {
        viewModelScope.launch { _eventChannel.send(CommunityDetailEvent.ShowToast(message)) }
    }

    private fun notifyPostChanged(post: Post) {
        postUpdateNotifier.notifyPostUpdated(
            PostUpdate(
                postId = post.postId,
                isLiked = post.isLiked,
                likeCount = post.likeCount,
                isBookmarked = post.isBookmarked,
                bookmarkCount = post.bookmarkCount,
                commentCount = post.commentCount,
                title = post.title,
                content = post.content,
                tag = post.tag,
                updatedAt = post.updatedAt,
                reportCount = post.reportCount,
                isHidden = post.isHidden
            )
        )
    }

}
