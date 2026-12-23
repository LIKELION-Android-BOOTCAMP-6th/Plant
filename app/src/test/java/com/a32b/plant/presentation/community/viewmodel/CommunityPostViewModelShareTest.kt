package com.a32b.plant.presentation.community.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
import com.a32b.plant.domain.model.PostCreateResult
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.network.NetworkMonitor
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.service.PostCooldownManager
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.community.CreatePostUseCase
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.studyLog.GetSelectedStudyLogUseCase
import com.a32b.plant.domain.usecase.studyLog.GetStudyLogsUseCase
import com.a32b.plant.fake.FakeCommunityRepository
import com.a32b.plant.fake.FakePotRepository
import com.a32b.plant.fake.FakeStudyLogRepository
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.RecordingPostUpdateNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 글쓰기 화면의 공부 기록 불러오기 (#894) — 이슈 "처리해야 할 케이스" 표 기준 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityPostViewModelShareTest {

    private val potA = pot("potA", "토익 화분", "category_language", createdAt = 1L)
    private val potB = pot("potB", "알고리즘", "category_job", createdAt = 2L, isCompleted = true)
    private val logsA = MutableStateFlow<Result<List<StudyLog>>>(Result.Success(listOf(log("a1"), log("a2"), log("a3"))))
    private val logsB = MutableStateFlow<Result<List<StudyLog>>>(Result.Success(listOf(log("b1"))))

    private val userRepository = FakeUserRepository(User.create().copy(uid = "me", nickname = "나", profileImg = "1"))
    private val potRepository = FakePotRepository(pots = MutableStateFlow(listOf(potB, potA)))
    private val studyLogRepository = FakeStudyLogRepository(mapOf("potA" to logsA, "potB" to logsB))
    private val communityRepository = FakeCommunityRepository()
    private val events = mutableListOf<CommunityPostEvent>()

    private val CommunityPostViewModel.state get() = uiState.value
    private val toasts get() = events.filterIsInstance<CommunityPostEvent.ShowToast>().map { it.message }

    @Test
    fun `화분과 기록을 고르면 공유 모드로 바뀌고 화분 태그와 이름이 채워진다`() = runShareTest {
        val viewModel = create()
        assertNull("새 글은 시트가 닫힌 채 시작", viewModel.state.picker)

        viewModel.onPickerOpen()
        assertEquals("공부 중인 화분 먼저, 완료한 화분도 선택 가능", listOf(potA, potB), viewModel.state.picker?.pots)

        viewModel.load(potA, "a1", "a3")

        val state = viewModel.state
        assertNull(state.picker)
        assertTrue(state.isShared)
        assertEquals(listOf("a1", "a3"), state.studyLogs?.map { it.id })
        assertEquals(TagCategory.of("category_language"), state.selected)
        assertEquals("토익 화분", state.title)
        assertFalse(state.isTagSheetShown)
    }

    @Test
    fun `화분 상세에서 오면 그 화분의 기록 선택부터 시작하고 닫으면 일반 글이다`() = runShareTest {
        val viewModel = create("potId" to "potA")
        assertEquals(potA, viewModel.state.picker?.pot)
        assertEquals(3, viewModel.state.picker?.logs?.size)

        viewModel.onPickerDismiss()

        val state = viewModel.state
        assertNull(state.picker)
        assertFalse(state.isShared)
        assertEquals("", state.title)
        assertNull(state.selected)
        assertTrue(state.isTagSheetShown)
    }

    @Test
    fun `화분 상세에서 온 화분이 목록에 없으면 화분 선택부터 보여준다`() = runShareTest {
        val viewModel = create("potId" to "없는화분")
        assertNull(viewModel.state.picker?.pot)
        assertEquals(2, viewModel.state.picker?.pots?.size)
    }

    @Test
    fun `기록을 고르지 않고 확인하면 안내만 하고 시트는 그대로다`() = runShareTest {
        val viewModel = create("potId" to "potA")
        viewModel.onPickerConfirm()

        assertEquals(listOf(NO_STUDY_LOG_SELECTED_MESSAGE), toasts)
        assertNotNull(viewModel.state.picker)
        assertFalse(viewModel.state.isShared)
    }

    @Test
    fun `입력한 제목은 그대로 두고 본문은 추가 내용으로 옮겼다가 불러오기를 취소하면 돌아온다`() = runShareTest {
        val viewModel = create()
        viewModel.onTitleChange("내 제목")
        viewModel.onContentChange("쓰던 본문")
        viewModel.onSelectedTagChange(TagCategory.of("category_hobby"))

        viewModel.onPickerOpen()
        viewModel.load(potA, "a1")
        assertEquals("내 제목", viewModel.state.title)
        assertEquals("쓰던 본문", viewModel.state.extraContent)
        assertNull(viewModel.state.content)
        // 잠긴 태그는 바뀌지 않는다
        viewModel.onSelectedTagChange(TagCategory.of("category_hobby"))
        assertEquals(TagCategory.of("category_language"), viewModel.state.selected)

        viewModel.onStudyLogsRemove()
        assertFalse(viewModel.state.isShared)
        assertNull(viewModel.state.studyLogs)
        assertEquals("쓰던 본문", viewModel.state.content)
        viewModel.onSelectedTagChange(TagCategory.of("category_hobby"))
        assertEquals(TagCategory.of("category_hobby"), viewModel.state.selected)
    }

    @Test
    fun `다시 불러오면 기록과 태그가 바뀌고 자동으로 채운 제목도 새 화분 이름이 된다`() = runShareTest {
        val viewModel = create("potId" to "potA")
        viewModel.load(potA, "a1")
        viewModel.onExtraContentChange("추가로 쓴 글")

        viewModel.onPickerOpen()
        viewModel.load(potB, "b1")

        val state = viewModel.state
        assertEquals(listOf("b1"), state.studyLogs?.map { it.id })
        assertEquals(TagCategory.of("category_job"), state.selected)
        assertEquals("알고리즘", state.title)
        assertEquals("추가로 쓴 글", state.extraContent)
    }

    @Test
    fun `자동으로 채운 제목을 고쳤으면 다시 불러와도 그대로 둔다`() = runShareTest {
        val viewModel = create("potId" to "potA")
        viewModel.load(potA, "a1")
        viewModel.onTitleChange("토익 화분 1주차")

        viewModel.onPickerOpen()
        viewModel.load(potB, "b1")

        assertEquals("토익 화분 1주차", viewModel.state.title)
    }

    @Test
    fun `전체 선택과 해제, 화분 단계로 돌아가면 선택이 비워진다`() = runShareTest {
        val viewModel = create("potId" to "potA")
        viewModel.onPickerSelectAllChange(true)
        assertTrue(viewModel.state.picker!!.isAllSelected)
        viewModel.onPickerLogToggle("a2")
        assertFalse(viewModel.state.picker!!.isAllSelected)
        assertEquals(setOf("a1", "a3"), viewModel.state.picker!!.selectedLogIds)

        viewModel.onPickerBackToPots()
        assertNull(viewModel.state.picker!!.pot)
        viewModel.onPickerPotSelect(potB)
        assertEquals(emptySet<String>(), viewModel.state.picker!!.selectedLogIds)
        assertEquals(listOf("b1"), viewModel.state.picker!!.logs?.map { it.id })
    }

    @Test
    fun `고르는 사이 지워진 기록은 선택에서도 빠진다`() = runShareTest {
        val viewModel = create("potId" to "potA")
        viewModel.onPickerSelectAllChange(true)
        logsA.value = Result.Success(listOf(log("a2")))
        assertEquals(setOf("a2"), viewModel.state.picker!!.selectedLogIds)
    }

    @Test
    fun `화분이 없거나 목록 조회가 실패하거나 기록 조회가 실패해도 로딩에 머물지 않는다`() = runShareTest {
        potRepository.pots = flowOf(emptyList())
        val noPot = create()
        noPot.onPickerOpen()
        assertEquals(emptyList<Pot>(), noPot.state.picker?.pots)
        assertFalse(noPot.state.picker!!.isPotsFailed)

        // 첫 목록 전에 구독이 실패한 경우
        potRepository.potsFailure = Result.Failure(AppError.Permission())
        val failed = create()
        failed.onPickerOpen()
        assertTrue(failed.state.picker!!.isPotsFailed)

        potRepository.potsFailure = null
        potRepository.pots = flowOf(listOf(potA))
        studyLogRepository.logsFailure = Result.Failure(AppError.Network())
        val logsFailed = create("potId" to "potA")
        assertEquals(AppError.Network().message, logsFailed.state.picker?.logsErrorMessage)
    }

    @Test
    fun `대분류가 아닌 화분 태그는 기타로 정한다`() = runShareTest {
        val oldTagPot = potA.copy(tagId = "old_tag")
        potRepository.pots = flowOf(listOf(oldTagPot))
        val viewModel = create("potId" to "potA")
        viewModel.load(oldTagPot, "a1")
        assertEquals(TagCategory.OTHERS, viewModel.state.selected?.name)
    }

    @Test
    fun `세션이 만료됐으면 시트를 닫는다`() = runShareTest {
        val viewModel = create(users = FakeUserRepository(null))
        viewModel.onPickerOpen()
        assertNull(viewModel.state.picker)
    }

    @Test
    fun `프로세스가 복원돼도 불러온 기록과 입력 내용이 남고 시트는 다시 열리지 않는다`() = runShareTest {
        val handle = SavedStateHandle(mapOf("potId" to "potA"))
        val before = create(handle)
        before.load(potA, "a1", "a3")
        before.onExtraContentChange("추가로 쓴 글")

        val after = create(handle.recreated())

        val state = after.state
        assertFalse(after.isLoading.value)
        assertNull(state.picker)
        assertTrue(state.isShared)
        assertEquals(listOf("a1", "a3"), state.studyLogs?.map { it.id })
        assertEquals("토익 화분", state.title)
        assertEquals("추가로 쓴 글", state.extraContent)
        assertEquals(TagCategory.of("category_language"), state.selected)
        assertFalse(state.isTagSheetShown)
        assertEquals(emptyList<String>(), toasts)
    }

    @Test
    fun `화분 상세에서 와서 시트를 닫았으면 프로세스가 복원돼도 시트가 다시 열리지 않는다`() = runShareTest {
        val handle = SavedStateHandle(mapOf("potId" to "potA"))
        create(handle).onPickerDismiss()

        val after = create(handle.recreated())

        assertFalse(after.isLoading.value)
        assertNull(after.state.picker)
        assertFalse(after.state.isShared)
    }

    @Test
    fun `복원할 기록이 일부만 지워졌으면 남은 기록으로 공유 모드를 유지하고 안내한다`() = runShareTest {
        val handle = SavedStateHandle(mapOf("potId" to "potA"))
        create(handle).load(potA, "a1", "a3")
        logsA.value = Result.Success(listOf(log("a3")))

        val after = create(handle.recreated())

        assertFalse(after.isLoading.value)
        assertTrue(after.state.isShared)
        assertEquals(listOf("a3"), after.state.studyLogs?.map { it.id })
        assertEquals(listOf(STUDY_LOG_RESTORE_FAILED_MESSAGE), toasts)
    }

    @Test
    fun `복원할 기록이 모두 지워졌으면 일반 글로 돌아가고 안내한다`() = runShareTest {
        val handle = SavedStateHandle(mapOf("potId" to "potA"))
        val before = create(handle)
        before.load(potA, "a1")
        before.onExtraContentChange("추가로 쓴 글")
        logsA.value = Result.Success(emptyList())

        val after = create(handle.recreated())

        assertFalse(after.isLoading.value)
        assertFalse(after.state.isShared)
        assertNull(after.state.studyLogs)
        assertEquals("추가로 쓴 글", after.state.content)
        assertEquals(listOf(STUDY_LOG_RESTORE_FAILED_MESSAGE), toasts)
    }

    @Test
    fun `공유글로 등록한다`() = runShareTest {
        communityRepository.savePostResult = Result.Success(PostCreateResult("new", SaveResult.Saved))
        val viewModel = create("potId" to "potA")
        viewModel.load(potA, "a2")
        viewModel.savePost()
        advanceUntilIdle()

        val post = communityRepository.savedPosts.single()
        assertEquals(true, post.isShared)
        assertEquals("토익 화분", post.title)
        assertNull("추가 내용을 쓰지 않았으면 null", post.content)
        assertEquals(listOf("a2"), post.studyLogs?.map { it.id })
        assertTrue(CommunityPostEvent.NavigateToDetail("new") in events)
    }

    @Test
    fun `기록을 떼고 등록하면 일반 글이다`() = runShareTest {
        communityRepository.savePostResult = Result.Success(PostCreateResult("new", SaveResult.Saved))
        val viewModel = create("potId" to "potA")
        viewModel.load(potA, "a2")
        viewModel.onStudyLogsRemove()
        viewModel.onContentChange("본문")
        viewModel.savePost()
        advanceUntilIdle()

        val post = communityRepository.savedPosts.single()
        assertEquals(false, post.isShared)
        assertEquals("본문", post.content)
        assertNull(post.studyLogs)
    }

    @Test
    fun `공유글 수정에서는 불러오기와 불러오기 취소가 동작하지 않는다`() = runShareTest {
        communityRepository.postDetailResult = Result.Success(
            Post.createShared(
                author = PostAuthor("me", "나", "1"), title = "공유글", studyLogs = listOf(log("a1")),
                tag = TagCategory.of("category_language"), content = "추가"
            ).copy(postId = "p1")
        )
        val viewModel = create("postId" to "p1")
        // 기존 글은 Dispatchers.IO에서 읽으므로 실제 시간으로 기다린다
        withContext(Dispatchers.Default) { withTimeout(5_000) { viewModel.isLoading.first { !it } } }

        viewModel.onPickerOpen()
        viewModel.onStudyLogsRemove()

        val state = viewModel.state
        assertTrue(state.isEditMode)
        assertNull(state.picker)
        assertTrue(state.isShared)
        assertEquals("추가", state.extraContent)
        assertEquals(listOf("a1"), state.studyLogs?.map { it.id })
    }

    // ---- 게시 전 욕설 검사 (#891) ----

    @Test
    fun `제목이나 본문에 욕설이 있으면 게시하지 않고 고치면 게시된다`() = runShareTest {
        communityRepository.savePostResult = Result.Success(PostCreateResult("new", SaveResult.Saved))
        val viewModel = create()
        viewModel.onSelectedTagChange(TagCategory.of("category_hobby"))
        viewModel.onTitleChange("씨발")
        viewModel.onContentChange("본문")
        viewModel.savePost()
        viewModel.onTitleChange("다시 발표 준비")
        viewModel.onContentChange("병신")
        viewModel.savePost()
        advanceUntilIdle()

        assertEquals(
            listOf("제목에 부적절한 표현이 있어 게시할 수 없어요.", "본문에 부적절한 표현이 있어 게시할 수 없어요."),
            toasts
        )
        assertTrue(communityRepository.savedPosts.isEmpty())
        assertFalse(viewModel.state.isSubmitting)

        viewModel.onContentChange("본문")
        viewModel.savePost()
        advanceUntilIdle()
        assertEquals("다시 발표 준비", communityRepository.savedPosts.single().title)
    }

    @Test
    fun `화분 이름에 욕설이 있으면 화분 이름이라고 알리고 제목을 고치면 게시된다`() = runShareTest {
        communityRepository.savePostResult = Result.Success(PostCreateResult("new", SaveResult.Saved))
        val badPot = potA.copy(name = "시발 토익")
        potRepository.pots = flowOf(listOf(badPot))
        val viewModel = create("potId" to "potA")
        viewModel.load(badPot, "a1")
        viewModel.savePost()
        advanceUntilIdle()
        assertEquals(listOf("제목으로 가져온 화분 이름에 부적절한 표현이 있어 게시할 수 없어요."), toasts)
        assertTrue(communityRepository.savedPosts.isEmpty())

        viewModel.onTitleChange("토익")
        viewModel.savePost()
        advanceUntilIdle()
        assertEquals("토익", communityRepository.savedPosts.single().title)
    }

    @Test
    fun `공유 기록의 목표나 추가 내용에 욕설이 있으면 게시하지 않는다`() = runShareTest {
        logsA.value = Result.Success(listOf(log("a1").copy(contents = listOf("단어 외우기", "시 발")), log("a2")))
        val viewModel = create("potId" to "potA")
        viewModel.load(potA, "a1")
        viewModel.savePost()
        viewModel.onPickerOpen()
        viewModel.load(potA, "a2")
        viewModel.onExtraContentChange("ㅅㅂ")
        viewModel.savePost()
        advanceUntilIdle()

        assertEquals(
            listOf("공유 기록의 목표에 부적절한 표현이 있어 게시할 수 없어요.", "추가 내용에 부적절한 표현이 있어 게시할 수 없어요."),
            toasts
        )
        assertTrue(communityRepository.savedPosts.isEmpty())
    }

    @Test
    fun `공유글 수정은 제목과 추가 내용만 검사한다`() = runShareTest {
        communityRepository.updatePostResult = Result.Success(SaveResult.Saved)
        communityRepository.postDetailResult = Result.Success(
            Post.createShared(
                author = PostAuthor("me", "나", "1"), title = "공유글",
                studyLogs = listOf(log("a1").copy(contents = listOf("씨발"))),
                tag = TagCategory.of("category_language")
            ).copy(postId = "p1")
        )
        val viewModel = create("postId" to "p1")
        // 기존 글은 Dispatchers.IO에서 읽으므로 실제 시간으로 기다린다
        withContext(Dispatchers.Default) { withTimeout(5_000) { viewModel.isLoading.first { !it } } }

        viewModel.onTitleChange("병신")
        viewModel.savePost()
        advanceUntilIdle()
        viewModel.onTitleChange("고친 제목")
        viewModel.onExtraContentChange("병신")
        viewModel.savePost()
        advanceUntilIdle()
        assertEquals(
            listOf("제목에 부적절한 표현이 있어 수정할 수 없어요.", "추가 내용에 부적절한 표현이 있어 수정할 수 없어요."),
            toasts
        )
        assertTrue(communityRepository.updatedPostTitles.isEmpty())

        viewModel.onExtraContentChange("고친 내용")
        viewModel.savePost()
        advanceUntilIdle()
        assertEquals(listOf("고친 제목"), communityRepository.updatedPostTitles)
    }

    @Test
    fun `숨겨진 글은 수정 화면을 열지 않고 안내 뒤 돌아간다`() = runShareTest {
        val post = Post.createOriginal(
            author = PostAuthor("me", "나", "1"), title = "", content = "",
            tag = TagCategory.of("category_language")
        ).copy(postId = "p1")
        // 운영진 숨김 / 신고 5건이지만 함수가 아직 처리하기 전
        listOf(post.copy(isHidden = true), post.copy(reportCount = 5)).forEach { hidden ->
            events.clear()
            communityRepository.postDetailResult = Result.Success(hidden)
            val viewModel = create("postId" to "p1")
            // 기존 글은 Dispatchers.IO에서 읽으므로 실제 시간으로 기다린다
            withContext(Dispatchers.Default) {
                withTimeout(5_000) { while (CommunityPostEvent.NavigateBack !in events.toList()) delay(10) }
            }

            assertEquals(
                listOf(CommunityPostEvent.ShowToast("숨김 처리된 게시글은 수정할 수 없어요"), CommunityPostEvent.NavigateBack),
                events.toList()
            )
            assertTrue("빈 폼이 보이지 않게 로딩을 유지", viewModel.isLoading.value)
        }
    }

    // ---- 준비 ----

    /** 화분을 고르고 [logIds]를 선택해 불러온다 */
    private fun CommunityPostViewModel.load(pot: Pot, vararg logIds: String) {
        onPickerPotSelect(pot)
        logIds.forEach(::onPickerLogToggle)
        onPickerConfirm()
    }

    /** 저장된 값만 남긴 새 SavedStateHandle (프로세스 복원 흉내) */
    private fun SavedStateHandle.recreated() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    private val created = mutableListOf<CommunityPostViewModel>()

    private fun TestScope.create(vararg args: Pair<String, Any?>, users: FakeUserRepository = userRepository) =
        create(SavedStateHandle(mapOf(*args)), users)

    private fun TestScope.create(handle: SavedStateHandle, users: FakeUserRepository = userRepository): CommunityPostViewModel {
        val ensureCurrentUser = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val viewModel = CommunityPostViewModel(
            repository = communityRepository,
            createPostUseCase = CreatePostUseCase(communityRepository, ensureCurrentUser),
            postCooldownManager = PostCooldownManager(),
            ensureCurrentUserUseCase = ensureCurrentUser,
            getPotListUseCase = GetPotListUseCase(potRepository),
            getStudyLogsUseCase = GetStudyLogsUseCase(studyLogRepository),
            getSelectedStudyLogUseCase = GetSelectedStudyLogUseCase(studyLogRepository),
            postUpdateNotifier = RecordingPostUpdateNotifier(),
            networkMonitor = OnlineNetworkMonitor,
            savedStateHandle = handle
        )
        created += viewModel
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.event.collect { events += it } }
        return viewModel
    }

    private fun runShareTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            block()
            created.forEach { it.viewModelScope.cancel() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private object OnlineNetworkMonitor : NetworkMonitor {
        override fun isOnline() = true
        override fun observeIsOnline(): Flow<Boolean> = flowOf(true)
    }

    private fun pot(id: String, name: String, tagId: String, createdAt: Long, isCompleted: Boolean = false) =
        Pot.EMPTY.copy(id = id, name = name, tagId = tagId, createdAt = createdAt, isCompleted = isCompleted)

    private fun log(id: String) =
        StudyLog.write(title = "기록 $id", contents = emptyList(), completedContents = emptyList(), time = 1_000L, startedAt = 0L)
            .copy(id = id)
}
