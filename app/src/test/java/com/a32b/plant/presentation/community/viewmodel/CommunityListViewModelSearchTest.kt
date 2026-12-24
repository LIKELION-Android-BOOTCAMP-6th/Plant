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
import com.a32b.plant.fake.FakeDeviceClock
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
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
 * 로딩 표시에 덮개가 없으므로, 다시 조회할 때는 바꾸는 순간부터 새 결과가 올 때까지 이전 결과가 상태에 남지 않아야 한다
 * (남으면 화면에 이전 결과가 보이고, 첫 검색이면 디바운스 동안 "결과 없음"이 보인다).
 * 검색어가 있을 때 태그·공유글 필터를 바꾸면 새 필터로 다시 검색하는지도 확인한다 (#834).
 * 필터가 그대로면 검색어를 바꿔도 받아 둔 결과를 다시 쓰고 요청하지 않는지도 확인한다 (#837).
 *
 * 첫 페이지 조회(Dispatchers.IO, 필터 변경 시의 재조회 포함)는 검색 상태(searchResults·isSearchLoading)를 건드리지 않으므로 응답하지 않게 막아 둔다.
 * 응답하면 성공 처리에서 android.util.Log를 불러 JVM 테스트가 실패한다.
 * 같은 이유(Log.e)로 검색 실패 경로는 여기서 확인하지 않는다 — 계측 테스트 CommunityListSearchLoadingTest에서 확인한다 (#837).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityListViewModelSearchTest {

    private val clock = FakeDeviceClock()
    private val postChanges = FakePostChanges()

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
    fun `유효 시간이 지나 다시 검색하면 새 결과가 올 때까지 이전 결과가 상태에 남지 않는다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))
        clock.advance(REUSE_WINDOW_MS)

        val gate = CompletableDeferred<Unit>()
        repository.allPostsGate = gate
        repository.allPostsResult = Result.Success(listOf(post("p3", "사과즙")))
        val states = mutableListOf<CommunityListUiState>()
        val statesJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }
        states.clear()   // 처음 받은 값(재검색 전 상태)은 보지 않는다

        viewModel.onSearchQueryChanged("사과즙")
        waitSearchDebounce()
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

    // ---------- 받아 둔 결과 다시 쓰기 (#837) ----------

    @Test
    fun `같은 필터에서 검색어만 바꾸면 요청과 로딩 없이 받아 둔 결과를 새 검색어로 거른다`() = runSearchTest { repository, viewModel ->
        val filteredJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.filteredPosts.collect {} }
        searchAndWait(repository, viewModel, listOf(post("apple", "사과"), post("banana", "바나나")))
        assertEquals(listOf("apple"), viewModel.filteredPosts.value.posts.map { it.postId })

        clock.advance(REUSE_WINDOW_MS - 1)
        viewModel.onSearchQueryChanged("바나나")

        assertFalse(viewModel.uiState.value.isSearchLoading)
        assertEquals(listOf("banana"), viewModel.filteredPosts.value.posts.map { it.postId })
        waitSearchDebounce()
        assertEquals(1, repository.allPostsRequests.size)
        filteredJob.cancel()
    }

    @Test
    fun `디바운스 중에 검색어를 이어서 바꾸면 마지막 입력에서 디바운스가 지난 뒤 한 번만 요청한다`() = runSearchTest { repository, viewModel ->
        repository.allPostsResult = Result.Success(listOf(post("p1", "사과")))
        viewModel.onSearchQueryChanged("사")
        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
        viewModel.onSearchQueryChanged("사과")
        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
        runCurrent()
        assertTrue(repository.allPostsRequests.isEmpty())

        waitSearchDebounce()
        assertEquals(1, repository.allPostsRequests.size)
    }

    @Test
    fun `응답을 기다리는 중 검색어만 바꾸면 다시 요청하지 않고 그 응답을 새 검색어로 거른다`() = runSearchTest { repository, viewModel ->
        val filteredJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.filteredPosts.collect {} }
        val gate = sendSearchAndHold(repository, viewModel, listOf(post("apple", "사과"), post("banana", "바나나")))

        viewModel.onSearchQueryChanged("바나나")
        waitSearchDebounce()
        assertTrue(viewModel.uiState.value.isSearchLoading)
        assertEquals(1, repository.allPostsRequests.size)

        gate.complete(Unit)
        runCurrent()
        assertFalse(viewModel.uiState.value.isSearchLoading)
        assertEquals(listOf("banana"), viewModel.filteredPosts.value.posts.map { it.postId })
        assertEquals(1, repository.allPostsRequests.size)
        filteredJob.cancel()
    }

    @Test
    fun `검색어를 지웠다가 같은 필터로 다시 검색하면 받아 둔 결과를 쓴다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))

        viewModel.onSearchQueryChanged("")
        viewModel.onSearchQueryChanged("과")
        assertFalse(viewModel.uiState.value.isSearchLoading)
        waitSearchDebounce()

        assertEquals(listOf("p1"), viewModel.uiState.value.searchResults.map { it.postId })
        assertEquals(1, repository.allPostsRequests.size)
    }

    @Test
    fun `응답을 기다리는 중 검색어를 지우면 로딩을 해제하고 다음 검색 때 다시 요청한다`() = runSearchTest { repository, viewModel ->
        sendSearchAndHold(repository, viewModel, listOf(post("p1", "사과")))
        viewModel.onSearchQueryChanged("")
        assertFalse(viewModel.uiState.value.isSearchLoading)

        repository.allPostsGate = null
        viewModel.onSearchQueryChanged("사과")
        assertTrue(viewModel.uiState.value.isSearchLoading)
        waitSearchDebounce()
        assertFalse(viewModel.uiState.value.isSearchLoading)
        assertEquals(2, repository.allPostsRequests.size)
    }

    @Test
    fun `검색어를 지운 사이 필터를 바꾸면 다음 검색 때 새 필터로 다시 요청한다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))
        viewModel.onSearchQueryChanged("")
        viewModel.onSharedShownChange()

        viewModel.onSearchQueryChanged("사과")
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
        waitSearchDebounce()
        assertEquals(AllPostsRequest(emptyList(), sharedOnly = true), repository.allPostsRequests.last())
        assertEquals(2, repository.allPostsRequests.size)
    }

    @Test
    fun `새 글을 등록하면 보이던 결과는 두고 다음 검색어 변경 때 다시 요청한다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))
        postChanges.postCreated.emit("new")
        assertEquals(listOf("p1"), viewModel.uiState.value.searchResults.map { it.postId })

        viewModel.onSearchQueryChanged("사")
        waitSearchDebounce()
        assertEquals(2, repository.allPostsRequests.size)
    }

    @Test
    fun `받아 둔 결과의 글을 고치거나 지우면 결과에 반영하고 다시 요청하지 않는다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과"), post("p2", "사과")))
        postChanges.event.emit(PostUpdate(postId = "p1", title = "바나나"))
        postChanges.postDeleted.emit("p2")

        viewModel.onSearchQueryChanged("바나나")
        waitSearchDebounce()
        assertEquals(listOf("p1" to "바나나"), viewModel.uiState.value.searchResults.map { it.postId to it.title })
        assertEquals(1, repository.allPostsRequests.size)
    }

    @Test
    fun `응답을 기다리는 중 글이 바뀌면 응답에 변경을 반영해 보여 주고 다음 검색어 변경 때 다시 요청한다`() {
        // 응답(p1 "사과")은 바뀌기 전 내용이다
        val changes: List<Pair<suspend () -> Unit, List<Pair<String, String>>>> = listOf(
            suspend { postChanges.event.emit(PostUpdate(postId = "p1", title = "바나나")) } to listOf("p1" to "바나나"),
            suspend { postChanges.postDeleted.emit("p1") } to emptyList(),
            suspend { postChanges.postCreated.emit("new") } to listOf("p1" to "사과")
        )
        changes.forEach { (change, expected) ->
            runSearchTest { repository, viewModel ->
                val gate = sendSearchAndHold(repository, viewModel, listOf(post("p1", "사과")))
                change()
                gate.complete(Unit)
                runCurrent()
                assertEquals(expected, viewModel.uiState.value.searchResults.map { it.postId to it.title })

                viewModel.onSearchQueryChanged("사")
                waitSearchDebounce()
                assertEquals(2, repository.allPostsRequests.size)
            }
        }
    }

    @Test
    fun `글을 바꾼 직후에 받은 결과는 다음 검색어 변경 때 다시 요청한다`() = runSearchTest { repository, viewModel ->
        postChanges.event.emit(PostUpdate(postId = "p1", isLiked = true, likeCount = 1))
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))

        viewModel.onSearchQueryChanged("사")
        waitSearchDebounce()
        assertEquals(2, repository.allPostsRequests.size)
    }

    @Test
    fun `글의 태그가 검색한 태그와 맞지 않게 바뀌면 결과에서 빼고, 맞으면 남긴다`() = runSearchTest { repository, viewModel ->
        viewModel.selectTags(listOf(tag("a"), tag("b")))
        searchAndWait(repository, viewModel, listOf(post("p1", "사과"), post("p2", "사과")))

        postChanges.event.emit(PostUpdate(postId = "p1", tag = tag("b")))
        postChanges.event.emit(PostUpdate(postId = "p2", tag = tag("c")))
        assertEquals(listOf("p1" to "b"), viewModel.uiState.value.searchResults.map { it.postId to it.tag.id })

        viewModel.onSearchQueryChanged("사")
        waitSearchDebounce()
        assertEquals(1, repository.allPostsRequests.size)
    }

    @Test
    fun `태그 필터 없이 검색했으면 글의 태그가 바뀌어도 결과에 남긴다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))
        postChanges.event.emit(PostUpdate(postId = "p1", tag = tag("c")))
        assertEquals(listOf("p1" to "c"), viewModel.uiState.value.searchResults.map { it.postId to it.tag.id })
    }

    @Test
    fun `결과에 없던 글의 태그가 검색한 태그로 바뀌면 다음 검색어 변경 때 다시 요청한다`() = runSearchTest { repository, viewModel ->
        viewModel.selectTags(listOf(tag("a")))
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))
        postChanges.event.emit(PostUpdate(postId = "other", tag = tag("a")))

        viewModel.onSearchQueryChanged("사")
        waitSearchDebounce()
        assertEquals(2, repository.allPostsRequests.size)
    }

    @Test
    fun `검색 중에 당겨서 새로고침하면 보이던 결과를 둔 채 바로 다시 요청해 새 결과로 바꾼다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("old", "사과")))
        val gate = CompletableDeferred<Unit>()
        repository.allPostsGate = gate
        repository.allPostsResult = Result.Success(listOf(post("new", "사과")))

        viewModel.refresh()
        assertEquals(2, repository.allPostsRequests.size)
        assertEquals(listOf("old"), viewModel.uiState.value.searchResults.map { it.postId })
        assertFalse(viewModel.uiState.value.isSearchLoading)

        // 새 결과를 기다리는 중 검색어를 바꿔도 그 응답을 쓴다
        viewModel.onSearchQueryChanged("사")
        gate.complete(Unit)
        waitSearchDebounce()
        assertEquals(listOf("new"), viewModel.uiState.value.searchResults.map { it.postId })
        assertEquals(2, repository.allPostsRequests.size)
    }

    @Test
    fun `검색 중 새로고침 응답 전에 글을 지우거나 태그를 바꾸면 늦게 온 응답이 되돌리지 않고, 그 다음 응답에는 적용하지 않는다`() = runSearchTest { repository, viewModel ->
        val serverPosts = listOf("p1", "p2", "p3").map { post(it, "사과").copy(tag = tag("a")) }
        viewModel.selectTags(listOf(tag("a")))
        searchAndWait(repository, viewModel, serverPosts)

        val gate = CompletableDeferred<Unit>()
        repository.allPostsGate = gate
        viewModel.refresh()
        postChanges.postDeleted.emit("p1")
        postChanges.event.emit(PostUpdate(postId = "p2", tag = tag("b")))
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("p3"), viewModel.uiState.value.searchResults.map { it.postId })

        // 앞 조회를 기다릴 때의 변경이 남아 새 응답에서 글을 빼면 안 된다
        repository.allPostsGate = null
        viewModel.onSearchQueryChanged("사")
        waitSearchDebounce()
        assertEquals(listOf("p1", "p2", "p3"), viewModel.uiState.value.searchResults.map { it.postId })
    }

    @Test
    fun `좋아요 직후 새로고침한 응답이 이전 값이면 방금 바꾼 값을 유지한다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))
        postChanges.event.emit(PostUpdate(postId = "p1", isLiked = true, likeCount = 1))
        viewModel.refresh()
        assertEquals(2, repository.allPostsRequests.size)
        assertEquals(listOf(1), viewModel.uiState.value.searchResults.map { it.likeCount })
    }

    @Test
    fun `기기에 저장된 글로 온 결과는 보여 주되 다음 검색어 변경 때 다시 요청한다`() = runSearchTest { repository, viewModel ->
        repository.allPostsFromCache = true
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))

        // 다시 연결됨
        repository.allPostsFromCache = false
        repository.allPostsResult = Result.Success(listOf(post("p1", "사과"), post("p2", "사과즙")))
        viewModel.onSearchQueryChanged("사")
        waitSearchDebounce()
        assertEquals(listOf("p1", "p2"), viewModel.uiState.value.searchResults.map { it.postId })

        viewModel.onSearchQueryChanged("사과")
        waitSearchDebounce()
        assertEquals(2, repository.allPostsRequests.size)
    }

    @Test
    fun `검색 응답을 기다리는 중 당겨서 새로고침하면 다시 요청하지 않는다`() = runSearchTest { repository, viewModel ->
        val gate = sendSearchAndHold(repository, viewModel, listOf(post("p1", "사과")))
        viewModel.refresh()
        gate.complete(Unit)
        waitSearchDebounce()
        assertEquals(1, repository.allPostsRequests.size)
        assertEquals(listOf("p1"), viewModel.uiState.value.searchResults.map { it.postId })
    }

    @Test
    fun `검색어를 지운 뒤 당겨서 새로고침하면 다음 검색 때 다시 요청한다`() = runSearchTest { repository, viewModel ->
        searchAndWait(repository, viewModel, listOf(post("p1", "사과")))
        viewModel.onSearchQueryChanged("")
        viewModel.refresh()
        assertEquals(1, repository.allPostsRequests.size)

        viewModel.onSearchQueryChanged("사과")
        waitSearchDebounce()
        assertEquals(2, repository.allPostsRequests.size)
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
            assertTrue(viewModel.filteredPosts.value.posts.isEmpty())

            // 다시 시도 중(응답 전)에도 계속 가리고, 진행 중에는 다시 시작하지 않는다
            blockRepository.observeFailure = null
            blockRepository.emitsBlockedUsers = false
            viewModel.retryBlockedUsers()
            viewModel.retryBlockedUsers()
            runCurrent()
            assertTrue(viewModel.uiState.value.isBlockedUsersFailed)
            assertTrue(viewModel.uiState.value.isBlockedUsersRetrying)
            assertTrue(viewModel.filteredPosts.value.posts.isEmpty())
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
            assertEquals(listOf("p2"), viewModel.filteredPosts.value.posts.map { it.postId })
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

    // "사과" 검색 요청을 보내고 응답을 붙잡아 둔다. 돌려준 게이트를 완료하면 [results]가 온다
    private fun TestScope.sendSearchAndHold(
        repository: FakeCommunityRepository,
        viewModel: CommunityListViewModel,
        results: List<Post>
    ): CompletableDeferred<Unit> {
        val gate = CompletableDeferred<Unit>()
        repository.allPostsGate = gate
        repository.allPostsResult = Result.Success(results)
        viewModel.onSearchQueryChanged("사과")
        waitSearchDebounce()
        assertEquals(1, repository.allPostsRequests.size)
        assertTrue(viewModel.uiState.value.isSearchLoading)
        return gate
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
                postUpdateObserver = postChanges,
                observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(blockRepository, userRepository),
                deviceClock = clock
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

    // 다른 화면에서 글을 바꾼 신호를 보낸다
    private class FakePostChanges : PostUpdateObserver {
        override val event = MutableSharedFlow<PostUpdate>()
        override val postCreated = MutableSharedFlow<String>()
        override val postDeleted = MutableSharedFlow<String>()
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
        // CommunityListViewModel.SEARCH_REUSE_WINDOW_MS (받아 둔 결과를 다시 쓰는 시간)
        const val REUSE_WINDOW_MS = 60_000L
    }
}
