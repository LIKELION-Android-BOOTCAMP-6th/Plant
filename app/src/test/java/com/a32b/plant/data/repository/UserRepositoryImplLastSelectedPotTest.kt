package com.a32b.plant.data.repository

import com.a32b.plant.core.util.ServerDateTracker
import com.a32b.plant.data.model.AttendanceResultDto
import com.a32b.plant.data.model.UserDto
import com.a32b.plant.data.source.local.SettingsLocalDataSource
import com.a32b.plant.data.source.remote.auth.AuthRemoteDataSource
import com.a32b.plant.data.source.remote.user.CompleteFirstLoginResult
import com.a32b.plant.data.source.remote.user.UpdateProfileResult
import com.a32b.plant.data.source.remote.user.UserRemoteDataSource
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.fake.FakeDeviceClock
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 대표 화분 저장이 서버 응답을 제한 시간만큼만 기다리는지 확인 (#627)
 * 거부 경로는 android.util.Log를 불러 JVM 단위 테스트에서 실행할 수 없다 (거부를 구분하는 것은 PendingWritesTest)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserRepositoryImplLastSelectedPotTest {

    private val remote = FakeUserRemoteDataSource()

    private fun TestScope.createRepository() = UserRepositoryImpl(
        userRemoteDataSource = remote,
        authRemoteDataSource = UnusedAuthRemoteDataSource,
        settingsLocalDataSource = UnusedSettingsLocalDataSource,
        sessionExpiredNotifier = object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = error("Unused")
        },
        serverDateTracker = ServerDateTracker(FakeDeviceClock()),
        scope = backgroundScope
    )

    @Test
    fun `서버가 저장을 확인하면 바로 Saved다`() = runTest {
        remote.write.setResult(null)

        assertEquals(Result.Success(SaveResult.Saved), createRepository().updateLastSelectedPot("uid-1", "pot-1"))
        assertEquals(0L, currentTime)
        assertEquals(listOf("uid-1" to "pot-1"), remote.savedPots)
    }

    @Test
    fun `응답이 없으면(오프라인) 5초 뒤 Pending이고 다시 보내지 않는다`() = runTest {
        assertEquals(Result.Success(SaveResult.Pending), createRepository().updateLastSelectedPot("uid-1", "pot-1"))
        assertEquals(5_000L, currentTime)
        assertEquals(listOf("uid-1" to "pot-1"), remote.savedPots)
    }

    @Test
    fun `오프라인에서 여러 번 바꿔도 매번 끝나고 고른 순서대로 보낸다`() = runTest {
        val repository = createRepository()

        listOf("pot-1", "pot-2", "pot-3").forEach { potId ->
            assertEquals(Result.Success(SaveResult.Pending), repository.updateLastSelectedPot("uid-1", potId))
        }

        assertEquals(listOf("pot-1", "pot-2", "pot-3"), remote.savedPots.map { it.second })
    }
}

/** 대표 화분 저장만 구현한 [UserRemoteDataSource]. 테스트에서 쓰지 않는 함수는 호출되면 실패한다 */
private class FakeUserRemoteDataSource : UserRemoteDataSource {
    val write = TaskCompletionSource<Void>()

    /** updateLastSelectedPot 호출 기록 (uid to potId, 보낸 순서대로) */
    val savedPots = mutableListOf<Pair<String, String>>()

    override fun updateLastSelectedPot(uid: String, potId: String): Task<Void> {
        savedPots += uid to potId
        return write.task
    }

    override suspend fun getUser(uid: String): UserDto? = error("Unused")
    override suspend fun getUserFromServer(uid: String): UserDto? = error("Unused")
    override suspend fun getUserFromCache(uid: String): UserDto? = error("Unused")
    override fun observeUser(uid: String): Flow<UserDto?> = error("Unused")
    override suspend fun createUser(uid: String, user: UserDto) = error("Unused")
    override suspend fun completeFirstLogin(uid: String, nickname: String): CompleteFirstLoginResult = error("Unused")
    override suspend fun updateProfile(uid: String, nickname: String, profileImg: String): UpdateProfileResult =
        error("Unused")
    override suspend fun checkAttendance(): AttendanceResultDto = error("Unused")
    override suspend fun warmUpAttendance() = error("Unused")
    override suspend fun updateSessionToken(uid: String, token: String?) = error("Unused")
}

private object UnusedAuthRemoteDataSource : AuthRemoteDataSource {
    override fun currentUid(): String? = error("Unused")
    override fun currentEmail(): String? = error("Unused")
    override fun hasSession(): Boolean = error("Unused")
    override fun getSignInProvider(): String? = error("Unused")
    override fun observeAuthUid(): Flow<String?> = error("Unused")
    override suspend fun signInWithGoogle(idToken: String): String = error("Unused")
    override suspend fun reauthenticateWithGoogle(idToken: String) = error("Unused")
    override suspend fun refreshIdToken() = error("Unused")
    override suspend fun deleteAccount() = error("Unused")
    override fun signOut() = error("Unused")
}

private object UnusedSettingsLocalDataSource : SettingsLocalDataSource {
    override val isDarkMode: Flow<Boolean?> = emptyFlow()
    override suspend fun updateDarkMode(isDarkMode: Boolean) = error("Unused")
    override suspend fun readNotificationGuideShownEpochDay(): Long? = error("Unused")
    override suspend fun saveNotificationGuideShownEpochDay(epochDay: Long) = error("Unused")
    override suspend fun readPotSortType(): String? = error("Unused")
    override suspend fun savePotSortType(sortTypeName: String) = error("Unused")
}
