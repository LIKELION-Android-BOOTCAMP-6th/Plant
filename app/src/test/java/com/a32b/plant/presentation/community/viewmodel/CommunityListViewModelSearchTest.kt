package com.a32b.plant.presentation.community.viewmodel

import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.community.PostUpdate
import com.a32b.plant.domain.community.PostUpdateObserver
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.BlockedUser
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
import com.a32b.plant.domain.model.PostPage
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.fake.FakeBlockRepository
import com.a32b.plant.fake.FakeCommunityRepository
import com.a32b.plant.fake.FakeCommunityRepository.AllPostsRequest
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 커뮤니티 검색의 상태 순서를 확인한다 (#827).
 * 로딩 표시에 덮개가 없으므로, 검색어를 바꾸는 순간부터 새 결과가 올 때까지 이전 결과가 상태에 남지 않아야 한다
 * (남으면 화면에 이전 결과가 보이고, 첫 검색이면 디바운스 동안 "결과 없음"이 보인다).
 * 검색어가 있을 때 태그·공유글 필터를 바꾸면 새 필터로 다시 검색하는지도 확인한다 (#834).
 *
 * 첫 페이지 조회(Dispatchers.IO, 필터 변경 시의 재조회 포함)는 검색 상태(searchResults·isSearchLoading)를 건드리지 않으므로 응답하지 않게 막아 둔다.
 * 응답하면 성공 처리에서 android.util.Log를 불러 JVM 테스트가 실패한다.
 * 같은 이유(Log.e)로 검색 실패 경로는 여기서 확인하지 않는다 — 실패 시 처리(isSearchLoading = false + 안내)는 이번에 바꾸지 않았다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityListViewModelSearchTest {

    @Test
    fun `검색어를 입력하면 디바운스 전부터 로딩이고 결과가 오면 로딩을 해제한다`() = runSearchTest { repository, viewModel ->
        repository.allPostsResult = Result.Success(listOf(post("p1", "사과"), post("p2", "바나나")))

        viewModel.onSearchQueryChanged("사")
        assertTrue(viewModel.uiState.value.isSearchLoading)
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())

        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()

        assertFalse(viewModel.uiState.value.isSearchLoading)
        assertEquals(listOf("p1", "p2"), viewModel.uiState.value.searchResults.map { it.postId })
    }

    @Test
    fun `다시 검색하면 새 결과가 올 때까지 이전 결과가 상태에 남지 않는다`() = runSearchTest { repository, viewModel ->
        repository.allPostsResult = Result.Success(listOf(post("p1", "사과")))
        viewModel.onSearchQueryChanged("사과")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(listOf("p1"), viewModel.uiState.value.searchResults.map { it.postId })

        val gate = CompletableDeferred<Unit>()
        repository.allPostsGate = gate
        repository.allPostsResult = Result.Success(listOf(post("p3", "사과즙")))
        val states = mutableListOf<CommunityListUiState>()
        val statesJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }
        states.clear()   // 처음 받은 값(재검색 전 상태)은 보지 않는다

        viewModel.onSearchQueryChanged("사과즙")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        // 디바운스가 지나 서버 응답을 기다리는 중
        assertTrue(viewModel.uiState.value.isSearchLoading)

        gate.complete(Unit)
        runCurrent()
        statesJob.cancel()

        // 재검색 뒤 상태 중 이전 결과(p1)를 가진 것이 없고, 결과가 오기 전 상태는 모두 로딩 중이다
        assertTrue(states.isNotEmpty())
        assertTrue(states.none { state -> state.searchResults.any { it.postId == "p1" } })
        assertTrue(states.filter { it.searchResults.isEmpty() }.all { it.isSearchLoading })
        assertEquals(listOf("p3"), states.last().searchResults.map { it.postId })
        assertFalse(states.last().isSearchLoading)
    }

    @Test
    fun `느린 응답을 기다리는 중 검색어를 다시 바꾸면 먼저 보낸 요청의 결과는 반영되지 않는다`() = runSearchTest { repository, viewModel ->
        // 첫 검색: 서버 응답이 오지 않은 채로 둔다 (게이트 대기)
        val slowGate = CompletableDeferred<Unit>()
        repository.allPostsGate = slowGate
        repository.allPostsResult = Result.Success(listOf(post("old", "사과")))
        viewModel.onSearchQueryChanged("사")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertTrue(viewModel.uiState.value.isSearchLoading)

        // 응답 전에 검색어를 바꾼다 — 이번 요청은 바로 응답한다
        repository.allPostsGate = null
        repository.allPostsResult = Result.Success(listOf(post("new", "사과즙")))
        val states = mutableListOf<CommunityListUiState>()
        val statesJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }
        viewModel.onSearchQueryChanged("사과")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()

        // 그 뒤에 첫 요청의 응답이 늦게 도착한다
        slowGate.complete(Unit)
        runCurrent()
        statesJob.cancel()

        assertTrue(states.none { state -> state.searchResults.any { it.postId == "old" } })
        assertEquals(listOf("new"), viewModel.uiState.value.searchResults.map { it.postId })
        assertFalse(viewModel.uiState.value.isSearchLoading)
    }

    @Test
    fun `디바운스 중에 검색어를 지우면 로딩을 해제하고 요청하지 않는다`() = runSearchTest { repository, viewModel ->
        // 요청하면 실패하도록 결과를 넣지 않는다 (FakeCommunityRepository: 넣지 않은 조회는 호출 시 실패)
        repository.allPostsResult = null

        viewModel.onSearchQueryChanged("사")
        viewModel.onSearchQueryChanged("")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()

        assertFalse(viewModel.uiState.value.isSearchLoading)
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
    }

    // ---------- 검색 중 필터 변경 (#834) ----------

    @Test
    fun `검색어가 있을 때 공유글만 보기를 바꾸면 이전 결과를 바로 비우고 디바운스 뒤 새 조건으로 다시 검색한다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("old", "사과")))
        val requestCount = repository.allPostsRequests.size

        val gate = CompletableDeferred<Unit>()
        repository.allPostsGate = gate
        repository.allPostsResult = Result.Success(listOf(post("shared", "사과")))
        viewModel.onSharedShownChange()

        // 바꾸는 순간 이전 결과를 비우고 로딩으로 두지만, 요청은 디바운스가 지나야 나간다
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
        assertTrue(viewModel.uiState.value.isSearchLoading)
        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
        runCurrent()
        assertEquals(requestCount, repository.allPostsRequests.size)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(AllPostsRequest(emptyList(), sharedOnly = true)), repository.allPostsRequests.drop(requestCount))

        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("shared"), viewModel.uiState.value.searchResults.map { it.postId })
        assertFalse(viewModel.uiState.value.isSearchLoading)

        // 다시 끄면 공유글 조건 없이 검색한다
        repository.allPostsGate = null
        repository.allPostsResult = Result.Success(listOf(post("all", "사과")))
        viewModel.onSharedShownChange()
        waitSearchDebounce()
        assertEquals(
            listOf(AllPostsRequest(emptyList(), sharedOnly = true), AllPostsRequest(emptyList(), sharedOnly = false)),
            repository.allPostsRequests.drop(requestCount)
        )
        assertEquals(listOf("all"), viewModel.uiState.value.searchResults.map { it.postId })
        assertFalse(viewModel.uiState.value.isSearchLoading)
    }

    @Test
    fun `검색어가 있을 때 태그를 고르면 새 태그로, 전체 선택 해제하면 태그 없이 다시 검색한다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("old", "사과")))
        val requestCount = repository.allPostsRequests.size

        repository.allPostsResult = Result.Success(listOf(post("tagged", "사과")))
        viewModel.selectTags(listOf(tag("t1"), tag("t2")))
        // 바꾸는 순간 이전 결과를 비우고 로딩으로 둔다
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
        assertTrue(viewModel.uiState.value.isSearchLoading)
        waitSearchDebounce()
        assertEquals(listOf(AllPostsRequest(listOf("t1", "t2"), sharedOnly = false)), repository.allPostsRequests.drop(requestCount))
        assertEquals(listOf("tagged"), viewModel.uiState.value.searchResults.map { it.postId })

        repository.allPostsResult = Result.Success(listOf(post("all", "사과")))
        viewModel.onClearSelectedClick()   // "전체 선택 해제"
        waitSearchDebounce()
        assertEquals(
            listOf(AllPostsRequest(listOf("t1", "t2"), sharedOnly = false), AllPostsRequest(emptyList(), sharedOnly = false)),
            repository.allPostsRequests.drop(requestCount)
        )
        assertEquals(listOf("all"), viewModel.uiState.value.searchResults.map { it.postId })
    }

    @Test
    fun `검색 응답을 기다리는 중 필터를 바꾸면 이전 필터로 보낸 검색 결과는 반영되지 않는다`() = runSearchTest { repository, viewModel ->
        val slowGate = CompletableDeferred<Unit>()
        repository.allPostsGate = slowGate
        repository.allPostsResult = Result.Success(listOf(post("old", "사과")))
        viewModel.onSearchQueryChanged("사과")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertTrue(viewModel.uiState.value.isSearchLoading)

        // 응답 전에 필터를 바꾼다 — 이번 요청은 바로 응답한다
        repository.allPostsGate = null
        repository.allPostsResult = Result.Success(listOf(post("new", "사과")))
        val states = mutableListOf<CommunityListUiState>()
        val statesJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }
        viewModel.onSharedShownChange()

        // 새 요청의 디바운스 중에 이전 필터 요청의 응답이 늦게 도착한다
        slowGate.complete(Unit)
        runCurrent()
        waitSearchDebounce()
        statesJob.cancel()

        assertTrue(states.none { state -> state.searchResults.any { it.postId == "old" } })
        assertEquals(listOf("new"), viewModel.uiState.value.searchResults.map { it.postId })
        assertFalse(viewModel.uiState.value.isSearchLoading)
    }

    @Test
    fun `디바운스 안에 필터를 연달아 바꾸면 마지막 필터로 한 번만 검색한다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("first", "사과")))
        val requestCount = repository.allPostsRequests.size

        repository.allPostsResult = Result.Success(listOf(post("last", "사과")))
        viewModel.selectTags(listOf(tag("a")))
        advanceTimeBy(SEARCH_DEBOUNCE_MS / 2)
        viewModel.selectTags(listOf(tag("b")))
        advanceTimeBy(SEARCH_DEBOUNCE_MS / 2)
        viewModel.onSharedShownChange()
        waitSearchDebounce()

        // 앞의 두 변경은 요청을 보내지 않고, 마지막 조건(태그 b + 공유글만)으로 한 번만 요청한다
        assertEquals(listOf(AllPostsRequest(listOf("b"), sharedOnly = true)), repository.allPostsRequests.drop(requestCount))
        assertEquals(listOf("last"), viewModel.uiState.value.searchResults.map { it.postId })
        assertFalse(viewModel.uiState.value.isSearchLoading)
    }

    @Test
    fun `검색어가 없을 때 필터를 바꾸면 검색을 요청하지 않는다`() = runSearchTest { repository, viewModel ->
        repository.allPostsResult = Result.Success(listOf(post("p1", "사과")))

        viewModel.onSharedShownChange()
        viewModel.selectTags(listOf(tag("t1")))
        viewModel.onClearSelectedClick()
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()

        assertTrue(repository.allPostsRequests.isEmpty())
        assertFalse(viewModel.uiState.value.isSearchLoading)
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
    }

    @Test
    fun `대분류를 모두 고르면 대분류 id 10개로 검색한다`() = runSearchTest { repository, viewModel ->
        // 예전에는 whereIn 한도 때문에 태그 10개 넘게 고르면 거절했다. 대분류는 10개라 모두 골라도 한도 안 (#893)
        searchAndWait(repository, viewModel, listOf(post("old", "사과")))
        val requestCount = repository.allPostsRequests.size

        viewModel.selectTags(TagCategory.ALL)
        waitSearchDebounce()

        val request = repository.allPostsRequests.drop(requestCount).single()
        assertEquals(TagCategory.ALL.map { it.id }, request.tagIds)
    }

    // 누구를 차단했는지 모르면 글을 보여 주지 않는다 (#873). 첫 페이지 조회는 막혀 있어 검색 결과로 확인한다
    @Test
    fun `차단 목록을 받지 못하면 글을 하나도 보내지 않고, 다시 시도하는 동안에도 가린다`() {
        val blockRepository = FakeBlockRepository().apply {
            observeFailure = Result.Failure(AppError.Permission())
            blockedOf("uid-1").value = listOf(BlockedUser(uid = "bad", nickname = "나쁜", profileImg = "1", createdAt = 0L))
        }
        runSearchTest(blockRepository) { repository, viewModel ->
            val filteredJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.filteredPosts.collect {} }
            val badPost = post("p1", "사과")
            searchAndWait(repository, viewModel, listOf(badPost.copy(author = badPost.author.copy(id = "bad")), post("p2", "사과")))

            assertTrue(viewModel.uiState.value.isBlockedUsersFailed)
            assertTrue(viewModel.filteredPosts.value.isEmpty())

            // 다시 시도 중(응답 전)에도 계속 가리고, 진행 중에는 다시 시작하지 않는다
            blockRepository.observeFailure = null
            blockRepository.emitsBlockedUsers = false
            viewModel.retryBlockedUsers()
            viewModel.retryBlockedUsers()
            runCurrent()
            assertTrue(viewModel.uiState.value.isBlockedUsersFailed)
            assertTrue(viewModel.uiState.value.isBlockedUsersRetrying)
            assertTrue(viewModel.filteredPosts.value.isEmpty())
            assertEquals(2, blockRepository.observedUids.size)
            filteredJob.cancel()
        }
    }

    @Test
    fun `차단 목록 다시 시도가 성공하면 차단한 글만 빼고 보여 준다`() {
        val blockRepository = FakeBlockRepository().apply {
            observeFailure = Result.Failure(AppError.Permission())
            blockedOf("uid-1").value = listOf(BlockedUser(uid = "bad", nickname = "나쁜", profileImg = "1", createdAt = 0L))
        }
        runSearchTest(blockRepository) { repository, viewModel ->
            val filteredJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.filteredPosts.collect {} }
            val badPost = post("p1", "사과")
            searchAndWait(repository, viewModel, listOf(badPost.copy(author = badPost.author.copy(id = "bad")), post("p2", "사과")))

            blockRepository.observeFailure = null
            viewModel.retryBlockedUsers()
            runCurrent()

            assertFalse(viewModel.uiState.value.isBlockedUsersFailed)
            assertFalse(viewModel.uiState.value.isBlockedUsersRetrying)
            assertEquals(listOf("p2"), viewModel.filteredPosts.value.map { it.postId })
            filteredJob.cancel()
        }
    }

    // ---------- 도우미 ----------

    // "사과"로 검색해 결과가 들어올 때까지 기다린다
    private fun TestScope.searchAndWait(
        repository: FakeCommunityRepository,
        viewModel: CommunityListViewModel,
        results: List<Post>
    ) {
        repository.allPostsResult = Result.Success(results)
        viewModel.onSearchQueryChanged("사과")
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        assertEquals(results.map { it.postId }, viewModel.uiState.value.searchResults.map { it.postId })
    }

    // 검색 디바운스가 지나 요청이 나가고, 막지 않은 응답까지 반영되게 한다
    private fun TestScope.waitSearchDebounce() {
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
    }

    // 태그 선택 창을 열고 [tags]를 고른 뒤 닫는다 — 닫을 때 반영된다 (#838)
    private fun CommunityListViewModel.selectTags(tags: List<Tag>) {
        onIsTagSheetShownChange()
        onSheetSelectedChange(tags)
        closeTagSheet()
    }

    private fun tag(id: String) = Tag(id = id, name = id)

    private fun runSearchTest(
        blockRepository: FakeBlockRepository = FakeBlockRepository(),
        block: suspend TestScope.(FakeCommunityRepository, CommunityListViewModel) -> Unit
    ) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        var viewModel: CommunityListViewModel? = null
        try {
            Dispatchers.setMain(dispatcher)
            val repository = FakeCommunityRepository(
                postPageResult = Result.Success(PostPage(items = emptyList(), nextCursor = null, hasMore = false)),
                postPageGate = CompletableDeferred()   // 완료하지 않는다 — 위 KDoc 참고
            )
            val userRepository = FakeUserRepository(User.create().copy(uid = "uid-1"))
            val created = CommunityListViewModel(
                repository = repository,
                postUpdateObserver = NoPostUpdates,
                observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(blockRepository, userRepository)
            )
            viewModel = created
            block(repository, created)
        } finally {
            // 단언이 실패해도 ViewModel 코루틴을 먼저 정리한다. 남겨 두면 Main을 되돌린 뒤 ViewModel에 남은 코루틴을
            // Main으로 보내다 DispatchException이 나고, 실제 단언 실패 메시지가 가려진다
            viewModel?.viewModelScope?.cancel()
            Dispatchers.resetMain()
        }
    }

    private object NoPostUpdates : PostUpdateObserver {
        override val event: Flow<PostUpdate> = emptyFlow()
        override val postCreated: Flow<String> = emptyFlow()
        override val postDeleted: Flow<String> = emptyFlow()
    }

    private fun post(id: String, title: String) = Post(
        postId = id,
        author = PostAuthor(id = "author", nickname = "작성자", profileImg = "1"),
        title = title,
        content = null,
        tag = Tag(),
        commentCount = 0,
        likeCount = 0,
        bookmarkCount = 0,
        createdAt = null,
        activityId = "",
        isLiked = false,
        isBookmarked = false,
        studyLogs = null,
        isShared = null,
        comments = emptyList(),
        updatedAt = null,
        reportCount = 0,
        isHidden = false
    )

    private companion object {
        // CommunityListViewModel.SEARCH_DEBOUNCE_MS (검색어 입력·필터 변경 공통)
        const val SEARCH_DEBOUNCE_MS = 300L
    }
}
