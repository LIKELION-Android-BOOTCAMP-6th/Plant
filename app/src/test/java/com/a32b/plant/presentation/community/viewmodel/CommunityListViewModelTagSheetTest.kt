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
import com.a32b.plant.fake.FakeDeviceClock
import com.a32b.plant.fake.FakeCommunityRepository.AllPostsRequest
import com.a32b.plant.fake.FakeCommunityRepository.PostPageRequest
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 커뮤니티 목록 태그 선택 창에서 고른 태그를 창을 닫을 때 한 번에 반영하는지 확인한다 (#838).
 * 페이지 조회(loadPostPage)·검색 조회(getAllPosts)가 몇 번, 어떤 조건으로 나가는지를 센다.
 *
 * 페이지 조회는 ViewModel이 Dispatchers.IO(실제 스레드)에서 부르므로, 요청이 쌓일 때까지 실제 시간으로 기다린다([awaitPageRequests]).
 * "요청 없음"은 [settle]로 잠시 기다린 뒤 개수가 그대로인지로 본다.
 * 페이지 조회는 응답하지 않게 막아 둔다 — 응답하면 성공 처리에서 android.util.Log를 불러 JVM 테스트가 실패한다
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityListViewModelTagSheetTest {

    @Test
    fun `검색어가 있을 때 태그를 천천히 여러 개 골라도 창을 닫을 때 페이지 조회 1번과 검색 조회 1번만 나간다`() =
        runTagSheetTest { repository, viewModel ->
            searchAndWait(repository, viewModel)
            val pageCount = repository.postPageRequests.size
            val searchCount = repository.allPostsRequests.size

            viewModel.onIsTagSheetShownChange()
            // 검색 디바운스(300ms)보다 천천히 고른다 — 예전에는 누를 때마다 페이지·검색 조회가 나갔다
            viewModel.onSheetSelectedChange(listOf(tag("a")))
            waitSearchDebounce()
            viewModel.onSheetSelectedChange(listOf(tag("a"), tag("b")))
            waitSearchDebounce()
            viewModel.onSheetSelectedChange(listOf(tag("a"), tag("b"), tag("c")))
            waitSearchDebounce()
            settle()

            // 고르는 중에는 요청이 없고, 반영된 태그(목록 조건)도 그대로다
            assertEquals(pageCount, repository.postPageRequests.size)
            assertEquals(searchCount, repository.allPostsRequests.size)
            assertTrue(viewModel.uiState.value.selected.isEmpty())
            assertEquals(listOf("a", "b", "c"), viewModel.uiState.value.sheetSelected.map { it.id })

            viewModel.onIsTagSheetShownChange()   // "태그" 버튼으로 닫기
            waitSearchDebounce()
            awaitPageRequests(repository, pageCount + 1)
            settle()

            assertFalse(viewModel.uiState.value.isTagSheetShown)
            assertEquals(listOf("a", "b", "c"), viewModel.uiState.value.selected.map { it.id })
            assertEquals(
                listOf(PostPageRequest(cursor = null, tagIds = listOf("a", "b", "c"), sharedOnly = false)),
                repository.postPageRequests.drop(pageCount)
            )
            assertEquals(
                listOf(AllPostsRequest(listOf("a", "b", "c"), sharedOnly = false)),
                repository.allPostsRequests.drop(searchCount)
            )
        }

    @Test
    fun `검색어가 없으면 창 바깥을 눌러 닫을 때 페이지 조회만 1번 나간다`() = runTagSheetTest { repository, viewModel ->
        val pageCount = repository.postPageRequests.size

        viewModel.onIsTagSheetShownChange()
        viewModel.onSheetSelectedChange(listOf(tag("a")))
        viewModel.onSheetSelectedChange(listOf(tag("a"), tag("b")))
        viewModel.closeTagSheet()   // 창 바깥·시스템 뒤로가기
        waitSearchDebounce()
        awaitPageRequests(repository, pageCount + 1)
        settle()

        assertEquals(
            listOf(PostPageRequest(cursor = null, tagIds = listOf("a", "b"), sharedOnly = false)),
            repository.postPageRequests.drop(pageCount)
        )
        assertTrue(repository.allPostsRequests.isEmpty())
    }

    @Test
    fun `아무것도 바꾸지 않고 닫으면 요청하지 않는다`() = runTagSheetTest { repository, viewModel ->
        selectTagsAndWait(repository, viewModel, listOf(tag("a")))
        val pageCount = repository.postPageRequests.size
        val searchCount = repository.allPostsRequests.size

        viewModel.onIsTagSheetShownChange()
        assertEquals(listOf("a"), viewModel.uiState.value.sheetSelected.map { it.id })   // 반영된 태그에서 고르기 시작한다
        viewModel.onIsTagSheetShownChange()
        waitSearchDebounce()
        settle()

        assertFalse(viewModel.uiState.value.isTagSheetShown)
        assertEquals(pageCount, repository.postPageRequests.size)
        assertEquals(searchCount, repository.allPostsRequests.size)
    }

    @Test
    fun `바꿨다가 원래대로 되돌리고 닫으면 순서가 달라도 요청하지 않는다`() = runTagSheetTest { repository, viewModel ->
        selectTagsAndWait(repository, viewModel, listOf(tag("a"), tag("b")))
        val pageCount = repository.postPageRequests.size
        val searchCount = repository.allPostsRequests.size

        viewModel.onIsTagSheetShownChange()
        viewModel.onSheetSelectedChange(listOf(tag("b")))
        viewModel.onSheetSelectedChange(listOf(tag("b"), tag("a")))   // a를 껐다 다시 켜면 뒤에 붙는다
        viewModel.closeTagSheet()
        waitSearchDebounce()
        settle()

        assertEquals(pageCount, repository.postPageRequests.size)
        assertEquals(searchCount, repository.allPostsRequests.size)
        assertEquals(listOf("a", "b"), viewModel.uiState.value.selected.map { it.id })
    }

    @Test
    fun `창이 열린 채 전체 선택 해제를 누르면 창의 선택도 비우고 바로 한 번 반영하며 창은 그대로 둔다`() =
        runTagSheetTest { repository, viewModel ->
            repository.allPostsResult = Result.Success(emptyList())
            selectTagsAndWait(repository, viewModel, listOf(tag("a")))
            viewModel.onSearchQueryChanged("사과")
            waitSearchDebounce()
            val pageCount = repository.postPageRequests.size
            val searchCount = repository.allPostsRequests.size

            viewModel.onIsTagSheetShownChange()
            viewModel.onSheetSelectedChange(listOf(tag("a"), tag("b")))
            viewModel.onClearSelectedClick()
            waitSearchDebounce()
            awaitPageRequests(repository, pageCount + 1)
            settle()

            assertTrue(viewModel.uiState.value.isTagSheetShown)
            assertTrue(viewModel.uiState.value.selected.isEmpty())
            assertTrue(viewModel.uiState.value.sheetSelected.isEmpty())
            assertEquals(listOf(PostPageRequest(null, emptyList(), false)), repository.postPageRequests.drop(pageCount))
            assertEquals(listOf(AllPostsRequest(emptyList(), false)), repository.allPostsRequests.drop(searchCount))

            // 이미 반영됐으므로 그대로 닫으면 요청하지 않는다
            viewModel.closeTagSheet()
            waitSearchDebounce()
            settle()
            assertEquals(pageCount + 1, repository.postPageRequests.size)
            assertEquals(searchCount + 1, repository.allPostsRequests.size)
        }

    @Test
    fun `반영된 태그가 없을 때 전체 선택 해제를 누르면 요청하지 않는다`() = runTagSheetTest { repository, viewModel ->
        val pageCount = repository.postPageRequests.size

        // 창이 닫혀 있을 때
        viewModel.onClearSelectedClick()
        // 창에서 고르는 중일 때 — 고르던 태그만 비운다
        viewModel.onIsTagSheetShownChange()
        viewModel.onSheetSelectedChange(listOf(tag("a")))
        viewModel.onClearSelectedClick()
        assertTrue(viewModel.uiState.value.sheetSelected.isEmpty())
        viewModel.closeTagSheet()
        waitSearchDebounce()
        settle()

        assertEquals(pageCount, repository.postPageRequests.size)
        assertTrue(repository.allPostsRequests.isEmpty())
    }

    @Test
    fun `창이 열린 채 공유글 스위치를 누르면 고르던 태그와 함께 한 번에 반영한다`() = runTagSheetTest { repository, viewModel ->
        repository.allPostsResult = Result.Success(emptyList())
        viewModel.onSearchQueryChanged("사과")
        waitSearchDebounce()
        val pageCount = repository.postPageRequests.size
        val searchCount = repository.allPostsRequests.size

        viewModel.onIsTagSheetShownChange()
        viewModel.onSheetSelectedChange(listOf(tag("a")))
        viewModel.onSharedShownChange()
        waitSearchDebounce()
        awaitPageRequests(repository, pageCount + 1)
        settle()

        assertTrue(viewModel.uiState.value.isTagSheetShown)
        assertEquals(listOf(PostPageRequest(null, listOf("a"), true)), repository.postPageRequests.drop(pageCount))
        assertEquals(listOf(AllPostsRequest(listOf("a"), true)), repository.allPostsRequests.drop(searchCount))

        // 이미 반영됐으므로 닫아도 요청하지 않는다
        viewModel.closeTagSheet()
        waitSearchDebounce()
        settle()
        assertEquals(pageCount + 1, repository.postPageRequests.size)
        assertEquals(searchCount + 1, repository.allPostsRequests.size)
    }

    @Test
    fun `창이 열린 채 중간에 반영된 뒤 열 때의 태그로 되돌리고 닫으면 지금 반영된 태그와 달라 다시 조회한다`() =
        runTagSheetTest { repository, viewModel ->
            val pageCount = repository.postPageRequests.size

            viewModel.onIsTagSheetShownChange()                    // 열 때의 태그: 없음
            viewModel.onSheetSelectedChange(listOf(tag("a")))
            viewModel.onSharedShownChange()                        // 여기서 "a"가 반영된다
            awaitPageRequests(repository, pageCount + 1)
            viewModel.onSheetSelectedChange(emptyList())           // 열 때와 같은 상태(태그 없음)로 되돌림
            viewModel.closeTagSheet()
            awaitPageRequests(repository, pageCount + 2)
            settle()

            // 목록은 "a"로 걸러져 있으므로, 열 때와 같아도 반영된 태그와 다르면 다시 불러온다
            assertTrue(viewModel.uiState.value.selected.isEmpty())
            assertEquals(
                listOf(PostPageRequest(null, listOf("a"), true), PostPageRequest(null, emptyList(), true)),
                repository.postPageRequests.drop(pageCount)
            )
        }

    @Test
    fun `창이 열린 채 검색어를 입력하면 고르던 태그를 함께 반영하고 검색은 새 태그로 한 번만 한다`() =
        runTagSheetTest { repository, viewModel ->
            repository.allPostsResult = Result.Success(emptyList())
            val pageCount = repository.postPageRequests.size

            viewModel.onIsTagSheetShownChange()
            viewModel.onSheetSelectedChange(listOf(tag("a")))
            viewModel.onSearchQueryChanged("사")
            viewModel.onSearchQueryChanged("사과")   // 이어서 입력해도 태그는 이미 반영돼 페이지 조회가 더 나가지 않는다
            waitSearchDebounce()
            awaitPageRequests(repository, pageCount + 1)
            settle()

            assertEquals(listOf(PostPageRequest(null, listOf("a"), false)), repository.postPageRequests.drop(pageCount))
            assertEquals(listOf(AllPostsRequest(listOf("a"), false)), repository.allPostsRequests)

            viewModel.closeTagSheet()
            waitSearchDebounce()
            settle()
            assertEquals(pageCount + 1, repository.postPageRequests.size)
            assertEquals(1, repository.allPostsRequests.size)
        }

    @Test
    fun `창이 닫혀 있을 때 온 선택 변경은 무시한다`() = runTagSheetTest { repository, viewModel ->
        val pageCount = repository.postPageRequests.size

        viewModel.onSheetSelectedChange(listOf(tag("a")))
        viewModel.closeTagSheet()
        settle()

        assertTrue(viewModel.uiState.value.sheetSelected.isEmpty())
        assertTrue(viewModel.uiState.value.selected.isEmpty())
        assertEquals(pageCount, repository.postPageRequests.size)
    }

    // ---------- 도우미 ----------

    // 태그 선택 창에서 [tags]를 골라 닫고, 페이지 조회가 나갈 때까지 기다린다
    private suspend fun TestScope.selectTagsAndWait(
        repository: FakeCommunityRepository,
        viewModel: CommunityListViewModel,
        tags: List<Tag>
    ) {
        val pageCount = repository.postPageRequests.size
        viewModel.onIsTagSheetShownChange()
        viewModel.onSheetSelectedChange(tags)
        viewModel.closeTagSheet()
        waitSearchDebounce()
        awaitPageRequests(repository, pageCount + 1)
    }

    // "사과"로 검색해 결과가 들어올 때까지 기다린다
    private fun TestScope.searchAndWait(repository: FakeCommunityRepository, viewModel: CommunityListViewModel) {
        repository.allPostsResult = Result.Success(listOf(post("p1")))
        viewModel.onSearchQueryChanged("사과")
        waitSearchDebounce()
        assertEquals(listOf("p1"), viewModel.uiState.value.searchResults.map { it.postId })
    }

    // 검색 디바운스가 지나 요청이 나가고, 막지 않은 응답까지 반영되게 한다 (테스트 시계)
    private fun TestScope.waitSearchDebounce() {
        advanceTimeBy(SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
    }

    // Dispatchers.IO에서 나가는 페이지 조회가 [count]개 쌓일 때까지 실제 시간으로 기다린다
    private suspend fun awaitPageRequests(repository: FakeCommunityRepository, count: Int) {
        withContext(Dispatchers.Default) {
            withTimeout(PAGE_REQUEST_TIMEOUT_MS) {
                while (repository.postPageRequests.size < count) delay(5)
            }
        }
    }

    // 나가지 않아야 할 페이지 조회가 나갔다면 쌓일 만큼 실제 시간으로 기다린다
    private suspend fun settle() {
        withContext(Dispatchers.Default) { delay(SETTLE_MS) }
    }

    private fun tag(id: String) = Tag(id = id, name = id)

    private fun runTagSheetTest(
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
                observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(FakeBlockRepository(), userRepository),
                deviceClock = FakeDeviceClock()
            )
            viewModel = created
            awaitPageRequests(repository, 1)   // init의 첫 페이지 조회
            block(repository, created)
        } finally {
            // 단언이 실패해도 ViewModel 코루틴을 먼저 정리한다 (CommunityListViewModelSearchTest와 같은 이유)
            viewModel?.viewModelScope?.cancel()
            Dispatchers.resetMain()
        }
    }

    private object NoPostUpdates : PostUpdateObserver {
        override val event: Flow<PostUpdate> = emptyFlow()
        override val postCreated: Flow<String> = emptyFlow()
        override val postDeleted: Flow<String> = emptyFlow()
    }

    private fun post(id: String) = Post(
        postId = id,
        author = PostAuthor(id = "author", nickname = "작성자", profileImg = "1"),
        title = "사과",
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
        // CommunityListViewModel.SEARCH_DEBOUNCE_MS
        const val SEARCH_DEBOUNCE_MS = 300L
        const val PAGE_REQUEST_TIMEOUT_MS = 5_000L
        const val SETTLE_MS = 200L
    }
}
