package com.a32b.plant.presentation.community.viewmodel

import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.community.PostUpdate
import com.a32b.plant.domain.community.PostUpdateObserver
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
import com.a32b.plant.domain.model.PostPage
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.fake.FakeBlockRepository
import com.a32b.plant.fake.FakeCommunityRepository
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
 *
 * 첫 페이지 조회(Dispatchers.IO)는 검색 상태(searchResults·isSearchLoading)를 건드리지 않으므로 응답하지 않게 막아 둔다.
 * 응답하면 성공 처리에서 android.util.Log를 불러 JVM 테스트가 실패하고, 테스트가 끝난 뒤 Main으로 돌아오려다 실패한다.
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

    // ---------- 도우미 ----------

    private fun runSearchTest(
        block: suspend TestScope.(FakeCommunityRepository, CommunityListViewModel) -> Unit
    ) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        try {
            Dispatchers.setMain(dispatcher)
            val repository = FakeCommunityRepository(
                postPageResult = Result.Success(PostPage(items = emptyList(), nextCursor = null, hasMore = false)),
                postPageGate = CompletableDeferred(),   // 완료하지 않는다 — 위 KDoc 참고
                tagsResult = Result.Success(emptyList<Tag>())
            )
            val userRepository = FakeUserRepository(User.create().copy(uid = "uid-1"))
            val viewModel = CommunityListViewModel(
                repository = repository,
                postUpdateObserver = NoPostUpdates,
                observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(FakeBlockRepository(), userRepository)
            )
            block(repository, viewModel)
            viewModel.viewModelScope.cancel()
        } finally {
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
        // CommunityListViewModel.onSearchQueryChanged()의 디바운스
        const val SEARCH_DEBOUNCE_MS = 300L
    }
}
