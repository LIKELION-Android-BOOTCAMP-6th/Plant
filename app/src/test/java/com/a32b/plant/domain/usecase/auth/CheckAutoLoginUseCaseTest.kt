package com.a32b.plant.domain.usecase.auth

import com.a32b.plant.di.CurrentUser
import com.a32b.plant.di.UserModel
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.AutoLoginResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.UserSnapshot
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.fake.FakeAuthRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 자동 로그인 전에 SDK가 스스로 로그아웃한 경우(서버에서 계정 삭제 등)를 세션 만료로 안내하는지 확인한다 (#842)
 * 유저 조회 결과(서버·캐시, 문서 없음, 닉네임 미설정)와 토큰 저장 결과에 따른 분기도 확인한다 (#619)
 */
class CheckAutoLoginUseCaseTest {
    private val callLog = mutableListOf<String>()
    private val auth = FakeAuthRepository(callLog = callLog)
    private val users = FakeUserRepository(callLog = callLog)
    private val useCase = CheckAutoLoginUseCase(auth, users, SignOutUseCase(auth, users))

    private val savedUser = User.create().copy(uid = "uid-1", isFirstLogin = false)

    private fun check(): Result<AutoLoginResult> = runBlocking { useCase() }

    // 로그인 성공 경로는 전역 CurrentUser를 바꾸므로 테스트 전후로 비운다.
    @Before
    fun setUp() {
        CurrentUser.clear()
    }

    @After
    fun tearDown() {
        CurrentUser.clear()
    }

    // 켜질 때 로그인돼 있었는데 자동 로그인 시점에 없음 (버전 확인 중 토큰 갱신 실패로 SDK가 로그아웃)
    @Test
    fun signedOutBeforeAutoLoginIsSessionExpired() {
        auth.uidAtLaunch = "uid-1"
        auth.uid = null

        assertEquals(
            Result.Success(AutoLoginResult.SessionExpired(SessionExpiredReason.USER_NOT_FOUND)),
            check()
        )
        assertEquals(1, auth.signOutCalls)
    }

    @Test
    fun neverLoggedInIsNotLoggedIn() {
        auth.uidAtLaunch = null
        auth.uid = null

        assertEquals(Result.Success(AutoLoginResult.NotLoggedIn), check())
        assertEquals(0, auth.signOutCalls)
    }

    // 같은 프로세스에서 직접 로그아웃한 뒤 Activity가 다시 만들어져 자동 로그인을 다시 하는 경우
    @Test
    fun secondAutoLoginAfterManualSignOutIsNotLoggedIn() {
        auth.uidAtLaunch = "uid-1"
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(savedUser, isFromServer = false)) }
        assertTrue((check() as Result.Success).data is AutoLoginResult.LoggedIn)

        auth.uid = null

        assertEquals(Result.Success(AutoLoginResult.NotLoggedIn), check())
    }

    // 첫 자동 로그인이 남은 만료 사유로 일찍 끝나도 켜질 때 uid는 꺼내 쓴다
    @Test
    fun earlyExpiredReturnStillConsumesLaunchUid() {
        auth.uidAtLaunch = "uid-1"
        users.expiredSessionReason = SessionExpiredReason.DUPLICATE_LOGIN
        assertEquals(
            Result.Success(AutoLoginResult.SessionExpired(SessionExpiredReason.DUPLICATE_LOGIN)),
            check()
        )

        auth.uid = null

        assertEquals(Result.Success(AutoLoginResult.NotLoggedIn), check())
    }

    // 유저 조회 중에 SDK가 로그아웃해 서버가 요청을 거부한 경우
    @Test
    fun signedOutDuringUserLookupIsSessionExpired() {
        auth.uidAtLaunch = "uid-1"
        users.getUserPreferringServerResult = {
            auth.uid = null
            Result.Failure(AppError.Permission())
        }

        assertEquals(
            Result.Success(AutoLoginResult.SessionExpired(SessionExpiredReason.USER_NOT_FOUND)),
            check()
        )
        assertEquals(1, auth.signOutCalls)
    }

    // 로그인은 유지된 채 조회만 실패하면 기존대로 실패를 돌려준다
    @Test
    fun lookupFailureWhileSignedInReturnsFailure() {
        auth.uidAtLaunch = "uid-1"
        val error = AppError.Custom("유저 정보 조회 실패")
        users.getUserPreferringServerResult = { Result.Failure(error) }

        val result = check()

        assertSame(error, (result as Result.Failure).error)
        assertEquals(0, auth.signOutCalls)
    }

    // 오프라인 시작: 로그인이 유지되고 캐시로 들어간다
    @Test
    fun offlineStartWithCachedUserIsLoggedIn() {
        auth.uidAtLaunch = "uid-1"
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(savedUser, isFromServer = false)) }

        assertEquals(Result.Success(AutoLoginResult.LoggedIn("uid-1", savedUser)), check())
        assertEquals(0, auth.signOutCalls)
    }

    // 서버에서 유저를 확인하면 새 토큰을 저장하고, 저장한 토큰으로 세션을 시작한다
    @Test
    fun serverUserStartsSessionWithNewlySavedToken() {
        val user = savedUser.copy(nickname = "닉네임", profileImg = "3", activeSessionToken = "old-token")
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(user, isFromServer = true)) }

        assertEquals(Result.Success(AutoLoginResult.LoggedIn("uid-1", user)), check())

        val (uid, token) = users.sessionTokenUpdates.single()
        assertEquals("uid-1", uid)
        assertNotEquals("old-token", token)
        assertEquals(listOf(user.copy(activeSessionToken = token)), users.startedSessions)
        assertEquals(UserModel("uid-1", "닉네임", "3"), CurrentUser.user.value)
    }

    // 토큰을 저장하지 못해도 로그인은 되고, 토큰 없이 세션을 시작한다
    @Test
    fun tokenSaveFailureStillLogsInWithoutToken() {
        val user = savedUser.copy(activeSessionToken = "old-token")
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(user, isFromServer = true)) }
        users.updateSessionTokenResult = Result.Failure(AppError.Network())

        assertEquals(Result.Success(AutoLoginResult.LoggedIn("uid-1", user)), check())
        assertEquals(1, users.sessionTokenUpdates.size)
        assertNull(users.startedSessions.single().activeSessionToken)
    }

    // 캐시로 들어갈 때는 새 토큰을 쓰지 않고 기존 토큰을 유지한다
    @Test
    fun cachedUserKeepsExistingTokenWithoutWriting() {
        val user = savedUser.copy(activeSessionToken = "old-token")
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(user, isFromServer = false)) }

        check()

        assertTrue(users.sessionTokenUpdates.isEmpty())
        assertEquals("old-token", users.startedSessions.single().activeSessionToken)
    }

    // 유저 문서가 없거나 닉네임 미설정이면 로그인 화면으로 보낸다. 로그아웃은 서버 응답일 때만,
    // 유저 구독을 먼저 끊고 한다 (#842)
    @Test
    fun missingOrUnfinishedUserIsNotLoggedInAndSignsOutOnlyForServerResponse() {
        for (user in listOf(null, savedUser.copy(isFirstLogin = true))) {
            for (isFromServer in listOf(true, false)) {
                callLog.clear()
                users.getUserPreferringServerResult = { Result.Success(UserSnapshot(user, isFromServer)) }

                assertEquals(Result.Success(AutoLoginResult.NotLoggedIn), check())
                val expectedCalls = if (isFromServer) listOf("endUserSession", "signOut") else emptyList()
                assertEquals("user=$user, isFromServer=$isFromServer", expectedCalls, callLog)
            }
        }
        assertTrue(users.sessionTokenUpdates.isEmpty())
        assertTrue(users.startedSessions.isEmpty())
    }

    // isFirstLogin 값이 없는 유저는 닉네임 미설정으로 보지 않는다
    @Test
    fun userWithoutFirstLoginValueIsLoggedIn() {
        val user = savedUser.copy(isFirstLogin = null)
        users.getUserPreferringServerResult = { Result.Success(UserSnapshot(user, isFromServer = true)) }

        assertEquals(Result.Success(AutoLoginResult.LoggedIn("uid-1", user)), check())
    }

    // 유저 조회 중에 이전 세션이 만료를 감지하면, 조회 결과와 관계없이 토큰을 쓰지 않고 만료로 안내한다 (#509)
    @Test
    fun expiredDuringUserLookupWinsOverLookupResult() {
        val lookupResults = listOf(
            Result.Success(UserSnapshot(savedUser, isFromServer = true)),
            Result.Success(UserSnapshot(null, isFromServer = true)),
            Result.Failure(AppError.Network())
        )
        for (lookupResult in lookupResults) {
            auth.signOutCalls = 0
            users.getUserPreferringServerResult = {
                users.expiredSessionReason = SessionExpiredReason.DUPLICATE_LOGIN
                lookupResult
            }

            assertEquals(
                Result.Success(AutoLoginResult.SessionExpired(SessionExpiredReason.DUPLICATE_LOGIN)),
                check()
            )
            assertEquals(1, auth.signOutCalls)
        }
        assertTrue(users.sessionTokenUpdates.isEmpty())
        assertTrue(users.startedSessions.isEmpty())
    }
}
