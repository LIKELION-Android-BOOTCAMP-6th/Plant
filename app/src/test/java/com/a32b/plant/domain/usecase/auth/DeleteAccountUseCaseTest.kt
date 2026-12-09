package com.a32b.plant.domain.usecase.auth

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.UserSnapshot
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeAuthRepository
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteAccountUseCaseTest {
    @Test
    fun `successful deletion ends session signs out and clears local settings`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(testUser(), callLog = clock.calls)
        val auth = FakeAuthRepository(callLog = clock.calls)
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        assertTrue(useCase(GOOGLE_ID_TOKEN) is Result.Success)

        assertEquals(0, sessionExpiredEvents)
        // 구독 해제 → 재인증 → 토큰 갱신 → 함수 호출 → 로컬 정리(구독 해제는 멱등) → 로그아웃 순서
        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "deleteAccount", "endUserSession", "signOut"),
            clock.calls
        )
        assertTrue(users.startedSessions.isEmpty())
        assertTrue(users.currentUser.value == null)
        assertEquals(listOf(false), users.darkModeUpdates)
        assertEquals(1, study.clearLocalSessionCalls)
    }

    @Test
    fun `function failure restores session keeps local settings and retry succeeds`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        // 서버가 users/{uid}를 지우기 전에 멈춤 (#904)
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(user, isFromServer = true)) }
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        val failed = useCase(GOOGLE_ID_TOKEN)

        assertEquals(Result.Failure(AppError.Network()), failed)
        // 함수 호출 실패 뒤 토큰 갱신·유저 문서로 서버 진행 상태를 확인하고 세션을 다시 시작한다
        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "deleteAccount", "refreshIdToken", "startUserSession"),
            clock.calls
        )
        assertEquals(listOf(user), users.startedSessions)
        assertEquals(user, users.currentUser.value)
        assertEquals(0, auth.signOutCalls)
        assertTrue(users.darkModeUpdates.isEmpty())
        assertEquals(0, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)

        // 재시도: 서버가 남은 단계부터 이어서 처리해 성공
        auth.deleteAccountResult = Result.Success(Unit)
        assertTrue(useCase(GOOGLE_ID_TOKEN) is Result.Success)
        assertEquals(2, auth.deleteAccountCalls)
        assertEquals(1, auth.signOutCalls)
        assertTrue(users.currentUser.value == null)
    }

    @Test
    fun `stale reauthentication message from server is passed through`() = runBlocking {
        val clock = CallClock()
        val message = "보안을 위해 Google 계정을 다시 확인한 뒤 시도해주세요."
        val users = FakeUserRepository(testUser(), callLog = clock.calls)
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(testUser(), isFromServer = true)) }
        val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Custom(message)), callLog = clock.calls)
        val useCase = createUseCase(users, auth)

        val result = useCase(GOOGLE_ID_TOKEN)

        assertEquals(Result.Failure(AppError.Custom(message)), result)
        assertEquals(1, users.startedSessions.size)
        assertEquals(0, auth.signOutCalls)
    }

    @Test
    fun `token refresh failure restores session without calling function`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val auth = FakeAuthRepository(refreshResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        val useCase = createUseCase(users, auth)

        assertEquals(Result.Failure(AppError.Network()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "startUserSession"),
            clock.calls
        )
        assertEquals(user, users.currentUser.value)
        assertEquals(0, auth.signOutCalls)
    }

    // 재인증은 성공했는데 토큰 갱신이 계정 없음으로 실패 (SDK가 스스로 로그아웃) (#902)
    @Test
    fun `already deleted auth account on token refresh is treated as completed deletion`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(testUser(), callLog = clock.calls)
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(refreshResult = Result.Failure(AppError.AccountNotFound()), callLog = clock.calls)
        // SDK가 로그아웃하는 시점에 세션 구독이 이미 끊겨 있어야 세션 만료로 받지 않는다
        var sessionAliveAtSdkSignOut: Boolean? = null
        auth.onRefresh = {
            sessionAliveAtSdkSignOut = users.currentUser.value != null
            auth.uid = null
        }
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        assertTrue(useCase(GOOGLE_ID_TOKEN) is Result.Success)

        assertEquals(false, sessionAliveAtSdkSignOut)
        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "endUserSession", "signOut"),
            clock.calls
        )
        assertTrue(users.startedSessions.isEmpty())
        assertTrue(users.currentUser.value == null)
        assertEquals(listOf(false), users.darkModeUpdates)
        assertEquals(1, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 탈퇴 응답을 못 받은 뒤 재시도, 재인증이 계정 없음으로 실패 (SDK가 스스로 로그아웃) (#902 버그 재현)
    @Test
    fun `already deleted auth account on reauthentication is treated as completed deletion`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(testUser(), callLog = clock.calls)
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(
            reauthenticationResult = Result.Failure(AppError.AccountNotFound()),
            callLog = clock.calls
        )
        var sessionAliveAtSdkSignOut: Boolean? = null
        auth.onReauthenticate = {
            sessionAliveAtSdkSignOut = users.currentUser.value != null
            auth.uid = null
        }
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        assertTrue(useCase(GOOGLE_ID_TOKEN) is Result.Success)

        assertEquals(false, sessionAliveAtSdkSignOut)
        // 계정 없음이면 토큰 갱신으로 다시 확인하지 않는다
        assertEquals(listOf("endUserSession", "reauthenticateWithGoogle", "endUserSession", "signOut"), clock.calls)
        assertEquals(0, auth.deleteAccountCalls)
        assertTrue(users.startedSessions.isEmpty())
        assertEquals(listOf(false), users.darkModeUpdates)
        assertEquals(1, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 재인증이 계정 없음이 아닌 오류(사용자 불일치 등)로 실패했지만 서버에서 계정이 이미 지워진 경우 (#902)
    @Test
    fun `other reauthentication error with deleted account is confirmed by token refresh`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(testUser(), callLog = clock.calls)
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(
            reauthenticationResult = Result.Failure(AppError.Unknown()),
            refreshResult = Result.Failure(AppError.AccountNotFound()),
            callLog = clock.calls
        )
        auth.onRefresh = { auth.uid = null }
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        assertTrue(useCase(GOOGLE_ID_TOKEN) is Result.Success)

        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "endUserSession", "signOut"),
            clock.calls
        )
        assertEquals(0, auth.deleteAccountCalls)
        assertTrue(users.startedSessions.isEmpty())
        assertEquals(1, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 계정은 그대로인데 다른 Google 계정을 고른 경우 등: 원래 오류를 그대로 돌려주고 탈퇴하지 않는다
    @Test
    fun `other reauthentication error with existing account keeps session and returns original error`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val study = FakeStudyingRepository()
        val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.Unknown()), callLog = clock.calls)
        val useCase = createUseCase(users, auth, study)

        assertEquals(Result.Failure(AppError.Unknown()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "startUserSession"),
            clock.calls
        )
        assertEquals(0, auth.deleteAccountCalls)
        assertEquals(user, users.currentUser.value)
        assertEquals(0, auth.signOutCalls)
        assertTrue(users.darkModeUpdates.isEmpty())
        assertEquals(0, study.clearLocalSessionCalls)
    }

    // 확인용 토큰 갱신이 SDK 로그아웃 없이 실패하면(네트워크 등) 그 오류가 아니라 원래 재인증 오류를 돌려준다
    @Test
    fun `failed account check after reauthentication error returns original reauthentication error`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val auth = FakeAuthRepository(
            reauthenticationResult = Result.Failure(AppError.Unknown()),
            refreshResult = Result.Failure(AppError.Network()),
            callLog = clock.calls
        )
        val useCase = createUseCase(users, auth)

        assertEquals(Result.Failure(AppError.Unknown()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "startUserSession"),
            clock.calls
        )
        assertEquals(0, auth.deleteAccountCalls)
        assertEquals(user, users.currentUser.value)
        assertEquals(0, auth.signOutCalls)
    }

    @Test
    fun `network failure on reauthentication restores session without checking account`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        val useCase = createUseCase(users, auth) { sessionExpiredEvents++ }

        assertEquals(Result.Failure(AppError.Network()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(listOf("endUserSession", "reauthenticateWithGoogle", "startUserSession"), clock.calls)
        assertEquals(user, users.currentUser.value)
        assertEquals(0, auth.signOutCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 재인증이 계정 없음 외의 사유로 실패하며 SDK가 스스로 로그아웃한 경우.
    // 다시 시작한 세션의 로그인 상태 구독이 만료를 안내하므로 UnknownUser로 돌려줘 화면이 토스트를 띄우지 않게 한다
    @Test
    fun `sdk sign out on other reauthentication error returns unknown user and restores session`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.Unknown()), callLog = clock.calls)
        auth.onReauthenticate = { auth.uid = null }
        val useCase = createUseCase(users, auth)

        assertEquals(Result.Failure(AppError.UnknownUser()), useCase(GOOGLE_ID_TOKEN))

        // 로그인 정보가 없어 토큰 갱신으로 확인할 수 없으므로 부르지 않는다
        assertEquals(listOf("endUserSession", "reauthenticateWithGoogle", "startUserSession"), clock.calls)
        assertEquals(listOf(user), users.startedSessions)
        assertEquals(0, auth.signOutCalls)
    }

    // 재인증은 성공했는데 토큰 갱신이 계정 없음 외의 사유로 실패하며 SDK가 스스로 로그아웃한 경우.
    // 재인증 단계와 같이 UnknownUser를 돌려주고 세션을 다시 시작한다
    @Test
    fun `sdk sign out on token refresh error returns unknown user and restores session`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val auth = FakeAuthRepository(refreshResult = Result.Failure(AppError.Unknown()), callLog = clock.calls)
        auth.onRefresh = { auth.uid = null }
        val useCase = createUseCase(users, auth)

        assertEquals(Result.Failure(AppError.UnknownUser()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "startUserSession"),
            clock.calls
        )
        assertEquals(0, auth.deleteAccountCalls)
        assertEquals(listOf(user), users.startedSessions)
        assertEquals(0, auth.signOutCalls)
    }

    @Test
    fun `cancellation during reauthentication restores session`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val auth = FakeAuthRepository(
            onReauthenticate = { throw CancellationException("test cancellation") },
            callLog = clock.calls
        )
        val useCase = createUseCase(users, auth)

        val cancelled = try {
            useCase(GOOGLE_ID_TOKEN)
            false
        } catch (_: CancellationException) {
            true
        }

        assertTrue(cancelled)
        assertEquals(listOf("endUserSession", "reauthenticateWithGoogle", "startUserSession"), clock.calls)
        assertEquals(listOf(user), users.startedSessions)
        assertEquals(user, users.currentUser.value)
        assertEquals(0, auth.deleteAccountCalls)
        assertEquals(0, auth.signOutCalls)
    }

    @Test
    fun `cancellation during function call restores session`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        val auth = FakeAuthRepository(onDeleteAccount = { throw CancellationException("test cancellation") }, callLog = clock.calls)
        val useCase = createUseCase(users, auth)

        val cancelled = try {
            useCase(GOOGLE_ID_TOKEN)
            false
        } catch (_: CancellationException) {
            true
        }

        assertTrue(cancelled)
        assertEquals(listOf(user), users.startedSessions)
        assertEquals(user, users.currentUser.value)
        assertEquals(0, auth.signOutCalls)
    }

    // 서버가 Auth 계정까지 지운 뒤 응답을 받지 못함, 온라인 (#904 버그 재현).
    // 확인용 토큰 갱신이 계정 없음으로 실패하며 SDK가 스스로 로그아웃해도 세션 만료 없이 탈퇴 완료로 끝나야 한다
    @Test
    fun `function failure after auth account deletion is treated as completed deletion`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(testUser(), callLog = clock.calls)
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        var sessionAliveAtSdkSignOut: Boolean? = null
        auth.onRefresh = {
            // 두 번째 토큰 갱신(함수 호출 실패 뒤 확인)에서 계정 없음
            if (auth.refreshCalls == 2) {
                sessionAliveAtSdkSignOut = users.currentUser.value != null
                auth.refreshResult = Result.Failure(AppError.AccountNotFound())
                auth.uid = null
            }
        }
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        assertTrue(useCase(GOOGLE_ID_TOKEN) is Result.Success)

        assertEquals(false, sessionAliveAtSdkSignOut)
        assertEquals(
            listOf(
                "endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "deleteAccount",
                "refreshIdToken", "endUserSession", "signOut"
            ),
            clock.calls
        )
        assertTrue(users.startedSessions.isEmpty())
        assertNull(users.currentUser.value)
        assertEquals(listOf(false), users.darkModeUpdates)
        assertEquals(1, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 서버가 users/{uid}를 지운 뒤 다음 단계에서 실패해 Auth 계정이 남음 (#904).
    // 세션을 다시 시작하지 않고 AccountDeletionIncomplete로 실패한 뒤, 이어서 다시 시도하면 탈퇴가 끝나야 한다
    @Test
    fun `function failure after user document deletion keeps session ended and resumed retry completes`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(testUser(), callLog = clock.calls)
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(null, isFromServer = true)) }
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(
            deleteAccountResult = Result.Failure(AppError.Custom("탈퇴 처리 중 문제가 발생했어요. 다시 시도해주세요.")),
            callLog = clock.calls
        )
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        assertEquals(Result.Failure(AppError.AccountDeletionIncomplete()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "deleteAccount", "refreshIdToken"),
            clock.calls
        )
        assertTrue(users.startedSessions.isEmpty())
        assertNull(users.currentUser.value)
        assertEquals(0, auth.signOutCalls)
        assertTrue(users.darkModeUpdates.isEmpty())
        assertEquals(0, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)

        // 같은 화면에서 다시 시도: 현재 유저가 없어도 세션 만료 없이 남은 단계를 마친다
        clock.calls.clear()
        auth.deleteAccountResult = Result.Success(Unit)
        assertTrue(useCase(GOOGLE_ID_TOKEN, resumingIncomplete = true) is Result.Success)

        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "deleteAccount", "endUserSession", "signOut"),
            clock.calls
        )
        assertTrue(users.startedSessions.isEmpty())
        assertEquals(listOf(false), users.darkModeUpdates)
        assertEquals(1, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 문서 없음이 캐시에서 읽은 결과면 서버 상태로 믿지 않고 지금처럼 세션을 다시 시작한다
    @Test
    fun `missing user document from cache restores session with original error`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(null, isFromServer = false)) }
        val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        val useCase = createUseCase(users, auth)

        assertEquals(Result.Failure(AppError.Network()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(listOf(user), users.startedSessions)
        assertEquals(0, auth.signOutCalls)
    }

    // 유저 문서 읽기 자체가 실패하면 진행 상태를 알 수 없으므로 원래 오류를 돌려주고 세션을 다시 시작한다
    @Test
    fun `failed user document check restores session with original error`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        users.getUserPreferringServerResult = { Result.Failure(AppError.Unknown()) }
        val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        val useCase = createUseCase(users, auth)

        assertEquals(Result.Failure(AppError.Network()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(listOf(user), users.startedSessions)
        assertEquals(0, auth.signOutCalls)
    }

    // 확인용 토큰 갱신이 네트워크 오류면 유저 문서를 읽지 않고 원래 오류를 돌려준다
    @Test
    fun `failed token check after function failure restores session without reading user document`() = runBlocking {
        val clock = CallClock()
        val user = testUser()
        val users = FakeUserRepository(user, callLog = clock.calls)
        var documentReads = 0
        users.getUserPreferringServerResult = {
            documentReads++
            Result.Success(UserSnapshot(null, isFromServer = true))
        }
        val auth = FakeAuthRepository(deleteAccountResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        auth.onRefresh = { if (auth.refreshCalls == 2) auth.refreshResult = Result.Failure(AppError.Network()) }
        val useCase = createUseCase(users, auth)

        assertEquals(Result.Failure(AppError.Network()), useCase(GOOGLE_ID_TOKEN))

        assertEquals(0, documentReads)
        assertEquals(
            listOf("endUserSession", "reauthenticateWithGoogle", "refreshIdToken", "deleteAccount", "refreshIdToken", "startUserSession"),
            clock.calls
        )
        assertEquals(listOf(user), users.startedSessions)
    }

    // 이어서 다시 시도했는데 또 실패한 경우: 세션은 계속 끊어 두고 다시 시도할 수 있게 한다 (#904)
    @Test
    fun `resumed retry failure keeps session ended`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(null, callLog = clock.calls)
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(null, isFromServer = true)) }
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.Network()), callLog = clock.calls)
        val useCase = createUseCase(users, auth) { sessionExpiredEvents++ }

        // 재인증 단계 실패는 그 오류를 그대로 돌려준다
        assertEquals(Result.Failure(AppError.Network()), useCase(GOOGLE_ID_TOKEN, resumingIncomplete = true))
        // 함수 호출이 다시 실패하고 문서가 여전히 없으면 AccountDeletionIncomplete
        auth.reauthenticationResult = Result.Success(Unit)
        auth.deleteAccountResult = Result.Failure(AppError.Custom("탈퇴 처리 중 문제가 발생했어요. 다시 시도해주세요."))
        assertEquals(
            Result.Failure(AppError.AccountDeletionIncomplete()),
            useCase(GOOGLE_ID_TOKEN, resumingIncomplete = true)
        )

        assertTrue(users.startedSessions.isEmpty())
        assertEquals(0, auth.signOutCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 이어서 다시 시도하는 중 재인증이 계정 없음으로 실패 (그 사이 서버가 끝까지 지움) → 탈퇴 완료
    @Test
    fun `resumed retry with already deleted account completes deletion`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(null, callLog = clock.calls)
        val study = FakeStudyingRepository()
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(
            reauthenticationResult = Result.Failure(AppError.AccountNotFound()),
            callLog = clock.calls
        )
        auth.onReauthenticate = { auth.uid = null }
        val useCase = createUseCase(users, auth, study) { sessionExpiredEvents++ }

        assertTrue(useCase(GOOGLE_ID_TOKEN, resumingIncomplete = true) is Result.Success)

        assertEquals(listOf("endUserSession", "reauthenticateWithGoogle", "endUserSession", "signOut"), clock.calls)
        assertEquals(1, study.clearLocalSessionCalls)
        assertEquals(0, sessionExpiredEvents)
    }

    // 이어서 다시 시도할 때 기기에 로그인 정보가 없으면, 다시 시작할 세션이 없으므로 직접 세션 만료를 알린다
    @Test
    fun `resumed retry without signed in account notifies session expired`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(null, callLog = clock.calls)
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(callLog = clock.calls)
        auth.uid = null
        val useCase = createUseCase(users, auth) { sessionExpiredEvents++ }

        assertEquals(Result.Failure(AppError.UnknownUser()), useCase(GOOGLE_ID_TOKEN, resumingIncomplete = true))

        assertEquals(listOf("endUserSession"), clock.calls)
        assertEquals(1, sessionExpiredEvents)
    }

    // 이어서 다시 시도하는 중 SDK가 계정 없음 외의 사유로 스스로 로그아웃한 경우도 직접 세션 만료를 알린다
    @Test
    fun `sdk sign out during resumed retry notifies session expired`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(null, callLog = clock.calls)
        var sessionExpiredEvents = 0
        val auth = FakeAuthRepository(reauthenticationResult = Result.Failure(AppError.Unknown()), callLog = clock.calls)
        auth.onReauthenticate = { auth.uid = null }
        val useCase = createUseCase(users, auth) { sessionExpiredEvents++ }

        assertEquals(Result.Failure(AppError.UnknownUser()), useCase(GOOGLE_ID_TOKEN, resumingIncomplete = true))

        assertEquals(listOf("endUserSession", "reauthenticateWithGoogle"), clock.calls)
        assertTrue(users.startedSessions.isEmpty())
        assertEquals(1, sessionExpiredEvents)
    }

    @Test
    fun `missing current user notifies session expired without calling function`() = runBlocking {
        val clock = CallClock()
        val users = FakeUserRepository(null, callLog = clock.calls)
        val auth = FakeAuthRepository(callLog = clock.calls)
        var sessionExpiredEvents = 0
        val useCase = createUseCase(users, auth) { sessionExpiredEvents++ }

        val result = useCase(GOOGLE_ID_TOKEN)

        assertEquals(Result.Failure(AppError.UnknownUser()), result)
        assertEquals(1, sessionExpiredEvents)
        assertTrue(clock.calls.isEmpty())
    }

    private fun createUseCase(
        users: FakeUserRepository,
        auth: AuthRepository,
        study: StudyingRepository = FakeStudyingRepository(),
        onSessionExpired: () -> Unit = {}
    ) = DeleteAccountUseCase(
        authRepository = auth,
        userRepository = users,
        studyingRepository = study,
        ensureCurrentUserUseCase = EnsureCurrentUserUseCase(
            users,
            object : SessionExpiredNotifier {
                override fun notifySessionExpired(reason: SessionExpiredReason) = onSessionExpired()
            }
        )
    )

    private fun testUser() = User.create().copy(
        uid = "uid-1",
        nickname = "test-user",
        activeSessionToken = "session-1"
    )

    private companion object {
        const val GOOGLE_ID_TOKEN = "google-id-token"
    }

    /** 두 저장소의 호출을 일어난 순서대로 기록한다. */
    private class CallClock {
        val calls = mutableListOf<String>()
    }
}
