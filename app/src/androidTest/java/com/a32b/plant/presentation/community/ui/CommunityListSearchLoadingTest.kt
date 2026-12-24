package com.a32b.plant.presentation.community.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.core.util.SystemDeviceClock
import com.a32b.plant.domain.community.PostUpdate
import com.a32b.plant.domain.community.PostUpdateObserver
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.AllPosts
import com.a32b.plant.domain.model.BlockedUser
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
import com.a32b.plant.domain.model.PostPage
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.BlockRepository
import com.a32b.plant.domain.repository.CommunityRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.presentation.community.viewmodel.CommunityListViewModel
import com.a32b.plant.presentation.core.component.INLINE_LOADING_SHOW_DELAY_MS
import com.a32b.plant.presentation.theme.PlantTheme
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 다음 페이지를 불러오는 중에 검색할 때(#835), 검색 중에 필터를 바꿀 때(#966),
 * 필터 변경 조회 중에 화면을 나갔다 돌아올 때(#968)의 로딩 표시·빈 목록 문구와,
 * 조회 중에 글이 바뀌거나 조회가 실패한 뒤 돌아올 때(#971), 차단 목록을 받지 못한 뒤 돌아올 때(#873) 다시 받는지 확인
 *
 * 페이지와 검색 응답을 gate로 붙잡아 느린 응답을 만들고, 로딩 표시 개수·위치와 페이지 요청 횟수를 본다.
 */
@RunWith(AndroidJUnit4::class)
class CommunityListSearchLoadingTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val repository = GatedRepository()
    private val postCreatedSignal = MutableSharedFlow<String>(extraBufferCapacity = 1)
    private val postDeletedSignal = MutableSharedFlow<String>(extraBufferCapacity = 1)
    // 로그인하지 않은 상태(null)면 차단 목록은 빈 목록
    private val currentUser = MutableStateFlow<User?>(null)
    // 로그인한 상태에서 차단 목록을 구독할 때마다 한 번 보내는 결과
    private var blockedUsers: Result<List<BlockedUser>> = Result.Success(emptyList())
    private val viewModel by lazy {
        CommunityListViewModel(
            repository = repository,
            postUpdateObserver = object : PostUpdateObserver {
                override val event: Flow<PostUpdate> = emptyFlow()
                override val postCreated: Flow<String> = postCreatedSignal
                override val postDeleted: Flow<String> = postDeletedSignal
            },
            observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(
                blockRepository = object : BlockRepository by unused() {
                    override fun observeBlockedUsers(uid: String): Flow<Result<List<BlockedUser>>> = flow { emit(blockedUsers) }
                },
                userRepository = object : UserRepository by unused() {
                    override val currentUser = this@CommunityListSearchLoadingTest.currentUser
                }
            ),
            deviceClock = SystemDeviceClock()
        )
    }

    @After
    fun tearDown() {
        repository.nextPageGate.complete(Unit)
        repository.filteredPageGate.complete(Unit)
        repository.searchGate.complete(Unit)
        viewModel.viewModelScope.cancel()
    }

    @Test
    fun loadingMoreWithoutQueryShowsOneIndicatorAtBottom() {
        showScreen()
        startLoadingMore()
        assertOneIndicatorBelowPosts()
    }

    @Test
    fun searchWhileLoadingMoreShowsOnlyCenterIndicator() {
        showScreen()
        startLoadingMore()

        // 가운데 표시는 300ms 뒤에 보이므로, 그 전에는 하나도 없어야 한다 (수정 전에는 하단 표시가 맨 위에 바로 보임)
        composeRule.mainClock.autoAdvance = false
        search("사과")
        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS / 3)
        indicators().assertCountEquals(0)

        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS * 2)
        assertOneIndicatorAtCenter()
        assertTrue("다음 페이지를 불러오는 중이 아님", viewModel.uiState.value.isLoadingMore)
    }

    @Test
    fun searchResultsShowWithoutIndicatorWhileLoadingMore() {
        repository.searchResults = listOf(post("s1", "사과 하나"), post("s2", "바나나"))
        repository.searchGate.complete(Unit)
        showScreen()
        startLoadingMore()

        search("사과")
        waitForText("사과 하나")

        indicators().assertCountEquals(0)
        composeRule.onNodeWithText("바나나").assertDoesNotExist()
        assertTrue("다음 페이지를 불러오는 중이 아님", viewModel.uiState.value.isLoadingMore)
    }

    @Test
    fun emptySearchResultShowsMessageWhileLoadingMore() {
        repository.searchGate.complete(Unit)
        showScreen()
        startLoadingMore()

        search("없는말")
        waitForText(NO_RESULT_TEXT)

        indicators().assertCountEquals(0)
        assertTrue("다음 페이지를 불러오는 중이 아님", viewModel.uiState.value.isLoadingMore)
    }

    @Test
    fun clearingQueryWhileLoadingMoreRestoresListAndLoadsEachPageOnce() {
        showScreen()
        startLoadingMore()
        search("사과")
        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS * 2)

        clearQuery()
        waitForText(title(0, 0))
        // 검색 전에 보던 하단이 아니라 맨 위부터 보인다 → 끝까지 내리면 하단 표시가 다시 있다
        scrollToIndex(PAGE_SIZE)
        assertOneIndicatorBelowPosts()
        assertEquals("다음 페이지를 두 번 부름", 2, repository.pageRequests.get())

        repository.nextPageGate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { viewModel.uiState.value.posts.size == PAGE_SIZE * 2 }
        composeRule.waitForIdle()
        indicators().assertCountEquals(0)
        // 요청 횟수는 다른 스레드에서 늘어나므로, 요청을 시작하지 않았는지도 함께 본다
        assertFalse("받자마자 다음 페이지를 또 부름", viewModel.uiState.value.isLoadingMore)
        assertEquals("받자마자 다음 페이지를 또 부름", 2, repository.pageRequests.get())

        // 하단 감지가 살아 있어 세 번째 페이지도 부른다
        scrollToIndex(PAGE_SIZE * 2 - 1)
        composeRule.waitUntil(WAIT_MS) { repository.pageRequests.get() == 3 }
    }

    @Test
    fun clearingQueryAfterPageArrivedDuringSearchStillLoadsNextPage() {
        repository.searchResults = listOf(post("s1", "사과 하나"))
        repository.searchGate.complete(Unit)
        showScreen()
        startLoadingMore()
        search("사과")
        waitForText("사과 하나")
        repository.nextPageGate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { viewModel.uiState.value.posts.size == PAGE_SIZE * 2 }
        composeRule.waitForIdle()
        assertFalse("검색 중에 다음 페이지를 부름", viewModel.uiState.value.isLoadingMore)
        assertEquals("검색 중에 다음 페이지를 부름", 2, repository.pageRequests.get())

        clearQuery()
        waitForText(title(0, 0))
        composeRule.waitForIdle()
        assertFalse("검색어를 지우자마자 다음 페이지를 부름", viewModel.uiState.value.isLoadingMore)
        assertEquals("검색어를 지우자마자 다음 페이지를 부름", 2, repository.pageRequests.get())

        scrollToIndex(PAGE_SIZE * 2 - 1)
        composeRule.waitUntil(WAIT_MS) { repository.pageRequests.get() == 3 }
    }

    // ---------- 검색 중 필터 변경 (#966) ----------

    @Test
    fun filterChangeDuringSearchShowsOneCenterIndicatorWhileBothPending() {
        showScreen()
        showSearchResultThenChangeFilter()

        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()
        assertTrue("첫 페이지를 기다리는 중이 아님", viewModel.uiState.value.isLoadingMore)
        assertTrue("검색 결과를 기다리는 중이 아님", viewModel.uiState.value.isSearchLoading)
    }

    @Test
    fun searchResultsArrivingBeforeFilteredPageShowWithoutIndicator() {
        showScreen()
        showSearchResultThenChangeFilter()

        repository.searchGate.complete(Unit)
        waitForText(FILTERED_RESULT)

        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        assertTrue("첫 페이지를 기다리는 중이 아님", viewModel.uiState.value.isLoadingMore)
    }

    @Test
    fun emptySearchResultArrivingBeforeFilteredPageShowsMessageWithoutIndicator() {
        showScreen()
        showSearchResultThenChangeFilter(filteredResults = emptyList())

        repository.searchGate.complete(Unit)
        waitForText(NO_RESULT_TEXT)

        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        assertTrue("첫 페이지를 기다리는 중이 아님", viewModel.uiState.value.isLoadingMore)
    }

    @Test
    fun filteredPageArrivingBeforeSearchResultsKeepsCenterIndicator() {
        showScreen()
        showSearchResultThenChangeFilter()

        repository.filteredPageGate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { viewModel.uiState.value.posts.isNotEmpty() }
        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()

        repository.searchGate.complete(Unit)
        waitForText(FILTERED_RESULT)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
    }

    @Test
    fun searchResultsShowWhenFilteredPageFailsAndClearingQueryShowsEmptyMessage() {
        showScreen()
        showSearchResultThenChangeFilter()

        failFilteredPage()
        repository.searchGate.complete(Unit)
        waitForText(FILTERED_RESULT)
        assertNoEmptyText()
        indicators().assertCountEquals(0)

        clearQuery()
        waitForText(EMPTY_LIST_TEXT)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
    }

    @Test
    fun clearingQueryWhileFilteredPagePendingShowsCenterIndicator() {
        showScreen()
        showSearchResultThenChangeFilter()
        repository.searchGate.complete(Unit)
        waitForText(FILTERED_RESULT)

        clearQuery()
        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()

        repository.filteredPageGate.complete(Unit)
        waitForText(title(0, 0))
        indicators().assertCountEquals(0)
    }

    @Test
    fun filterChangeWithoutQueryShowsCenterIndicatorThenList() {
        showScreen()
        toggleSharedOnly()

        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()

        repository.filteredPageGate.complete(Unit)
        waitForText(title(0, 0))
        indicators().assertCountEquals(0)
    }

    // ---------- 필터 변경 조회 중 화면 복귀 (#968) ----------

    @Test
    fun resumeWhileFilteredPagePendingReloadsFirstPageWithCenterIndicator() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)

        leaveAndReturn(createPost = true)
        waitForPageRequests(3)
        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()

        repository.filteredPageGate.complete(Unit)
        waitForText(title(0, 0))
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        assertEquals("첫 페이지를 더 부름", 3, repository.pageRequests.get())

        // 로딩 상태가 남지 않아 끝까지 내리면 다음 페이지를 부른다
        repository.nextPageGate.complete(Unit)
        scrollToIndex(PAGE_SIZE - 1)
        composeRule.waitUntil(WAIT_MS) { viewModel.uiState.value.posts.size == PAGE_SIZE * 2 }
    }

    @Test
    fun failureAfterResumeClearsIndicatorAndShowsEmptyMessage() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)
        leaveAndReturn(createPost = true)
        waitForPageRequests(3)

        failFilteredPage()
        waitForText(EMPTY_LIST_TEXT)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        // 안내 토스트는 loadInitial()의 실패 처리에서만 hasMore = false와 함께 보낸다 — 조용한 새로고침의 실패가 아님을 이 값으로 본다
        assertFalse("첫 페이지 조회의 실패 처리가 아님", viewModel.uiState.value.hasMore)
    }

    @Test
    fun resumeDuringSearchKeepsResultsAndClearingQueryShowsCenterIndicator() {
        showScreen()
        showSearchResultThenChangeFilter()
        repository.searchGate.complete(Unit)
        waitForText(FILTERED_RESULT)
        waitForPageRequests(2)

        leaveAndReturn(createPost = true)
        waitForPageRequests(3)
        waitForIndicatorDelay()
        composeRule.onNodeWithText(FILTERED_RESULT).assertExists()
        indicators().assertCountEquals(0)

        clearQuery()
        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()

        repository.filteredPageGate.complete(Unit)
        waitForText(title(0, 0))
        indicators().assertCountEquals(0)
    }

    @Test
    fun resumeWithoutResyncConditionKeepsWaitingForPendingPage() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)

        leaveAndReturn(createPost = false)
        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()

        repository.filteredPageGate.complete(Unit)
        waitForText(title(0, 0))
        assertEquals("첫 페이지를 다시 부름", 2, repository.pageRequests.get())
    }

    @Test
    fun resumeDuringPullToRefreshDoesNotRestartRequest() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)
        composeRule.runOnIdle { viewModel.refresh() }
        waitForPageRequests(3)

        leaveAndReturn(createPost = true)
        assertTrue("새로고침이 취소됨", viewModel.uiState.value.isRefreshing)

        repository.filteredPageGate.complete(Unit)
        waitForText(title(0, 0))
        assertFalse(viewModel.uiState.value.isRefreshing)
        assertEquals("새로고침 중에 첫 페이지를 또 부름", 3, repository.pageRequests.get())
    }

    @Test
    fun resumeWithPostsRefreshesSilentlyWithoutIndicator() {
        showScreen()
        // 복귀 뒤 조회를 붙잡기 위해 공유글 필터로 받은 목록에서 시작한다
        repository.filteredPageGate.complete(Unit)
        toggleSharedOnly()
        composeRule.waitUntil(WAIT_MS) { viewModel.uiState.value.posts.isNotEmpty() }
        repository.filteredPageGate = CompletableDeferred()

        leaveAndReturn(createPost = true)
        waitForPageRequests(3)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        composeRule.onNodeWithText(title(0, 0)).assertExists()
        assertFalse("조용한 새로고침이 아님", viewModel.uiState.value.isLoadingMore)
    }

    // ---------- 조회 중 변경·조회 실패 뒤 화면 복귀 (#971) ----------

    @Test
    fun postCreatedWhileFilteredPagePendingIsLoadedOnResume() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)

        leave()
        createPost()
        respondFilteredPageWhileAway()
        comeBack()

        // 새 글이 빠진 목록을 보여 주면서 조용히 다시 받는다
        waitForPageRequests(3)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        composeRule.onNodeWithText(NEW_POST).assertDoesNotExist()

        repository.filteredPageGate.complete(Unit)
        // 새 글은 보던 첫 글 위에 들어가므로, 맨 위로 스크롤해야 보인다
        waitForText(NEW_POST)

        // 반영한 변경은 남지 않아 다음 복귀 때 다시 받지 않는다
        leaveAndReturn(createPost = false)
        assertPageRequestsStay(3)
    }

    @Test
    fun postDeletedWhileFilteredPagePendingIsRemovedOnResume() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)

        leave()
        repository.firstPage = repository.firstPage.drop(1)
        emitOnMain { postDeletedSignal.tryEmit("p0-0") }
        respondFilteredPageWhileAway()
        assertEquals("지운 글이 빠진 응답이 옴", "p0-0", viewModel.uiState.value.posts.first().postId)
        comeBack()

        waitForPageRequests(3)
        repository.filteredPageGate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { viewModel.uiState.value.posts.none { it.postId == "p0-0" } }
        waitForText(title(0, 1))
        composeRule.onNodeWithText(title(0, 0)).assertDoesNotExist()
    }

    @Test
    fun postCreatedWhileReloadStartedByResumeIsPendingIsLoadedOnNextResume() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)
        leaveAndReturn(createPost = true)
        waitForPageRequests(3)

        leave()
        createPost()
        respondFilteredPageWhileAway()
        comeBack()

        waitForPageRequests(4)
        repository.filteredPageGate.complete(Unit)
        waitForText(NEW_POST)
    }

    @Test
    fun postCreatedDuringPullToRefreshIsLoadedOnNextResume() {
        showFilteredList()
        composeRule.runOnIdle { viewModel.refresh() }
        waitForPageRequests(3)

        leave()
        createPost()
        respondFilteredPageWhileAway { !viewModel.uiState.value.isRefreshing }
        comeBack()

        waitForPageRequests(4)
        repository.filteredPageGate.complete(Unit)
        waitForText(NEW_POST)
    }

    @Test
    fun postCreatedDuringSilentRefreshIsLoadedOnNextResume() {
        showFilteredList()
        leaveAndReturn(createPost = true)
        waitForPageRequests(3)

        leave()
        createPost()
        comeBack()

        waitForPageRequests(4)
        repository.filteredPageGate.complete(Unit)
        waitForText(NEW_POST)
    }

    @Test
    fun resumeDuringSilentRefreshWithoutNewChangeDoesNotRestartRequest() {
        showFilteredList()
        leaveAndReturn(createPost = true)
        waitForPageRequests(3)

        leaveAndReturn(createPost = false)
        assertPageRequestsStay(3)
    }

    @Test
    fun changeSurvivesSilentRefreshCancelledByFailedPullToRefresh() {
        showFilteredList()
        leave()
        createPost()
        comeBack()
        waitForPageRequests(3)

        composeRule.runOnIdle { viewModel.refresh() }
        waitForPageRequests(4)
        repository.filteredPageFails = true
        repository.filteredPageGate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { !viewModel.uiState.value.isRefreshing }

        repository.filteredPageFails = false
        leaveAndReturn(createPost = false)
        waitForPageRequests(5)
        waitForText(NEW_POST)
    }

    @Test
    fun changeBeforeRequestDoesNotReloadAfterSuccess() {
        showScreen()
        emitOnMain { postCreatedSignal.tryEmit("new") }
        toggleSharedOnly()
        waitForPageRequests(2)
        repository.filteredPageGate.complete(Unit)
        waitForText(title(0, 0))

        leaveAndReturn(createPost = false)
        assertPageRequestsStay(2)
    }

    @Test
    fun resumeAfterFailedFilteredPageWithChangeShowsCenterIndicatorThenList() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)

        leave()
        createPost()
        failFilteredPageWhileAway()
        comeBack()

        waitForPageRequests(3)
        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()

        repository.filteredPageGate.complete(Unit)
        waitForText(NEW_POST)
        indicators().assertCountEquals(0)
    }

    @Test
    fun resumeAfterFailedFilteredPageWithoutChangeReloadsAndFailureShowsEmptyMessage() {
        showScreen()
        toggleSharedOnly()
        waitForPageRequests(2)

        leave()
        failFilteredPageWhileAway()
        comeBack()

        // 바뀐 글이 없고 60초가 지나지 않았어도, 첫 페이지를 받지 못했으므로 다시 받는다
        waitForPageRequests(3)
        waitForIndicatorDelay()
        assertOneIndicatorAtCenter()
        assertNoEmptyText()

        failFilteredPage()
        waitForText(EMPTY_LIST_TEXT)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        // 토스트를 보내는 loadInitial()의 실패 처리인지 이 값으로 본다 (시작할 때 true로 되돌린다)
        assertFalse("첫 페이지 조회의 실패 처리가 아님", viewModel.uiState.value.hasMore)
    }

    @Test
    fun resumeOnEmptyFilterRefreshesSilentlyEvenWhenItFails() {
        repository.firstPage = emptyList()
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                CommunityListScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        waitForText(EMPTY_LIST_TEXT)
        repository.filteredPageGate.complete(Unit)
        toggleSharedOnly()
        waitForPageRequests(2)
        waitForText(EMPTY_LIST_TEXT)

        // 바뀐 글이 없으면 다시 받지 않는다
        leaveAndReturn(createPost = false)
        assertPageRequestsStay(2)

        repository.filteredPageGate = CompletableDeferred()
        leaveAndReturn(createPost = true)
        waitForPageRequests(3)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        composeRule.onNodeWithText(EMPTY_LIST_TEXT).assertExists()

        // 실패해도 받은 적이 있는 빈 목록이므로, 다음 복귀도 조용히 갱신한다
        repository.filteredPageFails = true
        repository.filteredPageGate.complete(Unit)
        Thread.sleep(SETTLE_MS)
        repository.filteredPageGate = CompletableDeferred()
        leaveAndReturn(createPost = false)
        waitForPageRequests(4)
        waitForIndicatorDelay()
        indicators().assertCountEquals(0)
        composeRule.onNodeWithText(EMPTY_LIST_TEXT).assertExists()
    }

    // ---------- 받아 둔 검색 결과 다시 쓰기 (#837) ----------

    @Test
    fun changingOnlyQueryFiltersReceivedResultsWithoutRequest() {
        showSearchResults()

        replaceQuery("바나나")
        waitForText(BANANA)
        composeRule.onNodeWithText(APPLE).assertDoesNotExist()
        assertFalse("검색 로딩이 시작됨", viewModel.uiState.value.isSearchLoading)
        assertSearchRequestsStay(1)
    }

    @Test
    fun failedSearchIsRequestedAgainOnNextQueryChange() {
        repository.searchFails = true
        repository.searchGate.complete(Unit)
        showScreen()
        search("사과")
        waitForText(NO_RESULT_TEXT)

        repository.searchFails = false
        repository.searchResults = listOf(post("s1", APPLE))
        replaceQuery("사")
        waitForText(APPLE)
        assertEquals(2, repository.searchRequests.get())
    }

    @Test
    fun pullToRefreshDuringSearchKeepsResultsAndRefreshingUntilNewResultsArrive() {
        showSearchResults()
        repository.searchGate = CompletableDeferred()
        repository.searchResults = listOf(post("s3", NEW_POST))

        composeRule.runOnIdle { viewModel.refresh() }
        waitForPageRequests(2)
        Thread.sleep(SETTLE_MS)
        composeRule.onNodeWithText(APPLE).assertExists()
        assertTrue("검색 결과가 오기 전에 새로고침이 끝남", viewModel.uiState.value.isRefreshing)

        replaceQuery("새로")
        repository.searchGate.complete(Unit)
        waitForText(NEW_POST)
        composeRule.waitUntil(WAIT_MS) { !viewModel.uiState.value.isRefreshing }
        assertSearchRequestsStay(2)
    }

    @Test
    fun failedPullToRefreshDuringSearchKeepsResultsAndRequestsAgainOnNextQueryChange() {
        showSearchResults()
        repository.searchFails = true

        composeRule.runOnIdle { viewModel.refresh() }
        composeRule.waitUntil(WAIT_MS) { repository.searchRequests.get() == 2 && !viewModel.uiState.value.isRefreshing }
        composeRule.onNodeWithText(APPLE).assertExists()

        repository.searchFails = false
        replaceQuery("바나나")
        composeRule.waitUntil(WAIT_MS) { repository.searchRequests.get() == 3 }
        waitForText(BANANA)
    }

    @Test
    fun changingQueryShowsReusedResultsFromTop() {
        showLongSearchResults()
        scrollToIndex(LONG_COUNT - 1)

        // 보던 글이 새 결과에도 있어도, 그 앞에 새로 들어온 글부터 보인다
        replaceQuery("과")
        waitForTopResult("배과 0")

        // 맨 위에서 보던 글 앞에 다른 글이 들어오는 경우
        replaceQuery("사과")
        waitForTopResult("사과 0")
        replaceQuery("과")
        waitForTopResult("배과 0")
        assertSearchRequestsStay(1)
    }

    @Test
    fun searchingAgainAfterScrollingListShowsReusedResultsFromTop() {
        showLongSearchResults()
        clearQuery()
        waitForText(title(0, 0))
        scrollToIndex(PAGE_SIZE - 1)

        search("사과")
        waitForTopResult("사과 0")
        assertSearchRequestsStay(1)
    }

    @Test
    fun resumeKeepsScrollPositionOfSearchResults() {
        showLongSearchResults()
        scrollToIndex(LONG_COUNT / 2)
        val position = "사과 ${LONG_COUNT / 2}"
        composeRule.onNodeWithText(position).assertIsDisplayed()

        leaveAndReturn(createPost = false)
        composeRule.onNodeWithText(position).assertIsDisplayed()
    }

    @Test
    fun filterChangeWhileRefreshWaitsForSearchStillLoadsNextPage() {
        showSearchResults()
        repository.searchGate = CompletableDeferred()
        repository.filteredPageGate.complete(Unit)
        composeRule.runOnIdle { viewModel.refresh() }
        waitForPageRequests(2)
        Thread.sleep(SETTLE_MS)
        assertTrue("검색을 기다리는 중이 아님", viewModel.uiState.value.isRefreshing)

        toggleSharedOnly()
        waitForPageRequests(3)
        clearQuery()
        waitForText(title(0, 0))
        assertFalse("다음 페이지 차단이 남음", viewModel.uiState.value.suppressLoadMore)
        scrollToIndex(PAGE_SIZE - 1)
        waitForPageRequests(4)
    }

    // ---------- 차단 목록을 받지 못한 뒤 화면 복귀 (#873) ----------

    /** 상세에서 다시 시도해 복구하고 돌아온 경우도 같은 경로다 */
    @Test
    fun resumeAfterBlockedUsersFailureShowsPostsWithoutBlockedAuthor() {
        currentUser.value = User.create().copy(uid = "me")
        blockedUsers = Result.Failure(AppError.Permission())
        val blockedPost = post("blocked", BLOCKED_POST).let { it.copy(author = it.author.copy(id = "bad")) }
        repository.firstPage = listOf(blockedPost) + repository.firstPage
        showScreen(waitFor = LOAD_FAILED_TEXT)
        composeRule.onNodeWithText(title(0, 0)).assertDoesNotExist()

        leave()
        blockedUsers = Result.Success(listOf(BlockedUser.create("bad", "나쁜", "1")))
        comeBack()

        waitForText(title(0, 0))
        composeRule.onNodeWithText(BLOCKED_POST).assertDoesNotExist()
        composeRule.onNodeWithText(LOAD_FAILED_TEXT).assertDoesNotExist()
        assertEquals("이미 받은 첫 페이지를 또 부름", 1, repository.pageRequests.get())
    }

    // ---------- 도우미 ----------

    /** 화면을 나갔다(STOP) 돌아온다(RESUME). [createPost]면 나간 사이 새 글을 등록해, 복귀 때 다시 받는 조건을 만든다 */
    private fun leaveAndReturn(createPost: Boolean) {
        leave()
        if (createPost) emitOnMain { postCreatedSignal.tryEmit("new") }
        comeBack()
    }

    private fun leave() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
    }

    private fun comeBack() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
    }

    private fun emitOnMain(emit: () -> Boolean) {
        composeRule.activityRule.scenario.onActivity { assertTrue("글 변경 신호를 보내지 못함", emit()) }
    }

    /** 새 글을 등록한다. 이 뒤에 시작한 조회의 응답에만 새 글이 들어간다 */
    private fun createPost() {
        repository.firstPage = listOf(post("new", NEW_POST)) + repository.firstPage
        emitOnMain { postCreatedSignal.tryEmit("new") }
    }

    /** "공유글만 보기" 목록을 받아 둔 상태로 만들고, 다음 조회를 다시 붙잡는다 */
    private fun showFilteredList() {
        showScreen()
        repository.filteredPageGate.complete(Unit)
        toggleSharedOnly()
        composeRule.waitUntil(WAIT_MS) { viewModel.uiState.value.posts.isNotEmpty() }
        repository.filteredPageGate = CompletableDeferred()
    }

    /** 화면을 나가 있는 동안 붙잡아 둔 첫 페이지가 응답하게 하고([isDone]이 될 때까지 기다림), 다음 조회를 다시 붙잡는다 */
    private fun respondFilteredPageWhileAway(
        isDone: () -> Boolean = { viewModel.uiState.value.posts.isNotEmpty() }
    ) {
        repository.filteredPageGate.complete(Unit)
        waitWhileAway(isDone)
        repository.filteredPageGate = CompletableDeferred()
    }

    private fun failFilteredPageWhileAway() {
        repository.filteredPageFails = true
        respondFilteredPageWhileAway { !viewModel.uiState.value.isLoadingMore }
        assertTrue("첫 페이지 조회가 실패하지 않음", viewModel.uiState.value.posts.isEmpty())
        repository.filteredPageFails = false
    }

    /** 화면이 멈춰 있는 동안에는 Compose를 기다리지 않고 상태만 본다 */
    private fun waitWhileAway(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!condition()) {
            assertTrue("나가 있는 동안 조회가 끝나지 않음", System.currentTimeMillis() < deadline)
            Thread.sleep(10)
        }
    }

    /** 요청은 다른 스레드에서 나가므로 잠시 기다린 뒤에도 [count]번인지 본다 */
    private fun assertPageRequestsStay(count: Int) {
        Thread.sleep(SETTLE_MS)
        composeRule.waitForIdle()
        assertEquals("첫 페이지를 다시 부름", count, repository.pageRequests.get())
    }

    /** 요청은 다른 스레드에서 나가므로 [count]번이 될 때까지 기다린다 */
    private fun waitForPageRequests(count: Int) {
        composeRule.waitUntil(WAIT_MS) { repository.pageRequests.get() == count }
    }

    /** 검색 결과를 띄운 뒤 "공유글만 보기"를 켜고, 새 필터의 첫 페이지와 검색 응답을 모두 기다리는 상태로 둔다 */
    private fun showSearchResultThenChangeFilter(
        filteredResults: List<Post> = listOf(post("s2", FILTERED_RESULT))
    ) {
        repository.searchResults = listOf(post("s1", "사과 하나"))
        repository.searchGate.complete(Unit)
        search("사과")
        waitForText("사과 하나")

        repository.searchResults = filteredResults
        repository.searchGate = CompletableDeferred()
        toggleSharedOnly()
        composeRule.onNodeWithText("사과 하나").assertDoesNotExist()
    }

    private fun toggleSharedOnly() {
        composeRule.onNodeWithText("공유글만 보기").performClick()
        composeRule.waitForIdle()
    }

    private fun failFilteredPage() {
        repository.filteredPageFails = true
        repository.filteredPageGate.complete(Unit)
        composeRule.waitUntil(WAIT_MS) { !viewModel.uiState.value.isLoadingMore }
        assertTrue("첫 페이지 조회가 실패하지 않음", viewModel.uiState.value.posts.isEmpty())
    }

    /** 가운데 표시는 300ms 뒤에 보이므로, 표시가 있는지·없는지 보기 전에 그 시간을 넘긴다 */
    private fun waitForIndicatorDelay() {
        composeRule.mainClock.advanceTimeBy(INLINE_LOADING_SHOW_DELAY_MS * 2)
        composeRule.waitForIdle()
    }

    private fun assertNoEmptyText() {
        composeRule.onNodeWithText(EMPTY_LIST_TEXT).assertDoesNotExist()
        composeRule.onNodeWithText(NO_RESULT_TEXT).assertDoesNotExist()
    }

    private fun assertOneIndicatorAtCenter() {
        indicators().assertCountEquals(1)
        val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val indicator = indicatorBounds()
        assertEquals("가로 가운데가 아님", screen.center.x, indicator.center.x, 2f)
        assertTrue("목록 맨 위에 보임: $indicator / 화면 $screen", indicator.center.y > screen.height * 0.4f)
    }

    private fun showScreen(waitFor: String = title(0, 0)) {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                CommunityListScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        waitForText(waitFor)
    }

    /** 목록을 끝까지 내려 두 번째 페이지를 요청하고, 응답을 기다리는 상태로 둔다 */
    private fun startLoadingMore() {
        scrollToIndex(PAGE_SIZE - 1)
        composeRule.waitUntil(WAIT_MS) { repository.pageRequests.get() == 2 }
        composeRule.waitForIdle()
        scrollToIndex(PAGE_SIZE)
        assertTrue("다음 페이지를 불러오는 중이 아님", viewModel.uiState.value.isLoadingMore)
    }

    private fun scrollToIndex(index: Int) {
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
        composeRule.waitForIdle()
    }

    private fun search(query: String) {
        composeRule.onNode(hasSetTextAction()).performTextInput(query)
    }

    private fun replaceQuery(query: String) {
        composeRule.onNode(hasSetTextAction()).performTextReplacement(query)
    }

    /** "사과"로 검색해 [APPLE]이 보이는 상태로 만든다. 받은 결과에는 [BANANA]도 있다 */
    private fun showSearchResults() {
        repository.searchResults = listOf(post("s1", APPLE), post("s2", BANANA))
        repository.searchGate.complete(Unit)
        showScreen()
        search("사과")
        waitForText(APPLE)
    }

    /** "사과"로 검색해 한 화면을 넘는 결과를 보여 준다. 받은 결과의 맨 앞에는 "과"로 검색할 때만 나오는 글이 있다 */
    private fun showLongSearchResults() {
        repository.searchResults = List(3) { post("n$it", "배과 $it") } + List(LONG_COUNT) { post("s$it", "사과 $it") }
        repository.searchGate.complete(Unit)
        showScreen()
        search("사과")
        waitForTopResult("사과 0")
    }

    private fun waitForTopResult(title: String) {
        waitForText(title)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(title).assertIsDisplayed()
    }

    /** 디바운스(300ms)가 지나도 검색 요청이 늘지 않는지 본다 */
    private fun assertSearchRequestsStay(count: Int) {
        Thread.sleep(SETTLE_MS)
        composeRule.waitForIdle()
        assertEquals("검색을 다시 요청함", count, repository.searchRequests.get())
    }

    private fun clearQuery() {
        composeRule.onNodeWithContentDescription("초기화").performClick()
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(WAIT_MS) {
            composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun indicators() = composeRule.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

    private fun indicatorBounds(): Rect = indicators().fetchSemanticsNodes().single().boundsInRoot

    private fun assertOneIndicatorBelowPosts() {
        indicators().assertCountEquals(1)
        val lastPost = composeRule.onNodeWithText(title(0, PAGE_SIZE - 1)).fetchSemanticsNode().boundsInRoot
        assertTrue("하단 표시가 마지막 글 아래가 아님", indicatorBounds().top >= lastPost.bottom)
    }

    /**
     * 첫 페이지는 바로, 두 번째 페이지부터는 [nextPageGate], 검색은 [searchGate]가 열린 뒤 응답한다.
     * "공유글만 보기"를 켠 첫 페이지는 [filteredPageGate]가 열린 뒤 응답하고, [filteredPageFails]면 실패한다
     */
    private class GatedRepository : CommunityRepository by unused() {
        val nextPageGate = CompletableDeferred<Unit>()
        val pageRequests = AtomicInteger(0)

        // 응답한 뒤 다음 조회를 다시 붙잡을 수 있게 바꿔 끼운다
        @Volatile
        var filteredPageGate = CompletableDeferred<Unit>()

        // 검색을 한 번 응답한 뒤 다음 검색을 다시 붙잡을 수 있게 바꿔 끼운다
        @Volatile
        var searchGate = CompletableDeferred<Unit>()

        @Volatile
        var filteredPageFails = false

        // 서버에 있는 첫 페이지. 조회를 시작할 때의 값으로 응답해, 조회 중에 바뀐 글은 응답에 빠진다
        @Volatile
        var firstPage: List<Post> = List(PAGE_SIZE) { post("p0-$it", title(0, it)) }

        @Volatile
        var searchResults: List<Post> = emptyList()

        val searchRequests = AtomicInteger(0)

        @Volatile
        var searchFails = false

        override suspend fun loadPostPage(
            cursor: Long?,
            pageSize: Int,
            tagIds: List<String>,
            sharedOnly: Boolean
        ): Result<PostPage> {
            val page = (cursor ?: 0L).toInt()
            val items = if (page == 0) firstPage else List(PAGE_SIZE) { post("p$page-$it", title(page, it)) }
            val gate = filteredPageGate
            pageRequests.incrementAndGet()
            if (page > 0) nextPageGate.await()
            if (page == 0 && sharedOnly) {
                gate.await()
                if (filteredPageFails) return Result.Failure(AppError.Network())
            }
            return Result.Success(PostPage(items = items, nextCursor = page + 1L, hasMore = items.isNotEmpty()))
        }

        override suspend fun getAllPosts(tagIds: List<String>, sharedOnly: Boolean): Result<AllPosts> {
            searchRequests.incrementAndGet()
            searchGate.await()
            return if (searchFails) Result.Failure(AppError.Network()) else Result.Success(AllPosts(searchResults, isFromCache = false))
        }
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val WAIT_MS = 5_000L
        const val LONG_COUNT = 30
        const val SETTLE_MS = 500L
        const val NO_RESULT_TEXT = "검색어에 해당하는 게시글이 없어요"
        const val EMPTY_LIST_TEXT = "찾으시는 게시글이 없어요"
        const val LOAD_FAILED_TEXT = "게시글을 불러오지 못했어요."
        const val BLOCKED_POST = "차단한 사용자의 글"
        const val NEW_POST = "새로 쓴 글"
        const val FILTERED_RESULT = "사과 공유글"
        const val APPLE = "사과 하나"
        const val BANANA = "바나나 하나"

        fun title(page: Int, index: Int) = "글 $page-$index"

        fun post(id: String, title: String) = Post.createOriginal(
            author = PostAuthor(id = "author", nickname = "작성자", profileImg = "1"),
            title = title,
            content = "",
            tag = Tag()
        ).copy(postId = id)
    }
}

/** 이 테스트에서 부르지 않는 메서드만 있는 저장소. 불리면 바로 실패시킨다 */
private inline fun <reified T : Any> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
        when (method.name) {
            "toString" -> "unused ${T::class.java.simpleName}"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> throw UnsupportedOperationException("테스트에서 쓰지 않는 메서드: ${method.name}")
        }
    } as T
