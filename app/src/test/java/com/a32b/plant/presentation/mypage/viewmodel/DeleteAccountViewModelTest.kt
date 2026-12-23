package com.a32b.plant.presentation.mypage.viewmodel

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.UserSnapshot
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.auth.DeleteAccountUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeAuthRepository
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.createRunningStudySessionController
import com.a32b.plant.fake.createStudySessionController
import com.a32b.plant.presentation.studying.session.StudySessionController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeleteAccountViewModelTest {
    // 기기의 로그인 정보가 없는 경우. 세션 만료 안내는 UseCase가 다시 시작한 세션이 보내므로 화면은 토스트를 띄우지 않는다
    @Test
    fun unknownUserDuringReauthenticationShowsNoToast() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.UnknownUser()))
            auth.uid = null
            val viewModel = createViewModel(auth)
            val events = mutableListOf<DeleteAccountEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(emptyList<DeleteAccountEvent>(), events)
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(0, auth.deleteAccountCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // 이전 탈퇴 요청이 서버에서 끝났는데 응답만 받지 못한 뒤 다시 시도한 경우 (#457).
    // 재인증이 계정 없음으로 실패하며 SDK가 스스로 로그아웃해도 세션 만료 대신 탈퇴 완료로 끝나야 한다 (#902)
    @Test
    fun alreadyDeletedAccountDuringReauthenticationCompletesDeletion() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.AccountNotFound()))
            auth.onReauthenticate = { auth.uid = null }
            val notifier = CountingSessionExpiredNotifier()
            val viewModel = createViewModel(auth, notifier)
            val events = mutableListOf<DeleteAccountEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(
                listOf(
                    DeleteAccountEvent.ShowToast("회원 탈퇴가 완료되었어요."),
                    DeleteAccountEvent.NavigateToSignIn
                ),
                events
            )
            assertEquals(0, notifier.calls)
            assertEquals(1, auth.signOutCalls)
            assertFalse(viewModel.uiState.value.isLoading)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // 처리 실패 시 로딩 덮개(LoadingDialog)가 사라지고 토스트가 떠야 한다 (#648)
    @Test
    fun networkFailureDuringReauthenticationStopsLoadingAndShowsToast() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.Network()))
            val viewModel = createViewModel(auth)
            val events = mutableListOf<DeleteAccountEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(listOf(DeleteAccountEvent.ShowToast(AppError.Network().message)), events)
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(0, auth.deleteAccountCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // 재인증 뒤 서버 탈퇴 함수가 실패한 경우도 덮개가 사라지고 토스트가 떠야 한다 (#648)
    @Test
    fun networkFailureDuringDeleteStopsLoadingAndShowsToast() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Network()))
            val viewModel = createViewModel(auth)
            val events = mutableListOf<DeleteAccountEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(listOf(DeleteAccountEvent.ShowToast(AppError.Network().message)), events)
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(1, auth.deleteAccountCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // 서버가 users/{uid}를 지운 뒤 멈춘 경우 (#904). 실패 안내 뒤 같은 화면에서 다시 시도하면
    // 세션이 끊겨 현재 유저가 없어도 세션 만료 없이 탈퇴 완료로 끝나야 한다
    @Test
    fun incompleteDeletionRetryCompletesWithoutSessionExpiry() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Unknown()))
            val notifier = CountingSessionExpiredNotifier()
            val viewModel = createViewModel(auth, notifier, userDocumentOnServer = null)
            val events = mutableListOf<DeleteAccountEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(listOf(DeleteAccountEvent.ShowToast(AppError.AccountDeletionIncomplete().message)), events)
            assertFalse(viewModel.uiState.value.isLoading)

            events.clear()
            auth.deleteAccountResult = Result.Success(Unit)
            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(
                listOf(
                    DeleteAccountEvent.ShowToast("회원 탈퇴가 완료되었어요."),
                    DeleteAccountEvent.NavigateToSignIn
                ),
                events
            )
            assertEquals(0, notifier.calls)
            assertEquals(2, auth.deleteAccountCalls)
            assertEquals(1, auth.signOutCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // 이어서 다시 시도한 결과가 다른 오류(네트워크)여도 이어서 다시 시도할 상태가 유지돼야 한다 (#904).
    // 유지되지 않으면 다음 시도가 현재 유저 확인에서 세션 만료로 끝난다
    @Test
    fun incompleteDeletionStateSurvivesOtherRetryFailure() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Unknown()))
            val notifier = CountingSessionExpiredNotifier()
            val viewModel = createViewModel(auth, notifier, userDocumentOnServer = null)
            val events = mutableListOf<DeleteAccountEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            // 이어서 다시 시도: 재인증이 네트워크 오류
            events.clear()
            auth.reauthenticationResult = Result.Failure(AppError.Network())
            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(listOf(DeleteAccountEvent.ShowToast(AppError.Network().message)), events)

            // 세 번째 시도: 이어서 다시 시도 경로로 끝까지 성공
            events.clear()
            auth.reauthenticationResult = Result.Success(Unit)
            auth.deleteAccountResult = Result.Success(Unit)
            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertEquals(
                listOf(
                    DeleteAccountEvent.ShowToast("회원 탈퇴가 완료되었어요."),
                    DeleteAccountEvent.NavigateToSignIn
                ),
                events
            )
            assertEquals(0, notifier.calls)
            assertEquals(2, auth.deleteAccountCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // 공부 중 탈퇴 (#883): 탈퇴를 시작하기 전에 시간을 백업하고 타이머를 멈추고 "공부 중" 표시를 지운다
    @Test
    fun deletionWhileStudyingStopsTimerBeforeReauthentication() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val auth = FakeAuthRepository()
            val users = FakeUserRepository(User.create().copy(uid = "uid-1"))
            val studying = FakeStudyingRepository()
            val controller = createRunningStudySessionController(studying, users, auth)
            assertTrue(controller.isRunning)
            var isBackedUpBeforeReauthentication = false
            auth.onReauthenticate = {
                isBackedUpBeforeReauthentication = studying.savedLocalSessions.last().isPaused && controller.state.value == null
            }
            val viewModel = createViewModel(auth, users = users, studySessionController = controller)

            viewModel.reauthenticateWithGoogleAndDelete("token")
            runCurrent()

            assertTrue(isBackedUpBeforeReauthentication)
            assertEquals(1, studying.deleteStudyingUserCalls)
            assertEquals(1, auth.deleteAccountCalls)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // 확인 단계를 ViewModel이 들고 있어 화면이 회전해도 유지된다 (#613)
    @Test
    fun deletionIsRequestedOnlyAfterSecondConfirm() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val viewModel = createViewModel(FakeAuthRepository())
            val events = mutableListOf<DeleteAccountEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            // 창이 없을 때는 아무 일도 하지 않는다
            viewModel.onDeleteConfirmClick()
            assertNull(viewModel.uiState.value.confirmStep)

            // 2차에서 취소하고 다시 열면 1차부터 시작한다
            viewModel.openDeleteConfirm()
            viewModel.onDeleteConfirmClick()
            assertEquals(DeleteConfirmStep.SECOND, viewModel.uiState.value.confirmStep)
            viewModel.dismissDeleteConfirm()
            viewModel.openDeleteConfirm()
            assertEquals(DeleteConfirmStep.FIRST, viewModel.uiState.value.confirmStep)
            assertEquals(emptyList<DeleteAccountEvent>(), events)

            viewModel.onDeleteConfirmClick()
            viewModel.onDeleteConfirmClick()
            runCurrent()
            assertNull(viewModel.uiState.value.confirmStep)
            assertTrue(viewModel.uiState.value.isLoading)
            assertEquals(listOf<DeleteAccountEvent>(DeleteAccountEvent.RequestGoogleReauth), events)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun createViewModel(
        auth: FakeAuthRepository,
        notifier: SessionExpiredNotifier = CountingSessionExpiredNotifier(),
        // 서버 함수 호출 실패 뒤 확인하는 서버의 유저 문서. 기본값은 문서가 남아 있음(users/{uid}를 지우기 전에 멈춤)
        userDocumentOnServer: User? = User.create().copy(uid = "uid-1"),
        users: FakeUserRepository = FakeUserRepository(User.create().copy(uid = "uid-1")),
        studySessionController: StudySessionController = createStudySessionController(users = users, auth = auth)
    ): DeleteAccountViewModel {
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(userDocumentOnServer, isFromServer = true)) }
        return DeleteAccountViewModel(
            deleteAccountUseCase = DeleteAccountUseCase(
                authRepository = auth,
                userRepository = users,
                studyingRepository = FakeStudyingRepository(),
                ensureCurrentUserUseCase = EnsureCurrentUserUseCase(users, notifier)
            ),
            studySessionController = studySessionController
        )
    }

    private class CountingSessionExpiredNotifier : SessionExpiredNotifier {
        var calls = 0
        override fun notifySessionExpired(reason: SessionExpiredReason) {
            calls++
        }
    }
}
