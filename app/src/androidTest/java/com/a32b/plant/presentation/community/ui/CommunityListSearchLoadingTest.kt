package com.a32b.plant.presentation.community.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.domain.community.PostUpdate
import com.a32b.plant.domain.community.PostUpdateObserver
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 다음 페이지를 불러오는 중에 검색할 때의 로딩 표시 확인 (#835)
 *
 * 두 번째 페이지와 검색 응답을 gate로 붙잡아 느린 응답을 만들고, 로딩 표시 개수·위치와 페이지 요청 횟수를 본다.
 */
@RunWith(AndroidJUnit4::class)
class CommunityListSearchLoadingTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val repository = GatedRepository()
    private val viewModel by lazy {
        CommunityListViewModel(
            repository = repository,
            postUpdateObserver = object : PostUpdateObserver {
                override val event: Flow<PostUpdate> = emptyFlow()
                override val postCreated: Flow<String> = emptyFlow()
                override val postDeleted: Flow<String> = emptyFlow()
            },
            observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(
                blockRepository = unused<BlockRepository>(),
                // 로그인하지 않은 상태 → 차단 목록은 빈 목록
                userRepository = object : UserRepository by unused() {
                    override val currentUser = MutableStateFlow<User?>(null)
                }
            )
        )
    }

    @After
    fun tearDown() {
        repository.nextPageGate.complete(Unit)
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
        indicators().assertCountEquals(1)
        val screen = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val indicator = indicatorBounds()
        assertEquals("가로 가운데가 아님", screen.center.x, indicator.center.x, 2f)
        assertTrue("목록 맨 위에 보임: $indicator / 화면 $screen", indicator.center.y > screen.height * 0.4f)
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
        assertEquals("검색 중에 다음 페이지를 부름", 2, repository.pageRequests.get())

        clearQuery()
        waitForText(title(0, 0))
        composeRule.waitForIdle()
        assertEquals("검색어를 지우자마자 다음 페이지를 부름", 2, repository.pageRequests.get())

        scrollToIndex(PAGE_SIZE * 2 - 1)
        composeRule.waitUntil(WAIT_MS) { repository.pageRequests.get() == 3 }
    }

    // ---------- 도우미 ----------

    private fun showScreen() {
        composeRule.setContent {
            PlantTheme(darkTheme = false) {
                CommunityListScreen(navController = rememberNavController(), viewModel = viewModel)
            }
        }
        waitForText(title(0, 0))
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

    /** 첫 페이지는 바로, 두 번째 페이지부터는 [nextPageGate], 검색은 [searchGate]가 열린 뒤 응답한다 */
    private class GatedRepository : CommunityRepository by unused() {
        val nextPageGate = CompletableDeferred<Unit>()
        val searchGate = CompletableDeferred<Unit>()
        val pageRequests = AtomicInteger(0)

        @Volatile
        var searchResults: List<Post> = emptyList()

        override suspend fun loadPostPage(
            cursor: Long?,
            pageSize: Int,
            tagIds: List<String>,
            sharedOnly: Boolean
        ): Result<PostPage> {
            pageRequests.incrementAndGet()
            val page = (cursor ?: 0L).toInt()
            if (page > 0) nextPageGate.await()
            val items = List(PAGE_SIZE) { post("p$page-$it", title(page, it)) }
            return Result.Success(PostPage(items = items, nextCursor = page + 1L, hasMore = true))
        }

        override suspend fun getAllPosts(tagIds: List<String>, sharedOnly: Boolean): Result<List<Post>> {
            searchGate.await()
            return Result.Success(searchResults)
        }
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val WAIT_MS = 5_000L
        const val NO_RESULT_TEXT = "검색어에 해당하는 게시글이 없어요"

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
