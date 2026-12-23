package com.a32b.plant.presentation.community.viewmodel

import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.CommunityActivity
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.ActivityType
import com.a32b.plant.domain.usecase.community.DeleteActivitiesUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeCommunityRepository
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.RecordingPostUpdateNotifier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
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
 * '내 활동' 선택 삭제 중 화면을 나가도 목록에 삭제 신호가 가는지 확인한다 (#712).
 * 화면 이탈은 ViewModel이 정리될 때처럼 viewModelScope를 취소해 재현한다.
 * 선택 모드 해제(exitSelectionMode)가 모드를 끄기만 하는지도 확인한다 (#748).
 * 삭제 중 선택 모드를 푼 뒤 삭제가 실패하면 선택을 되살리고, 성공·세션 만료·탭 전환이거나 그사이 다시 고른 선택이 있으면 되살리지 않는지 확인한다 (#769).
 * 삭제 중 로딩 표시가 목록 도착·탭 로딩과 섞이지 않고 삭제가 끝날 때까지 유지되는지 확인한다 (#754).
 * 탭을 바꾸면 새 탭 목록이 오기 전까지, 그리고 새 탭 구독이 목록 없이 끝나도 이전 탭 목록이 상태에 남지 않는지 확인한다 (#827).
 * 결과 안내가 처리한 항목의 유형에 맞는지(게시물·댓글은 삭제, 좋아요·북마크는 취소) 확인한다 (#1000).
 * 느린 응답(목록이 늦게 옴)에서도 응답 전까지 로딩·빈 목록이고, 그사이 탭을 다시 바꾸면 마지막 탭 목록만 남는지 확인한다 (#827).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommunityActivityViewModelTest {

    @Test
    fun `삭제 응답 전에 화면을 나가도 삭제가 끝나면 목록에 알린다`() = runActivityTest { repository, notifier, viewModel, events ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        selectAndDelete(viewModel, "a1")
        assertEquals(listOf("post-1"), repository.deletedPostIds)
        assertTrue(notifier.deleted.isEmpty())

        viewModel.viewModelScope.cancel()   // 화면 이탈
        gate.complete(Unit)                  // 그 뒤에 서버 응답
        runCurrent()

        assertEquals(listOf("post-1"), notifier.deleted)
        // 블록 밖 결과 처리가 실행되더라도 Toast는 취소된 viewModelScope의 launch라 나가지 않는다
        assertTrue(events.isEmpty())
    }

    @Test
    fun `화면에 머문 채 삭제가 끝나면 목록에 알리고 선택을 해제하고 안내한다`() = runActivityTest { _, notifier, viewModel, events ->
        selectAndDelete(viewModel, "a1")

        assertEquals(listOf("post-1"), notifier.deleted)
        assertFalse(viewModel.uiState.value.isDeleting)
        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertTrue(viewModel.uiState.value.selectedIds.isEmpty())
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("삭제되었어요.")), events)
    }

    @Test
    fun `삭제 중 목록이 다시 와도 삭제가 끝날 때까지 로딩을 표시한다`() = runActivityTest { repository, _, viewModel, events ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        repository.activities.value = listOf(activity("a1", "post-1"), activity("a2", "post-2"))
        runCurrent()
        selectAndDelete(viewModel, "a1", "a2")
        assertTrue(viewModel.uiState.value.isDeleting)

        // 한 항목의 activity가 먼저 지워져 목록이 다시 온 상황 (다른 항목은 아직 응답 대기)
        repository.activities.value = listOf(activity("a2", "post-2"))
        runCurrent()

        assertEquals(listOf("a2"), viewModel.uiState.value.activities.map { it.id })
        assertTrue(viewModel.uiState.value.isDeleting)
        assertTrue(events.isEmpty())

        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("삭제되었어요.")), events)
    }

    @Test
    fun `삭제가 실패하면 로딩을 해제하고 선택을 유지한 채 안내한다`() = runActivityTest { repository, _, viewModel, events ->
        repository.deletePostResult = Result.Failure(AppError.Unknown("게시글 삭제에 실패했어요."))
        selectAndDelete(viewModel, "a1")

        assertFalse(viewModel.uiState.value.isDeleting)
        assertTrue(viewModel.uiState.value.isSelectionMode)
        assertEquals(setOf("a1"), viewModel.uiState.value.selectedIds)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("1개 중 1개 삭제에 실패했어요.")), events)
    }

    @Test
    fun `좋아요를 취소하면 좋아요를 취소했다고 안내한다`() = runActivityTest { repository, _, viewModel, events ->
        showTab(repository, viewModel, activity("l1", "post-1", ActivityType.LIKE))
        selectAndDelete(viewModel, "l1")

        assertEquals(listOf("post-1"), repository.removedLikePostIds)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("좋아요를 취소했어요.")), events)
    }

    @Test
    fun `북마크를 취소하면 북마크를 취소했다고 안내한다`() = runActivityTest { repository, _, viewModel, events ->
        showTab(repository, viewModel, activity("b1", "post-1", ActivityType.BOOKMARK))
        selectAndDelete(viewModel, "b1")

        assertEquals(listOf("post-1"), repository.removedBookmarkPostIds)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("북마크를 취소했어요.")), events)
    }

    @Test
    fun `좋아요 취소가 일부 실패하면 실패 개수와 함께 취소에 실패했다고 안내한다`() = runActivityTest { repository, _, viewModel, events ->
        repository.removeLikeResultByPostId = mapOf("post-2" to Result.Failure(AppError.Network()))
        showTab(
            repository, viewModel,
            activity("l1", "post-1", ActivityType.LIKE),
            activity("l2", "post-2", ActivityType.LIKE),
            activity("l3", "post-3", ActivityType.LIKE)
        )
        selectAndDelete(viewModel, "l1", "l2", "l3")

        assertTrue(viewModel.uiState.value.isSelectionMode)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("3개 중 1개 좋아요 취소에 실패했어요.")), events)
    }

    @Test
    fun `북마크 취소가 실패하면 취소에 실패했다고 안내한다`() = runActivityTest { repository, _, viewModel, events ->
        repository.removeBookmarkResult = Result.Failure(AppError.Network())
        showTab(repository, viewModel, activity("b1", "post-1", ActivityType.BOOKMARK))
        selectAndDelete(viewModel, "b1")

        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("1개 중 1개 북마크 취소에 실패했어요.")), events)
    }

    // 게시글이 이미 없는 활동으로 확인한다 (유형별 문구만 보므로 댓글 삭제 경로는 거치지 않음)
    @Test
    fun `댓글 활동은 성공과 실패 모두 삭제로 안내한다`() = runActivityTest { repository, _, viewModel, events ->
        repository.isPostExistResult = Result.Success(false)
        repository.deleteActivityResult = Result.Failure(AppError.Network())
        showTab(repository, viewModel, activity("c1", "post-1", ActivityType.COMMENT))
        selectAndDelete(viewModel, "c1")

        // 실패하면 선택이 유지되므로 그대로 다시 시도한다
        repository.deleteActivityResult = Result.Success(Unit)
        viewModel.deleteSelected()
        runCurrent()

        assertEquals(
            listOf<CommunityActivityEvent>(
                CommunityActivityEvent.ShowToast("1개 중 1개 삭제에 실패했어요."),
                CommunityActivityEvent.ShowToast("삭제되었어요.")
            ),
            events
        )
    }

    @Test
    fun `세션이 만료되면 취소 실패를 안내하지 않는다`() = runActivityTest(user = null) { repository, _, viewModel, events ->
        showTab(repository, viewModel, activity("l1", "post-1", ActivityType.LIKE))
        selectAndDelete(viewModel, "l1")

        assertFalse(viewModel.uiState.value.isDeleting)
        assertTrue(repository.removedLikePostIds.isEmpty())
        assertTrue(events.isEmpty())
    }

    @Test
    fun `처리 중 탭이 바뀌어도 처리한 항목의 유형으로 안내한다`() = runActivityTest { repository, _, viewModel, events ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        selectAndDelete(viewModel, "a1")

        viewModel.onSelectedChange(ActivityType.LIKE)
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertEquals(ActivityType.LIKE, viewModel.uiState.value.selected)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("삭제되었어요.")), events)
    }

    @Test
    fun `삭제 중 다시 삭제를 요청하면 새로 시작하지 않는다`() = runActivityTest { repository, _, viewModel, events ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        selectAndDelete(viewModel, "a1")

        viewModel.deleteSelected()
        runCurrent()
        assertEquals(listOf("post-1"), repository.deletedPostIds)

        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("삭제되었어요.")), events)
    }

    @Test
    fun `삭제 중 탭을 바꾸면 삭제가 끝나도 새 탭 목록이 올 때까지 로딩을 표시한다`() = runActivityTest { repository, _, viewModel, _ ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        repository.pendingActivityTypes = setOf(ActivityType.COMMENT)
        selectAndDelete(viewModel, "a1")

        viewModel.onSelectedChange(ActivityType.COMMENT)
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertTrue(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `삭제 없이 탭을 불러오면 목록이 올 때 로딩을 해제한다`() = runActivityTest { repository, _, viewModel, _ ->
        repository.pendingActivityTypes = setOf(ActivityType.COMMENT)
        viewModel.onSelectedChange(ActivityType.COMMENT)
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        repository.pendingActivityTypes = emptySet()
        viewModel.onSelectedChange(ActivityType.POST)
        runCurrent()

        assertEquals(listOf("a1"), viewModel.uiState.value.activities.map { it.id })
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `탭을 바꾸면 새 탭 목록이 오기 전에 이전 탭 목록을 비운다`() = runActivityTest { repository, _, viewModel, _ ->
        assertEquals(listOf("a1"), viewModel.uiState.value.activities.map { it.id })
        repository.pendingActivityTypes = setOf(ActivityType.COMMENT)

        viewModel.onSelectedChange(ActivityType.COMMENT)
        runCurrent()

        assertEquals(ActivityType.COMMENT, viewModel.uiState.value.selected)
        assertTrue(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.activities.isEmpty())
    }

    @Test
    fun `탭 전환 중 상태에 이전 탭 목록이 새 탭과 함께 나타나지 않는다`() = runActivityTest { repository, _, viewModel, _ ->
        repository.activities.value = listOf(
            activity("a1", "post-1"),
            activity("c1", "post-2", ActivityType.COMMENT)
        )
        runCurrent()
        val states = mutableListOf<CommunityActivityUiState>()
        val statesJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }

        viewModel.onSelectedChange(ActivityType.COMMENT)
        runCurrent()
        statesJob.cancel()

        // 처음 받은 값(전환 전 상태)을 뺀 나머지: 댓글 탭이 된 뒤에는 게시물 탭 항목이 한 번도 없어야 한다
        val afterSwitch = states.drop(1)
        assertTrue(afterSwitch.isNotEmpty())
        assertTrue(afterSwitch.all { state -> state.activities.none { it.type == ActivityType.POST } })
        // 로딩 중인 상태는 목록이 비어 있고, 마지막은 댓글 탭 목록으로 로딩이 끝난다
        assertTrue(afterSwitch.filter { it.isLoading }.all { it.activities.isEmpty() })
        assertEquals(listOf("c1"), afterSwitch.last().activities.map { it.id })
        assertFalse(afterSwitch.last().isLoading)
    }

    @Test
    fun `새 탭 구독이 목록 없이 끝나면 로딩을 풀고 이전 탭 목록은 남기지 않는다`() = runActivityTest { repository, _, viewModel, _ ->
        assertEquals(listOf("a1"), viewModel.uiState.value.activities.map { it.id })
        repository.endedActivityTypes = setOf(ActivityType.COMMENT)

        viewModel.onSelectedChange(ActivityType.COMMENT)
        runCurrent()

        assertEquals(ActivityType.COMMENT, viewModel.uiState.value.selected)
        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.activities.isEmpty())
    }

    @Test
    fun `탭 목록을 받지 못하고 실패하면 빈 목록과 구분하고, 다시 시도하면 목록을 보여 준다`() = runActivityTest { repository, _, viewModel, _ ->
        repository.activities.value = listOf(activity("c1", "post-2", ActivityType.COMMENT))
        repository.failedActivityTypes = setOf(ActivityType.COMMENT)

        viewModel.onSelectedChange(ActivityType.COMMENT)
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoadFailed)
        assertFalse(viewModel.uiState.value.isLoading)

        // 다시 실패하면 실패 안내로 돌아간다
        viewModel.retry()
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoadFailed)

        repository.failedActivityTypes = emptySet()
        viewModel.retry()
        runCurrent()
        assertFalse(viewModel.uiState.value.isLoadFailed)
        assertEquals(listOf("c1"), viewModel.uiState.value.activities.map { it.id })
    }

    @Test
    fun `목록이 정말 비어 있거나 다른 탭으로 옮기면 실패 상태가 아니다`() = runActivityTest { repository, _, viewModel, _ ->
        repository.failedActivityTypes = setOf(ActivityType.COMMENT)
        viewModel.onSelectedChange(ActivityType.COMMENT)
        runCurrent()

        viewModel.onSelectedChange(ActivityType.LIKE)
        runCurrent()

        assertFalse(viewModel.uiState.value.isLoadFailed)
        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.activities.isEmpty())
    }

    @Test
    fun `느린 응답이면 새 탭 목록이 올 때까지 로딩이고 목록은 비어 있다`() = runActivityTest { repository, _, viewModel, _ ->
        repository.activities.value = listOf(
            activity("a1", "post-1"),
            activity("c1", "post-2", ActivityType.COMMENT)
        )
        runCurrent()
        repository.activityDelayMillis = SLOW_RESPONSE_MS

        viewModel.onSelectedChange(ActivityType.COMMENT)
        advanceTimeBy(SLOW_RESPONSE_MS - 1)
        runCurrent()

        assertTrue(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.activities.isEmpty())

        advanceTimeBy(2)
        runCurrent()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(listOf("c1"), viewModel.uiState.value.activities.map { it.id })
    }

    @Test
    fun `느린 응답 중 탭을 다시 바꾸면 마지막 탭 목록만 남는다`() = runActivityTest { repository, _, viewModel, _ ->
        repository.activities.value = listOf(
            activity("a1", "post-1"),
            activity("c1", "post-2", ActivityType.COMMENT),
            activity("l1", "post-3", ActivityType.LIKE)
        )
        runCurrent()
        repository.activityDelayMillis = SLOW_RESPONSE_MS
        val states = mutableListOf<CommunityActivityUiState>()
        val statesJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }

        viewModel.onSelectedChange(ActivityType.COMMENT)
        advanceTimeBy(SLOW_RESPONSE_MS / 2)   // 댓글 탭 응답 전에
        viewModel.onSelectedChange(ActivityType.LIKE)
        advanceTimeBy(SLOW_RESPONSE_MS * 2)
        runCurrent()
        statesJob.cancel()

        // 취소된 댓글 탭 구독의 목록은 한 번도 상태에 들어오지 않는다
        assertTrue(states.none { state -> state.activities.any { it.id == "c1" } })
        assertEquals(ActivityType.LIKE, viewModel.uiState.value.selected)
        assertEquals(listOf("l1"), viewModel.uiState.value.activities.map { it.id })
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `선택 모드에서 해제하면 모드가 꺼지고 선택이 비워진다`() = runActivityTest { _, _, viewModel, _ ->
        viewModel.toggleSelectionMode()
        viewModel.toggleItemSelection("a1")

        viewModel.exitSelectionMode()

        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertTrue(viewModel.uiState.value.selectedIds.isEmpty())
    }

    @Test
    fun `선택 모드가 꺼진 상태에서 해제해도 다시 켜지지 않는다`() = runActivityTest { _, _, viewModel, _ ->
        viewModel.exitSelectionMode()

        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertTrue(viewModel.uiState.value.selectedIds.isEmpty())
    }

    @Test
    fun `삭제 중 선택 모드를 풀어도 삭제가 실패하면 선택을 되살리고 바로 다시 시도할 수 있다`() = runActivityTest { repository, _, viewModel, events ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        repository.deletePostResult = Result.Failure(AppError.Network())
        repository.activities.value = listOf(activity("a1", "post-1"), activity("a2", "post-2"), activity("a3", "post-3"))
        runCurrent()
        selectAndDelete(viewModel, "a1", "a2")

        viewModel.exitSelectionMode()   // 시스템 뒤로가기
        // 결과가 나오기 전에는 뒤로가기대로 풀려 있다 (#748)
        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertTrue(viewModel.uiState.value.selectedIds.isEmpty())
        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertTrue(viewModel.uiState.value.isSelectionMode)
        assertEquals(setOf("a1", "a2"), viewModel.uiState.value.selectedIds)
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("2개 중 2개 삭제에 실패했어요.")), events)

        repository.deletedPostIds.clear()
        repository.deletePostResult = Result.Success(Unit)
        viewModel.deleteSelected()
        runCurrent()

        assertEquals(listOf("post-1", "post-2"), repository.deletedPostIds)
        assertFalse(viewModel.uiState.value.isSelectionMode)
    }

    @Test
    fun `일부만 실패해 되살린 선택은 목록에 남은 항목만 세고 다시 처리한다`() = runActivityTest { repository, _, viewModel, _ ->
        val gate = CompletableDeferred<Unit>()
        repository.removeLikeGate = gate
        repository.removeLikeResultByPostId = mapOf("post-2" to Result.Failure(AppError.Network()))
        showTab(
            repository, viewModel,
            activity("l1", "post-1", ActivityType.LIKE),
            activity("l2", "post-2", ActivityType.LIKE)
        )
        selectAndDelete(viewModel, "l1", "l2")

        viewModel.exitSelectionMode()
        // 로컬에서 먼저 모두 빠졌다가, 실패가 나온 뒤에 거절된 항목이 다시 나타나는 순서
        repository.activities.value = emptyList()
        gate.complete(Unit)
        runCurrent()
        assertTrue(viewModel.uiState.value.isSelectionMode)
        assertEquals(0, viewModel.uiState.value.selectedCount)

        repository.activities.value = listOf(activity("l2", "post-2", ActivityType.LIKE))
        runCurrent()
        assertEquals(1, viewModel.uiState.value.selectedCount)

        repository.removedLikePostIds.clear()
        viewModel.deleteSelected()
        runCurrent()
        assertEquals(listOf("post-2"), repository.removedLikePostIds)
    }

    @Test
    fun `삭제 중 선택 모드를 푼 뒤 삭제가 성공하면 선택을 되살리지 않는다`() = runActivityTest { repository, _, viewModel, events ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        selectAndDelete(viewModel, "a1")

        viewModel.exitSelectionMode()
        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertTrue(viewModel.uiState.value.selectedIds.isEmpty())
        assertEquals(listOf<CommunityActivityEvent>(CommunityActivityEvent.ShowToast("삭제되었어요.")), events)
    }

    // UnknownUser는 실제로는 좋아요·북마크 취소에서만 나온다. 여기서는 ViewModel이 되살리지 않는지만 본다
    @Test
    fun `삭제 중 선택 모드를 푼 뒤 세션이 만료되면 선택을 되살리지 않는다`() = runActivityTest { repository, _, viewModel, events ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        repository.deletePostResult = Result.Failure(AppError.UnknownUser())
        selectAndDelete(viewModel, "a1")

        viewModel.exitSelectionMode()
        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertTrue(viewModel.uiState.value.selectedIds.isEmpty())
        assertTrue(events.isEmpty())
    }

    @Test
    fun `삭제 중 탭이 바뀌었으면 삭제가 실패해도 새 탭에 선택을 되살리지 않는다`() = runActivityTest { repository, _, viewModel, _ ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        repository.deletePostResult = Result.Failure(AppError.Network())
        selectAndDelete(viewModel, "a1")

        viewModel.onSelectedChange(ActivityType.LIKE)
        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertFalse(viewModel.uiState.value.isSelectionMode)
        assertTrue(viewModel.uiState.value.selectedIds.isEmpty())
    }

    @Test
    fun `삭제 중 선택 모드를 다시 켜서 고른 항목은 삭제가 실패해도 그대로 둔다`() = runActivityTest { repository, _, viewModel, _ ->
        val gate = CompletableDeferred<Unit>()
        repository.deletePostGate = gate
        repository.deletePostResult = Result.Failure(AppError.Network())
        repository.activities.value = listOf(activity("a1", "post-1"), activity("a2", "post-2"))
        runCurrent()
        selectAndDelete(viewModel, "a1")

        viewModel.exitSelectionMode()
        viewModel.toggleSelectionMode()
        viewModel.toggleItemSelection("a2")
        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.isDeleting)
        assertTrue(viewModel.uiState.value.isSelectionMode)
        assertEquals(setOf("a2"), viewModel.uiState.value.selectedIds)
    }

    // ---------- 도우미 ----------

    /** 활동들을 넣고 첫 활동의 유형 탭으로 바꾼다 */
    private fun TestScope.showTab(
        repository: FakeCommunityRepository,
        viewModel: CommunityActivityViewModel,
        vararg activities: CommunityActivity
    ) {
        repository.activities.value = activities.toList()
        viewModel.onSelectedChange(activities.first().type)
        runCurrent()
    }

    private fun TestScope.selectAndDelete(viewModel: CommunityActivityViewModel, vararg activityIds: String) {
        viewModel.toggleSelectionMode()
        activityIds.forEach { viewModel.toggleItemSelection(it) }
        viewModel.deleteSelected()
        runCurrent()
    }

    private fun runActivityTest(
        user: User? = User.create().copy(uid = "uid-1"),
        block: suspend TestScope.(
            FakeCommunityRepository,
            RecordingPostUpdateNotifier,
            CommunityActivityViewModel,
            List<CommunityActivityEvent>
        ) -> Unit
    ) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        try {
            Dispatchers.setMain(dispatcher)
            val repository = FakeCommunityRepository()
            repository.activities.value = listOf(activity("a1", "post-1"))
            val notifier = RecordingPostUpdateNotifier()
            val viewModel = CommunityActivityViewModel(
                repository = repository,
                deleteActivitiesUseCase = DeleteActivitiesUseCase(
                    repository = repository,
                    ensureCurrentUserUseCase = EnsureCurrentUserUseCase(
                        FakeUserRepository(user),
                        object : SessionExpiredNotifier {
                            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
                        }
                    ),
                    postUpdateNotifier = notifier
                )
            )
            val events = mutableListOf<CommunityActivityEvent>()
            val eventsJob = launch(dispatcher) { viewModel.event.collect { events += it } }
            block(repository, notifier, viewModel, events)
            eventsJob.cancel()
            viewModel.viewModelScope.cancel()   // 활동 목록 구독 정리
        } finally {
            Dispatchers.resetMain()
        }
    }

    private companion object {
        // 느린 응답으로 볼 지연 — 화면 로딩 표시가 보이기 시작하는 300ms(INLINE_LOADING_SHOW_DELAY_MS)보다 충분히 길게
        const val SLOW_RESPONSE_MS = 3_000L
    }

    private fun activity(id: String, targetId: String, type: String = ActivityType.POST) = CommunityActivity(
        id = id,
        uid = "uid-1",
        type = type,
        title = "제목",
        targetId = targetId,
        comment = null,
        commentId = null,
        createAt = null
    )
}
