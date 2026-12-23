package com.a32b.plant.presentation.community.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.BlockedUser
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommentUser
import com.a32b.plant.domain.model.HiddenPostContent
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.repository.CommunityReportRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.ReportReason
import com.a32b.plant.domain.usecase.community.AddCommentUseCase
import com.a32b.plant.domain.usecase.community.BlockUserUseCase
import com.a32b.plant.domain.usecase.community.CreateCommunityReportUseCase
import com.a32b.plant.domain.usecase.community.ObserveBlockedUsersUseCase
import com.a32b.plant.domain.usecase.community.ToggleBookmarkUseCase
import com.a32b.plant.domain.usecase.community.ToggleLikeUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeBlockRepository
import com.a32b.plant.fake.FakeCommunityRepository
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.RecordingPostUpdateNotifier
import com.a32b.plant.presentation.community.CommunityConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 게시글 상세의 사용자 차단 (#660) */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityDetailViewModelBlockTest {

    @Test
    fun `차단한 사용자의 댓글은 화면 목록에서만 빠지고 전체 목록은 유지한다`() = runDetailTest(
        initiallyBlocked = listOf(blocked("bad"))
    ) { _, viewModel, _ ->
        assertEquals(listOf("c-ok", "c-mine"), viewModel.visibleComments.value.map { it.commentId })
        assertEquals(3, viewModel.uiState.value.commentList.size)
        assertFalse(viewModel.isPostAuthorBlocked.value)
    }

    @Test
    fun `댓글 작성자를 차단하면 그 사용자 댓글이 사라지고 화면에 남는다`() = runDetailTest { blockRepository, viewModel, events ->
        viewModel.openCommentAuthorBlockDialog(viewModel.visibleComments.value.first { it.user.uid == "bad" })
        assertEquals("bad", viewModel.uiState.value.blockTarget?.uid)

        viewModel.confirmBlock()
        runCurrent()

        assertEquals(listOf(ME to "bad"), blockRepository.blockCalls.map { it.first to it.second.uid })
        assertEquals("나쁜", blockRepository.blockCalls.single().second.nickname)
        assertFalse(viewModel.visibleComments.value.any { it.user.uid == "bad" })
        assertNull(viewModel.uiState.value.blockTarget)
        assertFalse(viewModel.uiState.value.isBlockSubmitting)
        assertEquals(listOf<CommunityDetailEvent>(CommunityDetailEvent.ShowToast("차단했어요")), events)
    }

    @Test
    fun `게시글 작성자를 차단하면 목록으로 돌아간다`() = runDetailTest { blockRepository, viewModel, events ->
        viewModel.openPostAuthorBlockDialog()
        viewModel.confirmBlock()
        runCurrent()

        assertEquals(AUTHOR, blockRepository.blockCalls.single().second.uid)
        assertTrue(viewModel.isPostAuthorBlocked.value)
        assertEquals(
            listOf(CommunityDetailEvent.ShowToast("차단했어요"), CommunityDetailEvent.NavigateBack),
            events
        )
    }

    @Test
    fun `오프라인 등으로 서버 응답이 없어도 바로 숨기고 대기 안내를 띄운다`() = runDetailTest(
        blockResult = Result.Success(SaveResult.Pending)
    ) { _, viewModel, events ->
        viewModel.openCommentAuthorBlockDialog(viewModel.visibleComments.value.first { it.user.uid == "bad" })
        viewModel.confirmBlock()
        runCurrent()

        assertFalse(viewModel.visibleComments.value.any { it.user.uid == "bad" })
        assertEquals(listOf<CommunityDetailEvent>(CommunityDetailEvent.ShowToast(CommunityConstants.WRITE_PENDING_MESSAGE)), events)
    }

    @Test
    fun `차단이 실패하면 다이얼로그를 유지하고 안내한다`() = runDetailTest(
        blockResult = Result.Failure(com.a32b.plant.domain.error.AppError.Custom("차단에 실패했어요."))
    ) { _, viewModel, events ->
        viewModel.openPostAuthorBlockDialog()
        viewModel.confirmBlock()
        runCurrent()

        assertEquals(AUTHOR, viewModel.uiState.value.blockTarget?.uid)
        assertFalse(viewModel.uiState.value.isBlockSubmitting)
        assertEquals(listOf<CommunityDetailEvent>(CommunityDetailEvent.ShowToast("차단에 실패했어요.")), events)
    }

    @Test
    fun `내 댓글과 서버 반영 전 임시 댓글은 차단 창을 열지 않는다`() = runDetailTest { blockRepository, viewModel, _ ->
        viewModel.openCommentAuthorBlockDialog(viewModel.visibleComments.value.first { it.user.uid == ME })
        assertNull(viewModel.uiState.value.blockTarget)

        viewModel.openCommentAuthorBlockDialog(
            Comment.createPending("pending1", CommentUser("other", "다른", "1"), "등록 중", 0L)
        )
        assertNull(viewModel.uiState.value.blockTarget)
        assertTrue(blockRepository.blockCalls.isEmpty())
    }

    @Test
    fun `내 글에서는 게시글 작성자 차단 창을 열지 않는다`() = runDetailTest(postAuthor = ME) { _, viewModel, _ ->
        viewModel.openPostAuthorBlockDialog()
        assertNull(viewModel.uiState.value.blockTarget)
    }

    @Test
    fun `차단한 사용자의 글로 직접 들어오면 차단 안내 상태가 된다`() = runDetailTest(
        initiallyBlocked = listOf(blocked(AUTHOR))
    ) { _, viewModel, _ ->
        assertTrue(viewModel.isPostAuthorBlocked.value)
    }

    @Test
    fun `차단을 해제하면 숨겼던 글과 댓글이 다시 보인다`() = runDetailTest(
        initiallyBlocked = listOf(blocked(AUTHOR), blocked("bad"))
    ) { blockRepository, viewModel, _ ->
        assertTrue(viewModel.isPostAuthorBlocked.value)
        blockRepository.blockedOf(ME).value = emptyList()
        runCurrent()

        assertFalse(viewModel.isPostAuthorBlocked.value)
        assertEquals(3, viewModel.visibleComments.value.size)
    }

    // 누구를 차단했는지 모르면 글·댓글을 보여 주지 않는다 (#873)
    @Test
    fun `차단 목록을 받지 못하면 댓글을 하나도 보내지 않고, 다시 시도하는 동안에도 가린다`() = runDetailTest(
        initiallyBlocked = listOf(blocked("bad")),
        observeFailure = Result.Failure(AppError.Permission())
    ) { blockRepository, viewModel, _ ->
        assertFalse(viewModel.isLoading.value)
        assertTrue(viewModel.uiState.value.isBlockedUsersFailed)
        assertTrue(viewModel.visibleComments.value.isEmpty())

        // 다시 시도 중에도 계속 가린다
        blockRepository.observeFailure = null
        blockRepository.emitsBlockedUsers = false
        viewModel.retryBlockedUsers()
        runCurrent()
        assertTrue(viewModel.uiState.value.isBlockedUsersFailed)
        assertTrue(viewModel.uiState.value.isBlockedUsersRetrying)
        assertTrue(viewModel.visibleComments.value.isEmpty())
        viewModel.retryBlockedUsers() // 진행 중에는 다시 시작하지 않는다
        assertEquals(2, blockRepository.observedUids.size)
    }

    @Test
    fun `차단 목록 다시 시도가 성공하면 차단한 댓글만 빼고 보여 준다`() = runDetailTest(
        initiallyBlocked = listOf(blocked("bad")),
        observeFailure = Result.Failure(AppError.Permission())
    ) { blockRepository, viewModel, _ ->
        viewModel.retryBlockedUsers()
        runCurrent()
        assertTrue(viewModel.uiState.value.isBlockedUsersFailed)
        assertFalse(viewModel.uiState.value.isBlockedUsersRetrying)

        blockRepository.observeFailure = null
        viewModel.retryBlockedUsers()
        runCurrent()

        assertFalse(viewModel.uiState.value.isBlockedUsersFailed)
        assertEquals(listOf("c-ok", "c-mine"), viewModel.visibleComments.value.map { it.commentId })
    }

    // 서버가 비운 제목("")이 내 활동에 빈 줄로 남지 않아야 한다 (#635)
    @Test
    fun `숨긴 글을 좋아요·북마크하면 내 활동 제목으로 숨김 문구를 넘긴다`() = runDetailTest(
        editPost = { it.copy(title = "", content = "", isHidden = true) }
    ) { _, viewModel, _ ->
        viewModel.toggleLike()
        viewModel.toggleBookmark()
        advanceUntilIdle()

        assertEquals(List(2) { CommunityConstants.BLIND_TITLE_MESSAGE }, communityRepository.reactionTitles)
    }

    @Test
    fun `숨기지 않은 글은 원래 제목을 넘긴다`() = runDetailTest { _, viewModel, _ ->
        viewModel.toggleLike()
        viewModel.toggleBookmark()
        advanceUntilIdle()

        assertEquals(List(2) { "제목" }, communityRepository.reactionTitles)
    }

    // ---------- 숨긴 내 글·댓글의 원래 내용 (#635) ----------

    @Test
    fun `숨긴 내 글과 내 댓글은 원래 내용을 받고, 숨김이 풀리면 비운다`() = runDetailTest(
        postAuthor = ME,
        editPost = { it.copy(title = "", content = "", isHidden = true) },
        editComment = { it.copy(content = "", isHidden = true) },
        prepare = {
            myHiddenPostResult = Result.Success(HIDDEN_POST)
            myHiddenCommentsResult = Result.Success(mapOf("c-mine" to "원래 댓글"))
        }
    ) { _, viewModel, _ ->
        assertEquals(HIDDEN_POST, viewModel.uiState.value.myHiddenPost)
        assertEquals(mapOf("c-mine" to "원래 댓글"), viewModel.uiState.value.myHiddenComments)
        // 블라인드 판정은 그대로다 (수정·검색 차단 유지)
        assertTrue(viewModel.post.value!!.isBlind)

        communityRepository.postDetailResult = Result.Success(post(ME))
        communityRepository.commentsResult = Result.Success(listOf(comment("c-mine", ME, "나")))
        viewModel.refresh()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.myHiddenPost)
        assertTrue(viewModel.uiState.value.myHiddenComments.isEmpty())
    }

    @Test
    fun `숨긴 내 댓글은 수정을 시작하지 않고, 숨기지 않은 댓글은 시작한다`() = runDetailTest(
        editComment = { if (it.user.uid == ME) it.copy(content = "", isHidden = true) else it },
        prepare = { myHiddenCommentsResult = Result.Success(mapOf("c-mine" to "원래 댓글")) }
    ) { _, viewModel, _ ->
        val hidden = viewModel.uiState.value.commentList.first { it.commentId == "c-mine" }
        viewModel.startEditComment(hidden)
        assertNull(viewModel.uiState.value.editingCommentId)

        viewModel.startEditComment(hidden.copy(content = "댓글", isHidden = false))
        assertEquals("c-mine", viewModel.uiState.value.editingCommentId)
    }

    // 결과를 넣지 않은 Fake는 부르면 실패하므로, 통과하면 조회하지 않은 것이다
    @Test
    fun `남의 숨긴 글과 댓글은 원래 내용을 조회하지 않는다`() = runDetailTest(
        editPost = { it.copy(title = "", content = "", isHidden = true) },
        editComment = { if (it.user.uid == ME) it else it.copy(content = "", isHidden = true) }
    ) { _, viewModel, _ ->
        assertNull(viewModel.uiState.value.myHiddenPost)
        assertTrue(viewModel.uiState.value.myHiddenComments.isEmpty())
    }

    @Test
    fun `원래 내용 조회가 실패하면 안내 없이 숨김 문구로 두고, 이미 받은 내용은 유지한다`() = runDetailTest(
        postAuthor = ME,
        editPost = { it.copy(title = "", content = "", isHidden = true) },
        prepare = { myHiddenPostResult = Result.Failure(AppError.Permission()) }
    ) { _, viewModel, events ->
        assertNull(viewModel.uiState.value.myHiddenPost)

        communityRepository.myHiddenPostResult = Result.Success(HIDDEN_POST)
        viewModel.refresh()
        advanceUntilIdle()
        communityRepository.myHiddenPostResult = Result.Failure(AppError.Network())
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(HIDDEN_POST, viewModel.uiState.value.myHiddenPost)
        assertTrue(events.isEmpty())
    }

    // ---------- 도우미 ----------

    private lateinit var communityRepository: FakeCommunityRepository

    private fun runDetailTest(
        editPost: (Post) -> Post = { it },
        editComment: (Comment) -> Comment = { it },
        prepare: FakeCommunityRepository.() -> Unit = {},
        postAuthor: String = AUTHOR,
        initiallyBlocked: List<BlockedUser> = emptyList(),
        blockResult: Result<SaveResult> = Result.Success(SaveResult.Saved),
        observeFailure: Result.Failure? = null,
        block: suspend TestScope.(FakeBlockRepository, CommunityDetailViewModel, List<CommunityDetailEvent>) -> Unit
    ) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        try {
            Dispatchers.setMain(dispatcher)
            val userRepository = FakeUserRepository(User.create().copy(uid = ME, nickname = "나", profileImg = "1"))
            val ensureCurrentUser = EnsureCurrentUserUseCase(
                userRepository,
                object : SessionExpiredNotifier {
                    override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
                }
            )
            communityRepository = FakeCommunityRepository(
                postDetailResult = Result.Success(editPost(post(postAuthor))),
                commentsResult = Result.Success(
                    listOf(comment("c-bad", "bad", "나쁜"), comment("c-ok", "ok", "좋은"), comment("c-mine", ME, "나"))
                        .map(editComment)
                )
            ).apply(prepare)
            val blockRepository = FakeBlockRepository(blockResult = blockResult)
            blockRepository.blockedOf(ME).value = initiallyBlocked
            blockRepository.observeFailure = observeFailure

            val viewModel = CommunityDetailViewModel(
                repository = communityRepository,
                addCommentUseCase = AddCommentUseCase(communityRepository, ensureCurrentUser),
                toggleLikeUseCase = ToggleLikeUseCase(communityRepository, ensureCurrentUser),
                toggleBookmarkUseCase = ToggleBookmarkUseCase(communityRepository, ensureCurrentUser),
                createCommunityReportUseCase = CreateCommunityReportUseCase(UnusedReportRepository, ensureCurrentUser),
                blockUserUseCase = BlockUserUseCase(blockRepository, ensureCurrentUser),
                observeBlockedUsersUseCase = ObserveBlockedUsersUseCase(blockRepository, userRepository),
                ensureCurrentUserUseCase = ensureCurrentUser,
                postUpdateNotifier = RecordingPostUpdateNotifier(),
                networkMonitor = OnlineNetworkMonitor,
                savedStateHandle = SavedStateHandle(mapOf("postId" to POST_ID))
            )
            val events = mutableListOf<CommunityDetailEvent>()
            // visibleComments·isPostAuthorBlocked는 구독하지 않는다 — 화면이 구독하기 전(첫 화면)에도 값이 맞아야 하므로
            val collectors = launch(dispatcher) { viewModel.event.collect { events += it } }
            advanceUntilIdle()   // loadInitial (차단 목록 대기 포함)
            events.clear()       // 첫 로드는 안내를 보내지 않지만, 테스트 대상 이벤트만 보도록 비운다

            block(blockRepository, viewModel, events)

            collectors.cancel()
            viewModel.viewModelScope.cancel()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private object OnlineNetworkMonitor : NetworkMonitor {
        override fun isOnline() = true
        override fun observeIsOnline() = flowOf(true)
    }

    private object UnusedReportRepository : CommunityReportRepository {
        override suspend fun createReport(
            reporterUid: String, targetType: String, targetId: String,
            parentPostId: String?, reason: ReportReason, detail: String?
        ): Result<Unit> = error("Unused")
    }

    private fun blocked(uid: String) = BlockedUser(uid = uid, nickname = "닉네임$uid", profileImg = "1", createdAt = 0L)

    private fun post(authorId: String) = Post.createOriginal(
        author = PostAuthor(id = authorId, nickname = "작성자", profileImg = "1"),
        title = "제목",
        content = "내용",
        tag = Tag(id = "tag1", name = "공부")
    ).copy(postId = POST_ID, commentCount = 3)

    private fun comment(id: String, uid: String, nickname: String) = Comment(
        commentId = id,
        user = CommentUser(uid, nickname, "1"),
        content = "댓글",
        activityId = "",
        createdAt = 0L,
        reportCount = 0,
        isHidden = false,
        isPending = false
    )

    private companion object {
        const val ME = "me"
        const val AUTHOR = "author"
        const val POST_ID = "post-1"
        val HIDDEN_POST = HiddenPostContent(title = "원래 제목", content = "원래 본문", studyLogs = null)
    }
}
