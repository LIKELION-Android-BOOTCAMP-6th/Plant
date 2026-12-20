package com.a32b.plant.domain.usecase.auth

import com.a32b.plant.di.CurrentUser
import com.a32b.plant.di.UserModel
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SignInResult
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.result.Result
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 로그인 직후 유저 문서 확인·생성, 세션 토큰 저장, 첫 로그인 여부 판정 (#619) */
class ResolveUserSessionUseCaseTest {
    private val users = FakeUserRepository()
    private val useCase = ResolveUserSessionUseCase(users)

    private val savedUser = User.create().copy(
        uid = "uid-1", nickname = "닉네임", profileImg = "3", isFirstLogin = false, activeSessionToken = "old-token"
    )
    private val newUser = User.create().copy(uid = "uid-1")

    private fun resolve(): Result<SignInResult> = runBlocking { useCase("uid-1") }

    // 성공 경로는 전역 CurrentUser를 바꾸므로 테스트 전후로 비운다
    @Before
    fun setUp() {
        CurrentUser.clear()
    }

    @After
    fun tearDown() {
        CurrentUser.clear()
    }

    private fun assertSessionNotStarted() {
        assertTrue(users.sessionTokenUpdates.isEmpty())
        assertTrue(users.startedSessions.isEmpty())
        assertNull(CurrentUser.user.value)
    }

    @Test
    fun `기존 유저는 새로 만들지 않고 새로 저장한 토큰으로 세션을 시작한다`() {
        users.getUserResult = Result.Success(savedUser)

        assertEquals(Result.Success(SignInResult("uid-1", "닉네임", isFirstLogin = false)), resolve())

        assertTrue(users.createdUids.isEmpty())
        val (uid, token) = users.sessionTokenUpdates.single()
        assertEquals("uid-1", uid)
        assertNotEquals("old-token", token)
        assertEquals(listOf(savedUser.copy(activeSessionToken = token)), users.startedSessions)
        assertEquals(UserModel("uid-1", "닉네임", "3"), CurrentUser.user.value)
    }

    @Test
    fun `유저 문서가 없으면 새로 만들고 첫 로그인으로 판정한다`() {
        users.getUserResult = Result.Success(null)
        users.createUserResult = Result.Success(newUser)

        assertEquals(Result.Success(SignInResult("uid-1", "", isFirstLogin = true)), resolve())

        assertEquals(listOf("uid-1"), users.createdUids)
        assertEquals("uid-1", users.startedSessions.single().uid)
    }

    @Test
    fun `닉네임 설정 전인 기존 유저는 첫 로그인으로 판정한다`() {
        users.getUserResult = Result.Success(savedUser.copy(isFirstLogin = true))

        assertEquals(true, (resolve() as Result.Success).data.isFirstLogin)
        assertTrue(users.createdUids.isEmpty())
    }

    @Test
    fun `isFirstLogin 값이 없는 유저는 첫 로그인이 아니다`() {
        users.getUserResult = Result.Success(savedUser.copy(isFirstLogin = null))

        assertEquals(false, (resolve() as Result.Success).data.isFirstLogin)
    }

    @Test
    fun `유저 조회가 실패하면 유저를 만들거나 세션을 시작하지 않는다`() {
        val failure = Result.Failure(AppError.Network())
        users.getUserResult = failure

        assertEquals(failure, resolve())
        assertTrue(users.createdUids.isEmpty())
        assertSessionNotStarted()
    }

    @Test
    fun `유저 생성이 실패하면 세션을 시작하지 않는다`() {
        val failure = Result.Failure(AppError.Network())
        users.getUserResult = Result.Success(null)
        users.createUserResult = failure

        assertEquals(failure, resolve())
        assertSessionNotStarted()
    }

    @Test
    fun `토큰 저장이 실패해도 로그인되고 토큰 없이 세션을 시작한다`() {
        users.getUserResult = Result.Success(savedUser)
        users.updateSessionTokenResult = Result.Failure(AppError.Network())

        assertEquals(Result.Success(SignInResult("uid-1", "닉네임", isFirstLogin = false)), resolve())
        assertNull(users.startedSessions.single().activeSessionToken)
    }

    @Test
    fun `다시 로그인하면 유저를 또 만들지 않고 토큰만 새로 만든다`() {
        users.getUserResult = Result.Success(null)
        users.createUserResult = Result.Success(newUser)
        resolve()

        users.getUserResult = Result.Success(newUser)
        resolve()

        assertEquals(1, users.createdUids.size)
        assertEquals(2, users.sessionTokenUpdates.distinct().size)
    }
}
