package com.a32b.plant.presentation.community.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Comment
import com.a32b.plant.domain.model.CommentUser
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 댓글 등록 중 표시(낙관적 UI)와 조회 결과 맞추기 (#624)
 * 댓글 작성 시각이 서버 시각이 되면서, 등록 중 댓글은 시각 대신 저장할 댓글과 같은 ID로 조회 결과의 댓글을 찾는다
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityDetailViewModelCommentTest {

    @Test
    fun `등록 중 댓글은 저장할 댓글과 같은 ID로 보낸다`() = runCommentTest { repository, viewModel ->
        repository.addCommentGate = CompletableDeferred()

        writeComment(viewModel, "안녕")

        val pending = viewModel.uiState.value.commentList.single()
        assertEquals(true, pending.isPending)
        assertEquals(listOf(pending.commentId), repository.addedComments.map { it.commentId })
    }

    @Test
    fun `요청이 끝나기 전 조회에 같은 ID 댓글이 오면 하나만 보이고 등록 중으로 표시한다 (서버 시각이 기기 시각보다 일러도)`() =
        runCommentTest { repository, viewModel ->
            repository.addCommentGate = CompletableDeferred()
            writeComment(viewModel, "안녕")
            val pending = viewModel.uiState.value.commentList.single()

            // 기기 시계가 서버보다 1시간 빠른 경우: 서버 시각이 등록 중 댓글의 기기 시각보다 이르다
            repository.commentsResult = Result.Success(listOf(saved(pending.commentId, "안녕", pending.createdAt!! - HOUR_MS)))
            viewModel.refresh()
            runCurrent()

            val comment = viewModel.uiState.value.commentList.single()
            assertEquals(pending.commentId, comment.commentId)
            assertEquals(true, comment.isPending)
        }

    @Test
    fun `등록이 끝나면 조회된 댓글 하나만 남고 등록 중 표시가 풀린다`() = runCommentTest { repository, viewModel ->
        val gate = CompletableDeferred<Unit>()
        repository.addCommentGate = gate
        writeComment(viewModel, "안녕")
        val pendingId = viewModel.uiState.value.commentList.single().commentId

        repository.commentsResult = Result.Success(listOf(saved(pendingId, "안녕", 0L)))
        gate.complete(Unit)
        runCurrent()

        val comment = viewModel.uiState.value.commentList.single()
        assertEquals(pendingId, comment.commentId)
        assertEquals(false, comment.isPending)
    }

    @Test
    fun `같은 내용을 연속 등록하면 조회된 댓글은 같은 ID의 등록 중 댓글에만 대응한다`() = runCommentTest { repository, viewModel ->
        repository.addCommentGate = CompletableDeferred()
        writeComment(viewModel, "안녕")
        writeComment(viewModel, "안녕")
        val (first, second) = viewModel.uiState.value.commentList.map { it.commentId }

        // 첫 번째만 조회 결과에 들어옴 (두 번째는 아직 기기에도 없음)
        repository.commentsResult = Result.Success(listOf(saved(first, "안녕", 0L)))
        viewModel.refresh()
        runCurrent()

        assertEquals(listOf(first, second), viewModel.uiState.value.commentList.map { it.commentId })
        assertEquals(listOf(true, true), viewModel.uiState.value.commentList.map { it.isPending })
    }

    @Test
    fun `등록이 거부되면 같은 ID 댓글이 목록에서 빠지고 입력 내용이 돌아온다`() = runCommentTest { repository, viewModel ->
        val gate = CompletableDeferred<Unit>()
        repository.addCommentGate = gate
        repository.addCommentResult = Result.Failure(AppError.Permission())
        writeComment(viewModel, "안녕")
        val pendingId = viewModel.uiState.value.commentList.single().commentId

        // 기기에 반영된 쓰기가 먼저 조회된 뒤 거부된 경우
        repository.commentsResult = Result.Success(listOf(saved(pendingId, "안녕", 0L)))
        viewModel.refresh()
        runCurrent()
        repository.commentsResult = Result.Success(emptyList())
        gate.complete(Unit)
        runCurrent()

        assertEquals(emptyList<Comment>(), viewModel.uiState.value.commentList)
        assertEquals("안녕", viewModel.uiState.value.comment)
    }

    private fun TestScope.writeComment(viewModel: CommunityDetailViewModel, text: String) {
        viewModel.onCommentChange(text)
        viewModel.addComment()
        runCurrent()
    }

    private fun saved(commentId: String, content: String, createdAt: Long) = Comment(
        commentId = commentId,
        user = CommentUser(ME, "나", "1"),
        content = content,
        activityId = "activity-$commentId",
        createdAt = createdAt,
        reportCount = 0,
        isHidden = false,
        isPending = false
    )

    private fun runCommentTest(
        block: suspend TestScope.(FakeCommunityRepository, CommunityDetailViewModel) -> Unit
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
            val communityRepository = FakeCommunityRepository(
                postDetailResult = Result.Success(myPost()),
                commentsResult = Result.Success(emptyList())
            ).apply { addCommentResult = Result.Success(Unit) }
            val blockRepository = FakeBlockRepository()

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
            advanceUntilIdle()   // loadInitial

            block(communityRepository, viewModel)

            // 등록은 화면을 나가도 끝까지 하므로(NonCancellable) 기다리는 요청을 끝내 Main을 되돌리기 전에 정리한다
            communityRepository.addCommentGate?.complete(Unit)
            advanceUntilIdle()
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

    private fun myPost() = Post.createOriginal(
        author = PostAuthor(id = ME, nickname = "나", profileImg = "1"),
        title = "제목",
        content = "내용",
        tag = Tag(id = "tag1", name = "공부")
    ).copy(postId = POST_ID)

    private companion object {
        const val ME = "me"
        const val POST_ID = "post-1"
        const val HOUR_MS = 60 * 60 * 1000L
    }
}
