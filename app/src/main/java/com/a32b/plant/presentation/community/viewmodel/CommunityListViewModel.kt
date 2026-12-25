package com.a32b.plant.presentation.community.viewmodel

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.DeviceClock
import com.a32b.plant.domain.community.PostUpdateObserver
import com.a32b.plant.domain.community.applyUpdate
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.result.map
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.presentation.community.BlockedContentFilter
import com.a32b.plant.presentation.community.CommunityConstants
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CommunityListUiState(
    // 필터 시트의 태그: 대분류 10개 (#893). Firestore Tags를 읽지 않는다
    val tags: List<Tag> = TagCategory.ALL,
    val selected: List<Tag> = emptyList(),      // 목록 조회에 반영된 태그
    val isTagSheetShown: Boolean = false,
    // 태그 선택 창에서 고르는 중인 태그 (#838). 창에는 이 값을 그리고, 창을 닫을 때 selected와 다르면 한 번에 반영한다
    val sheetSelected: List<Tag> = emptyList(),
    val isSharedShown: Boolean = false,
    val posts: List<Post> = emptyList(),
    val cursor: Long? = null,
    val hasMore: Boolean = true,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val hasLoadedOnce: Boolean = false,  // LoadableScreen(최초) ↔ InlineLoadingIndicator(필터 변경) 분기용
    val searchResults: List<Post> = emptyList(),  // 검색 전체 로드 결과. 검색어를 지워도 다음 검색에 다시 쓰도록 남긴다 (#837)
    val isSearchLoading: Boolean = false,           // 검색 로딩 중 (검색어 입력 순간부터 — 디바운스 포함, #827. 검색 중 필터 변경 순간부터, #834)
    val suppressLoadMore: Boolean = false,          // refresh 후 ScrollToTop 완료 전까지 loadMore 차단
    // 차단 목록을 한 번도 받지 못하고 실패함 (#873) — 차단한 사용자의 글을 가릴 수 없으므로 글 대신 실패 안내를 보여 준다
    val isBlockedUsersFailed: Boolean = false,
    // 차단 목록을 다시 불러오는 중. 결과가 올 때까지 isBlockedUsersFailed도 true로 두어 글을 계속 가린다
    val isBlockedUsersRetrying: Boolean = false
) {
    // 목록 맨 아래 로딩 표시 항목을 보여 주는지 — 목록과 하단 도달 감지(배치 반영 여부 판단)가 같은 기준을 쓰도록 한 곳에 둔다.
    // 검색 중에는 보여 주지 않는다 (#835) — 검색은 글 전체를 받아 다음 페이지와 관계없고, 결과를 기다리는 동안 가운데 표시와 함께 보인다
    fun showsLoadingIndicator(searchQuery: String): Boolean =
        searchQuery.isBlank() && hasMore && isLoadingMore && posts.isNotEmpty()

    // 페이지를 불러오는 중이라 목록이 비어 있어도 빈 목록 문구를 미루는지.
    // 검색 중에는 다음 페이지(#835)도, 필터 변경으로 다시 불러오는 첫 페이지(#966)도 기다리지 않는다
    // — 기다리면 결과가 없을 때 그동안 아무것도 보이지 않는다
    fun isWaitingForPage(searchQuery: String): Boolean =
        searchQuery.isBlank() && isLoadingMore
}

/** 화면에 표시할 글과 그 글을 거른 검색어. 함께 보내야 화면이 새 결과가 목록에 들어가는 때에 맞춰 맨 위로 옮길 수 있다 (#837) */
data class FilteredPosts(
    val query: String = "",
    val posts: List<Post> = emptyList()
)

sealed class CommunityListEvent {
    data class ShowToast(val message: String) : CommunityListEvent()
    object ScrollToTop : CommunityListEvent()
}

@HiltViewModel
class CommunityListViewModel @Inject constructor(
    private val repository: CommunityRepository,
    private val postUpdateObserver: PostUpdateObserver,
    private val observeBlockedUsersUseCase: ObserveBlockedUsersUseCase,
    private val deviceClock: DeviceClock
) : BaseViewModel() {

    private val _uiState = MutableStateFlow(CommunityListUiState())
    val uiState = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _events = Channel<CommunityListEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    // 차단한 사용자 uid (#660). null = 아직 차단 목록을 받지 못함 (첫 로드에서 차단한 글이 잠깐 보이지 않게 기다리는 데 사용)
    // posts·searchResults에는 차단한 사용자 글도 그대로 두고 화면에 보낼 때(filteredPosts)만 뺀다
    // → 커서·silentRefresh() 재조회 개수가 서버 페이지와 그대로 맞고, 차단·해제가 다시 불러오지 않아도 바로 반영된다
    // 실패(Failure)면 누구를 차단했는지 알 수 없으므로 글을 하나도 보내지 않는다 (#873)
    private val _blockedUids = MutableStateFlow<Result<Set<String>>?>(null)
    private val blockedUids: Set<String> get() = _blockedUids.value?.getOrNull().orEmpty()
    private var blockedUsersJob: Job? = null

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null
    private var searchJob: Job? = null

    // 검색 조회에 쓰는 필터. 태그는 고른 순서와 관계없이 같은 글을 받으므로 Set으로 비교한다
    private data class SearchCondition(val tagIds: Set<String>, val sharedOnly: Boolean)
    private class SearchRequest(val condition: SearchCondition, val sentAtMs: Long)

    // 검색어만 바뀌었을 때 응답을 다시 써도 되는 검색 요청 (#837) — 응답을 기다리는 중이거나 searchResults로 받아 둔 것.
    // null이면 다시 쓸 수 없어 다음 검색어 변경 때 새로 받는다. 화면에 보이는 searchResults는 null이 되어도 그대로 둔다
    private var reusableSearch: SearchRequest? = null

    // 검색 응답을 기다리는 동안 온 글 삭제·수정 (#837). 응답에 빠졌을 수 있어 받은 뒤 다시 적용한다 — 지운 글이 되살아나지 않게 한다
    private val changesDuringSearch = mutableListOf<(List<Post>) -> List<Post>>()

    // postId → 로컬 패치가 적용된 시각. TTL(LOCAL_PATCH_PROTECTION_WINDOW_MS) 내에는
    // silentRefresh()·검색의 서버 응답이 이 패치를 덮어쓰지 않도록 보호하는 데 사용.
    // 쓰기(패치)와 읽기(쿼리) 중 어느 쪽이 서버에 먼저 반영됐는지는 클라이언트에서 판별할 수 없으므로
    // queryStartedAt과의 선후 비교 없이 순수 TTL로만 판단한다
    private val recentLocalPatches = mutableMapOf<String, Long>()
    // 마지막으로 서버와 완전히 동기화된(= posts를 서버 응답으로 통째로 교체한) 시각
    private var lastSyncedAt = 0L
    // 상세·글 수정·내 활동 화면에서의 상호작용(PostUpdate)이나 새 글 등록·글 삭제가 올 때마다 1씩 올리는 번호 (#971).
    // 조회는 시작할 때의 번호를 기억했다가 성공하면 그 번호까지만 반영된 것으로 둔다(syncedChangeVersion) — 조회 중에 온 변경은
    // 응답에 빠졌을 수 있어 남기고, 조회가 실패하거나 취소되면 번호가 그대로라 다음 복귀 때 다시 조회한다
    private var changeVersion = 0L
    private var syncedChangeVersion = 0L
    // 마지막으로 새 글을 등록한 변경의 번호 — 아직 반영되지 않았으면 silentRefresh()가 성공한 뒤 맨 위로 스크롤해 새 글을 보여 준다 (#669).
    // 목록은 postId를 key로 스크롤 위치를 유지하므로, 스크롤하지 않으면 새 글이 기존 첫 글 위(화면 밖)에 들어간다
    private var lastCreatedChangeVersion = 0L
    // 조용한 새로고침과 그 시작 번호 — 진행 중에 다시 복귀했을 때, 시작한 뒤 변경이 없었으면 같은 조회를 다시 시작하지 않는 데 사용
    private var silentRefreshJob: Job? = null
    private var silentRefreshChangeVersion = 0L
    // 지금 필터의 첫 페이지를 받은 적이 있는지 (#971) — "원래 글이 없음"(true)과 "받지 못해 비어 있음"(false)을 구분한다
    private var hasLoadedCurrentFilter = false

    companion object {
        private const val PAGE_SIZE = CommunityConstants.POST_PAGE_SIZE
        // 로컬 패치 보호 유지 시간 — 디바운스(500ms) + 서버 쓰기 왕복을 넉넉히 덮는 안전 마진.
        // 실패한 커밋까지 영구히 보호하지 않도록 TTL로만 동작 (시간이 지나면 서버 값을 다시 신뢰)
        private const val LOCAL_PATCH_PROTECTION_WINDOW_MS = 5_000L
        // 상호작용이 전혀 없어도, 다른 사용자의 변경사항을 놓치지 않기 위한 최소 백그라운드 재동기화 주기
        private const val BACKGROUND_RESYNC_INTERVAL_MS = 60_000L
        // 첫 로드에서 차단 목록을 기다리는 최대 시간 — 보통 기기 캐시에서 바로 오고, 못 받아도 도착하면 그때 숨겨진다
        private const val BLOCKED_USERS_WAIT_MS = 2_000L
        // 검색 요청 디바운스 (검색어 입력·검색 중 필터 변경)
        private const val SEARCH_DEBOUNCE_MS = 300L
        // 받아 둔 검색 결과를 다시 쓰는 시간 (#837) — 지난 뒤 검색어를 바꾸면 새로 받아 다른 사용자의 새 글도 나오게 한다. 목록 재동기화 주기와 같은 기준
        private const val SEARCH_REUSE_WINDOW_MS = BACKGROUND_RESYNC_INTERVAL_MS
    }

    init {
        observeBlockedUsers()
        loadInitial()
        observePostUpdates()
        observePostCreated()
        observePostDeleted()
    }

    // 차단·해제는 화면에 보낼 때 다시 거르므로(filteredPosts) 목록을 다시 불러오지 않는다.
    // 상세 화면에서 차단해 지금 불러온 글이 전부 숨겨지면 화면 하단 도달 신호가 오지 않으므로 다음 페이지를 직접 부른다
    private fun observeBlockedUsers() {
        blockedUsersJob?.cancel()
        blockedUsersJob = viewModelScope.launch {
            observeBlockedUsersUseCase().collect { result ->
                _blockedUids.value = result.map { users -> users.map { it.uid }.toSet() }
                _uiState.update {
                    it.copy(isBlockedUsersFailed = result is Result.Failure, isBlockedUsersRetrying = false)
                }
                val state = _uiState.value
                if (state.hasLoadedOnce && !state.isLoadingMore && !state.isRefreshing &&
                    BlockedContentFilter.needsNextPage(state.posts, state.hasMore, blockedUids)
                ) {
                    loadMore()
                }
            }
        }
    }

    /** 차단 목록을 다시 불러온다 (#873). 첫 페이지도 받지 못한 상태면 함께 다시 받는다 */
    fun retryBlockedUsers() {
        val state = _uiState.value
        if (!state.isBlockedUsersFailed || state.isBlockedUsersRetrying) return
        _uiState.update { it.copy(isBlockedUsersRetrying = true) }
        observeBlockedUsers()
        if (!hasLoadedCurrentFilter && !state.isLoadingMore) loadInitial()
    }

    // 방금 받은 페이지가 전부 차단한 사용자 글이면 다음 페이지를 이어서 부른다 (#660).
    // 다음 페이지도 전부 숨겨지면 다시 여기로 와서 끝(hasMore = false)까지 이어지고, 끝이면 빈 목록 안내가 보인다.
    // 실패하면 이어 부르지 않는다 (hasMore는 true로 남고, 빈 목록 안내에서 당겨서 새로고침으로 다시 시도할 수 있다)
    // 메인에서 부른다: loadMore()를 부르는 곳이 모두 메인이 되어, 필터 변경(loadInitial)이 첫 페이지를 불러오는 동안(isLoadingMore = true) 도착한 예전 호출은 거절된다
    private fun loadMoreIfPageHidden(pageItems: List<Post>, hasMore: Boolean) {
        viewModelScope.launch {
            if (BlockedContentFilter.needsNextPage(pageItems, hasMore, blockedUids)) loadMore()
        }
    }

    // 삭제한 글을 바로 빼서, 재조회를 건너뛰는 60초 안의 복귀에서도 남지 않게 한다 (#712).
    // 검색·필터 조건은 건드리지 않고 그 글만 뺀다. 다음 복귀 때 silentRefresh()로 커서·hasMore를 서버 값으로 맞춘다
    // (silentRefresh()는 남은 글 수만큼 다시 받으므로, 빈자리는 남은 글이 한 페이지 미만일 때만 채워지고 그 밖에는 loadMore()가 이어 받는다)
    private fun observePostDeleted() {
        viewModelScope.launch {
            postUpdateObserver.postDeleted.collect { postId ->
                recentLocalPatches.remove(postId)
                changeVersion++
                _uiState.update { state -> state.copy(posts = state.posts.filterNot { it.postId == postId }) }
                changeSearchResults { posts -> posts.filterNot { it.postId == postId } }
            }
        }
    }

    // 새 글은 목록에 없어 로컬 패치할 수 없으므로, 다음 화면 복귀 때 silentRefresh()로 다시 불러오게 한다 (#669)
    private fun observePostCreated() {
        viewModelScope.launch {
            postUpdateObserver.postCreated.collect {
                changeVersion++
                lastCreatedChangeVersion = changeVersion
                reusableSearch = null   // 받아 둔 검색 결과에도 새 글이 없다 (#837)
            }
        }
    }

    // 상세·글 수정·내 활동 화면에서의 상호작용 결과를 목록 화면에 즉시 반영 (서버 재조회 없이 로컬 패치)
    private fun observePostUpdates() {
        viewModelScope.launch {
            postUpdateObserver.event.collect { update ->
                val now = System.currentTimeMillis()
                recentLocalPatches[update.postId] = now
                // 만료된 기록 정리 — map이 무한정 커지는 것 방지
                recentLocalPatches.entries.removeAll { now - it.value >= LOCAL_PATCH_PROTECTION_WINDOW_MS }
                changeVersion++

                // 검색 결과의 태그 조건. 다시 쓸 수 있는 검색이 없으면 지금 필터로 본다 — 화면에 보이는 결과는 지금 필터로 받은 것이고,
                // 보이지 않는 결과는 다음 검색 때 비운다
                val searchTagIds = reusableSearch?.condition?.tagIds ?: _uiState.value.searchCondition().tagIds
                val editedTag = update.tag
                val matchesSearchTags = editedTag == null || searchTagIds.isEmpty() || editedTag.id in searchTagIds
                // 태그를 고쳐 조건에 새로 맞게 된 글은 받아 둔 결과에 없으므로 다음 검색어 변경 때 다시 받는다 (#837)
                if (editedTag != null && searchTagIds.isNotEmpty() && matchesSearchTags &&
                    _uiState.value.searchResults.none { it.postId == update.postId }
                ) {
                    reusableSearch = null
                }

                _uiState.update { state ->
                    state.copy(
                        posts = state.posts.map { post ->
                            if (post.postId == update.postId) post.applyUpdate(update) else post
                        }
                    )
                }
                // 태그를 고쳐 검색 조건에 맞지 않게 된 글은 뺀다 (#837)
                changeSearchResults { posts ->
                    posts.mapNotNull { post ->
                        when {
                            post.postId != update.postId -> post
                            matchesSearchTags -> post.applyUpdate(update)
                            else -> null
                        }
                    }
                }
            }
        }
    }

    // 글 변경을 검색 결과에 반영한다. 응답을 기다리는 중이면 응답에도 다시 적용하도록 남긴다 (#837)
    private fun changeSearchResults(change: (List<Post>) -> List<Post>) {
        if (searchJob?.isActive == true) changesDuringSearch += change
        dropReusableSearchIfInFlight()
        _uiState.update { it.copy(searchResults = change(it.searchResults)) }
    }

    // silentRefresh()·검색 응답용: TTL 내에 로컬 패치가 적용된 post는 서버의 오래된 응답으로 덮어쓰지 않고 현재 값을 유지
    private fun mergeWithLocalPatches(serverPosts: List<Post>, currentPosts: List<Post>): List<Post> {
        val now = System.currentTimeMillis()
        return serverPosts.map { serverPost ->
            val patchedAt = recentLocalPatches[serverPost.postId]
            val isProtected = patchedAt != null && now - patchedAt < LOCAL_PATCH_PROTECTION_WINDOW_MS
            if (isProtected) {
                currentPosts.find { it.postId == serverPost.postId } ?: serverPost
            } else {
                serverPost
            }
        }
    }

    // 첫 페이지부터 받은 응답으로 목록을 바꿀 때 호출. [version]은 그 조회를 시작할 때의 changeVersion
    private fun markSynced(version: Long) {
        lastSyncedAt = System.currentTimeMillis()
        syncedChangeVersion = version
        hasLoadedCurrentFilter = true
    }

    // 필터 상태 기반으로 첫 페이지부터 새로 가져온다
    private fun loadInitial() {
        loadJob?.cancel()
        loadMoreJob?.cancel()
        hasLoadedCurrentFilter = false
        val changeVersionAtStart = changeVersion
        // 코루틴을 띄우기 전에 바꾼다 (#660) — 그 사이에 loadMore()가 예전 상태로 시작해 첫 페이지를 두 번 붙이지 않게 하고,
        // 위에서 취소한 refresh()가 isRefreshing = true를 남기지 않게 함께 되돌린다
        _uiState.update {
            it.copy(isLoadingMore = true, isRefreshing = false, cursor = null, hasMore = true, posts = emptyList())
        }
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            val state = _uiState.value
            // withTimeoutOrNull: 오프라인 + 캐시 없을 때 Firestore가 무한 대기하는 현상 방지
            val pageResult = withTimeoutOrNull(10_000L) {
                repository.loadPostPage(
                    cursor = null,
                    pageSize = PAGE_SIZE,
                    tagIds = state.selected.map { it.id },
                    sharedOnly = state.isSharedShown
                )
            } ?: Result.Failure(AppError.Network())

            // 차단 목록을 받기 전에 글을 보여 주면 차단한 사용자 글이 잠깐 보였다 사라지므로 잠시 기다린다
            withTimeoutOrNull(BLOCKED_USERS_WAIT_MS) { _blockedUids.filterNotNull().first() }

            pageResult.onSuccess { page ->
                markSynced(changeVersionAtStart)
                _uiState.update {
                    it.copy(
                        posts = page.items,
                        cursor = page.nextCursor,
                        hasMore = page.hasMore,
                        isLoadingMore = false,
                        hasLoadedOnce = true
                    )
                }
                loadMoreIfPageHidden(page.items, page.hasMore)
            }.onFailure { e ->
                Log.e("CommunityListVM", "loadInitial 실패: ${e.message}", e)
                _uiState.update { it.copy(isLoadingMore = false, hasMore = false, hasLoadedOnce = true) }
                _events.trySend(CommunityListEvent.ShowToast(e.message ?: "게시글 목록을 불러오지 못했어요."))
            }

            loaded() // BaseViewModel: 스플래시 종료 (성공/실패 모두 최초 시도 후 종료)
        }
    }

    // 스크롤로 하단 도달 시 호출. 이미 로딩 중이거나 hasMore=false면 무시
    fun loadMore() {
        // 확인과 isLoadingMore = true를 update 한 번으로 한다 — 하단 감지·차단 목록 변경·빈 페이지 이어 부르기가 이어서 불러도
        // 하나만 시작해 같은 페이지를 두 번 붙이지 않는다 (같은 postId가 두 번 생기면 목록 key가 겹쳐 앱이 종료됨, #660)
        var started = false
        _uiState.update { state ->
            started = !(state.isLoadingMore || state.isRefreshing || !state.hasMore)
            if (started) state.copy(isLoadingMore = true) else state
        }
        if (!started) return

        loadMoreJob = viewModelScope.launch(Dispatchers.IO) {
            val curState = _uiState.value

            val pageResult = withTimeoutOrNull(10_000L) {
                repository.loadPostPage(
                    cursor = curState.cursor,
                    pageSize = PAGE_SIZE,
                    tagIds = curState.selected.map { it.id },
                    sharedOnly = curState.isSharedShown
                )
            } ?: Result.Failure(AppError.Network())

            pageResult.onSuccess { page ->
                _uiState.update {
                    it.copy(
                        // 취소가 늦게 닿은 이전 요청 등으로 이미 있는 글이 다시 오면 빼서, 목록 key가 겹치지 않게 한다 (#660)
                        posts = (it.posts + page.items).distinctBy { post -> post.postId },
                        cursor = page.nextCursor,
                        hasMore = page.hasMore,
                        isLoadingMore = false
                    )
                }
                loadMoreIfPageHidden(page.items, page.hasMore)
            }.onFailure { e ->
                Log.e("CommunityListVM", "loadMore 실패: ${e.message}", e)
                _uiState.update { it.copy(isLoadingMore = false) }
                // hasMore는 true 유지 → 사용자가 다시 스크롤해 재시도 가능 (화면을 채우지 못하는 짧은 목록은 당겨서 새로고침으로)
            }
        }
    }

    // Pull-to-refresh: 필터 유지, 첫 페이지부터 재수신. 검색 중이면 검색 결과도 다시 받고, 둘 다 끝날 때까지 새로고침 표시를 둔다 (목록 응답 뒤 검색을 기다리는 시간은 최대 10초, #837)
    fun refresh() {
        // 확인과 isRefreshing = true를 update 한 번으로 하고, 코루틴을 띄우기 전에 바꾼다 — 그 사이에 loadMore()가 시작되지 않게 한다 (#660).
        // 아래에서 취소하는 loadMore가 isLoadingMore = true를 남길 수 있으므로 되돌린다.
        // 단 글이 비어 있으면(필터 재조회 중) 그대로 둬, 새로고침이 끝날 때까지 로딩 표시 대신 "글 없음"이 보이지 않게 한다
        var started = false
        _uiState.update { state ->
            started = !state.isRefreshing
            if (started) state.copy(isRefreshing = true, isLoadingMore = state.posts.isEmpty() && state.isLoadingMore) else state
        }
        if (!started) return
        loadJob?.cancel()
        loadMoreJob?.cancel()
        val changeVersionAtStart = changeVersion
        val searchRefreshJob = refreshSearchResults()
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            val state = _uiState.value

            val pageResult = withTimeoutOrNull(10_000L) {
                repository.loadPostPage(
                    cursor = null,
                    pageSize = PAGE_SIZE,
                    tagIds = state.selected.map { it.id },
                    sharedOnly = state.isSharedShown
                )
            } ?: Result.Failure(AppError.Network())

            // 목록은 검색을 기다리지 않고 바로 반영한다 (#837) — 들고 있으면 기다리는 사이의 삭제·수정을 예전 응답으로 덮는다.
            // 새로고침 표시는 아래에서 끝내므로 그동안 loadMore()는 isRefreshing으로 막힌다
            pageResult.onSuccess { page ->
                markSynced(changeVersionAtStart)
                _uiState.update { it.copy(posts = page.items, cursor = page.nextCursor, hasMore = page.hasMore) }
            }

            // 검색 조회가 늦어져도 새로고침 표시가 계속 남지 않게 기다리는 시간을 제한한다 (검색 조회는 계속된다)
            searchRefreshJob?.let { withTimeoutOrNull(10_000L) { it.join() } }

            pageResult.onSuccess { page ->
                // suppressLoadMore는 ScrollToTop과 함께 켠다 — 먼저 켜 두면 기다리는 중 필터 변경으로 취소됐을 때 풀리지 않는다
                _uiState.update { it.copy(isRefreshing = false, isLoadingMore = false, suppressLoadMore = true) }
                _events.trySend(CommunityListEvent.ScrollToTop)
                loadMoreIfPageHidden(page.items, page.hasMore)
            }.onFailure { e ->
                Log.e("CommunityListVM", "refresh 실패: ${e.message}", e)
                _uiState.update { it.copy(isRefreshing = false, isLoadingMore = false) }
                _events.trySend(CommunityListEvent.ShowToast(e.message ?: "새로고침에 실패했어요."))
            }
        }
    }

    // "태그" 버튼: 창을 열면 반영된 태그에서 고르기 시작하고, 열려 있으면 닫으면서 반영한다 (#838)
    fun onIsTagSheetShownChange() {
        if (_uiState.value.isTagSheetShown) {
            closeTagSheet()
        } else {
            _uiState.update { it.copy(isTagSheetShown = true, sheetSelected = it.selected) }
        }
    }

    // 창에서 태그를 누름 → 고르는 중인 태그만 바꾸고 조회하지 않는다 (#838).
    // 누를 때마다 조회하면 페이지 조회가 매번 나가고, 검색어가 있으면 검색 조회도 디바운스(300ms)보다 천천히 누를 때마다 나간다
    fun onSheetSelectedChange(tags: List<Tag>) {
        _uiState.update { if (it.isTagSheetShown) it.copy(sheetSelected = tags) else it }
    }

    // 창 닫기 ("태그" 버튼·창 바깥·시스템 뒤로가기) → 고른 태그를 한 번에 반영한다 (#838).
    // 반영된 태그(selected)와 같으면(순서는 보지 않음) 조회하지 않는다. 보통은 열 때의 태그이고,
    // 창이 열린 채 공유글 스위치·검색어·"전체 선택 해제"로 반영됐으면 그때 반영된 태그가 기준이다
    fun closeTagSheet() {
        if (!_uiState.value.isTagSheetShown) return
        val changed = takeSheetSelected()
        _uiState.update { it.copy(isTagSheetShown = false) }
        if (changed) {
            loadInitial()
            searchAgainIfQueryEntered()
        }
    }

    // "전체 선택 해제" → 창이 열려 있으면 창의 선택도 비우고 바로 반영한다 (창은 그대로 둔다, #838).
    // 이미 반영된 태그가 없으면 조회하지 않는다
    fun onClearSelectedClick() {
        val hadSelected = _uiState.value.selected.isNotEmpty()
        _uiState.update { it.copy(selected = emptyList(), sheetSelected = emptyList()) }
        if (hadSelected) {
            loadInitial()
            searchAgainIfQueryEntered()
        }
    }

    // 창이 열려 있고 고르는 중인 태그가 반영된 태그와 다르면(순서는 보지 않음) 반영된 태그로 옮긴다. 옮겼으면 true.
    // 대분류는 10개라 모두 골라도 Firestore whereIn 한도(30개) 안이다 (#893, 예전에는 10개 넘게 고르면 거절)
    private fun takeSheetSelected(): Boolean {
        var changed = false
        _uiState.update { state ->
            changed = state.isTagSheetShown &&
                state.sheetSelected.map { it.id }.toSet() != state.selected.map { it.id }.toSet()
            if (changed) state.copy(selected = state.sheetSelected) else state
        }
        return changed
    }

    // 공유글 스위치 토글 → 서버 재쿼리. 태그 선택 창이 열려 있으면 고르는 중인 태그도 함께 반영해 조회를 한 번으로 묶는다 (#838)
    fun onSharedShownChange() {
        takeSheetSelected()
        _uiState.update { it.copy(isSharedShown = !it.isSharedShown) }
        loadInitial()
        searchAgainIfQueryEntered()
    }

    // 검색어 변경: 비어있으면 페이지네이션 모드 복귀, 있으면 300ms 디바운스 후 전체 로드.
    // 같은 필터로 받아 둔 결과가 있거나 그 응답을 기다리는 중이면 다시 요청하지 않는다 (#837) — filteredPosts가 새 검색어로 거른다
    // 태그 선택 창이 열려 있고 고르는 중인 태그가 바뀌었으면 함께 반영한다 (#838) — 검색은 아래에서 새 태그로 한 번만 요청한다
    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        if (takeSheetSelected()) loadInitial()

        if (query.isBlank()) {
            // 검색 모드 해제 → 기존 페이지네이션 목록으로 복귀. 받아 둔 결과는 다음 검색에 다시 쓰도록 남긴다 (#837)
            dropReusableSearchIfInFlight()
            searchJob?.cancel()
            _uiState.update { it.copy(isSearchLoading = false) }
            return
        }

        if (!canReuseSearch()) startSearch()
    }

    // 필터를 바꾸면 검색 결과도 새 필터로 다시 받는다 (#834). 검색 결과는 검색을 시작할 때의 필터로 받아 두기 때문에,
    // 다시 받지 않으면 이전 필터의 결과가 남는다
    private fun searchAgainIfQueryEntered() {
        if (_searchQuery.value.isNotBlank()) startSearch()
    }

    private fun CommunityListUiState.searchCondition() =
        SearchCondition(tagIds = selected.map { it.id }.toSet(), sharedOnly = isSharedShown)

    // 받아 둔(또는 응답을 기다리는) 검색이 지금 필터와 같은 조건이고 유효 시간 안인지 (#837)
    private fun canReuseSearch(): Boolean {
        val search = reusableSearch ?: return false
        return search.condition == _uiState.value.searchCondition() &&
            deviceClock.elapsedMs() - search.sentAtMs < SEARCH_REUSE_WINDOW_MS
    }

    // 검색 응답을 기다리는 중이면 그 응답을 다시 쓰지 않게 한다 (#837). 응답은 오면 보여 주지만,
    // 기다리는 사이의 변경이 빠졌을 수 있다. 이미 받아 둔 결과에는 변경을 직접 반영하므로 그대로 다시 쓴다
    private fun dropReusableSearchIfInFlight() {
        if (searchJob?.isActive == true) reusableSearch = null
    }

    // 지금 필터(selected·isSharedShown)로 검색 전체 목록을 받는다.
    // 검색어 입력·필터 변경 모두 디바운스 뒤에 요청해, 디바운스 안에 연달아 바꾸면 마지막 것만 요청한다 (#834).
    // 코루틴을 취소해도 이미 보낸 Firestore 조회는 취소되지 않으므로(읽기 비용이 나감), 보내기 전에 거른다.
    // 앞서 시작한 검색은 취소해, 늦게 도착한 이전 필터의 결과가 들어오지 않게 한다
    private fun startSearch() {
        searchJob?.cancel()
        reusableSearch = null

        // 시작 즉시 이전 결과를 비우고 로딩으로 둔다 (#827). 로딩 표시에 덮개가 없어, 남겨 두면 새 결과가 올 때까지
        // 예전에 받은 글을 새 검색어로 거른 목록이 보였다가 바뀌고, 첫 검색이면 디바운스 동안 "결과 없음"이 보인다
        _uiState.update { it.copy(searchResults = emptyList(), isSearchLoading = true) }

        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(SEARCH_DEBOUNCE_MS) // 타이핑·필터 연타 중 불필요한 요청 방지
            loadSearchResults()
        }
    }

    // 당겨서 새로고침: 검색 중이면 검색 결과도 다시 받는다 (#837). 이미 받는 중이면 그 요청을 기다린다.
    // 새로고침 표시가 따로 보이므로 보이던 결과는 비우지 않는다 — 실패해도 그대로 남는다.
    // 검색 중이 아니면 받아 둔 결과를 버려 다음 검색 때 새로 받게 한다
    private fun refreshSearchResults(): Job? {
        val inFlightJob = searchJob?.takeIf { it.isActive }
        if (inFlightJob != null) return inFlightJob
        reusableSearch = null
        if (_searchQuery.value.isBlank()) return null
        return viewModelScope.launch { loadSearchResults() }.also { searchJob = it }
    }

    private suspend fun loadSearchResults() {
        val state = _uiState.value
        changesDuringSearch.clear()
        // 방금 바꾼 좋아요·수정 등은 서버에 아직 저장되지 않아 응답에 빠질 수 있으므로 다시 쓰지 않는다 (#837)
        val now = System.currentTimeMillis()
        val hasRecentPatch = recentLocalPatches.values.any { now - it < LOCAL_PATCH_PROTECTION_WINDOW_MS }
        reusableSearch =
            if (hasRecentPatch) null else SearchRequest(state.searchCondition(), deviceClock.elapsedMs())

        repository.getAllPosts(
            tagIds = state.selected.map { it.id },
            sharedOnly = state.isSharedShown
        ).onSuccess { result ->
            // 오프라인이면 기기에 저장된 글만 올 수 있어, 연결된 뒤에는 다시 받게 한다 (#837)
            if (result.isFromCache) reusableSearch = null
            _uiState.update { current ->
                val merged = mergeWithLocalPatches(result.posts, current.searchResults)
                current.copy(
                    searchResults = changesDuringSearch.fold(merged) { posts, change -> change(posts) },
                    isSearchLoading = false
                )
            }
        }.onFailure { e ->
            reusableSearch = null
            Log.e("CommunityListVM", "검색 실패: ${e.message}", e)
            _uiState.update { it.copy(isSearchLoading = false) }
            _events.trySend(CommunityListEvent.ShowToast(e.message ?: "검색에 실패했어요."))
        }
    }

    // ScrollToTop 애니메이션 완료 후 Screen에서 호출 → loadMore 차단 해제
    fun clearSuppressLoadMore() {
        _uiState.update { it.copy(suppressLoadMore = false) }
    }

    // 화면 복귀(Resume) 시 호출 — 초기 로딩 전에는 무시
    // 목록에 반영하지 못한 변경(상세·글 수정·내 활동 화면에서의 상호작용, 새 글 등록·글 삭제)이 없다면 불필요한 재조회를 생략.
    // 조용한 새로고침이 진행 중이고 그 시작 뒤 새 변경이 없을 때도 생략한다 (#971)
    // 단, 다른 사용자의 변경사항을 영원히 놓치지 않도록 일정 주기(BACKGROUND_RESYNC_INTERVAL_MS)마다는 강제로 재동기화
    // 첫 페이지를 받지 못한 채 끝났으면(실패) 위 조건과 관계없이 다시 받는다 (#971) — 그대로 두면 글이 있어도 "글 없음"이 남는다
    fun refreshOnResume() {
        val state = _uiState.value
        if (!state.hasLoadedOnce) return
        // 차단 목록 실패 상태로 다른 화면에 갔다 오면 다시 불러온다 (상세에서 먼저 복구됐으면 그 목록을 바로 받는다, #873)
        retryBlockedUsers()
        val dueForBackgroundSync = System.currentTimeMillis() - lastSyncedAt >= BACKGROUND_RESYNC_INTERVAL_MS
        val coveredVersion =
            if (silentRefreshJob?.isActive == true) silentRefreshChangeVersion else syncedChangeVersion
        val hasMissedChange = changeVersion > coveredVersion
        val firstPageFailed = !hasLoadedCurrentFilter && !state.isLoadingMore
        if (hasMissedChange || dueForBackgroundSync || firstPageFailed) {
            silentRefresh()
        }
    }

    // PullToRefresh 인디케이터 없이 백그라운드로 조용히 갱신 (화면 복귀 전용)
    private fun silentRefresh() {
        val stateOnResume = _uiState.value
        if (stateOnResume.isRefreshing) return
        // 필터 변경 등으로 글을 비운 채 첫 페이지를 받는 중이면 조용히 갱신할 목록이 없다 → 첫 페이지 조회를 다시 시작한다 (#968).
        // 아래의 조용한 갱신으로 이어지면 로딩 표시가 꺼져, 다시 받는 동안 "글 없음"이 보이고 실패해도 안내가 없다.
        // 받던 조회를 그대로 기다리지 않는 이유: 나간 사이 쓴 글이 빠진 응답일 수 있다.
        // 첫 페이지 조회가 실패해 비어 있을 때도 같다 (#971). 원래 글이 없는 필터는 받은 적이 있으므로 아래에서 조용히 갱신한다
        if (stateOnResume.posts.isEmpty() && (stateOnResume.isLoadingMore || !hasLoadedCurrentFilter)) {
            loadInitial()
            return
        }
        loadJob?.cancel()
        loadMoreJob?.cancel()
        // loadMoreJob 취소 시 코루틴이 CancellationException으로 종료되어 onFailure가 실행되지 않음
        // → isLoadingMore=true가 고착될 수 있으므로 명시적으로 초기화
        _uiState.update { it.copy(isLoadingMore = false) }
        val changeVersionAtStart = changeVersion
        val scrollToTopAfterSync = lastCreatedChangeVersion > syncedChangeVersion
        silentRefreshChangeVersion = changeVersionAtStart
        val job = viewModelScope.launch(Dispatchers.IO) {
            val state = _uiState.value
            // 현재 로드된 게시글 수만큼 재로드해 스크롤 위치와 목록을 보존
            val refreshSize = maxOf(state.posts.size, PAGE_SIZE)
            val pageResult = withTimeoutOrNull(10_000L) {
                repository.loadPostPage(
                    cursor = null,
                    pageSize = refreshSize,
                    tagIds = state.selected.map { it.id },
                    sharedOnly = state.isSharedShown
                )
            }

            // 타임아웃(null)·실패면 아무것도 바꾸지 않는다 → 반영하지 못한 변경이나 지난 동기화 시각이 그대로 남아 다음 ON_RESUME에서 재시도한다
            pageResult?.onSuccess { page ->
                markSynced(changeVersionAtStart)
                _uiState.update { current ->
                    current.copy(
                        posts = mergeWithLocalPatches(page.items, current.posts),
                        cursor = page.nextCursor,
                        hasMore = page.hasMore
                    )
                }
                if (scrollToTopAfterSync) _events.trySend(CommunityListEvent.ScrollToTop)
                loadMoreIfPageHidden(page.items, page.hasMore)
            }
        }
        loadJob = job
        silentRefreshJob = job
    }

    // 화면에 표시할 리스트 — 차단한 사용자 글은 두 경우 모두 뺀다 (#660)
    // 검색어 없음 → 페이지네이션 posts 그대로
    // 검색어 있음 → 전체 로드된 searchResults에서 contains 필터 (블라인드 게시글은 숨겨진 제목/본문으로 매칭되지 않도록 제외)
    val filteredPosts = combine(
        _uiState,
        _searchQuery,
        _blockedUids
    ) { state, query, blocked ->
        if (blocked is Result.Failure) return@combine FilteredPosts(query = query)
        val blockedUids = blocked?.getOrNull().orEmpty()
        val posts = if (query.isBlank()) {
            BlockedContentFilter.visiblePosts(state.posts, blockedUids)
        } else {
            BlockedContentFilter.visiblePosts(state.searchResults, blockedUids).filter { post ->
                !post.isBlind && (
                    post.title.contains(query, ignoreCase = true) ||
                        (post.content?.contains(query, ignoreCase = true) ?: false)
                )
            }
        }
        FilteredPosts(query = query, posts = posts)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = FilteredPosts()
    )
}
