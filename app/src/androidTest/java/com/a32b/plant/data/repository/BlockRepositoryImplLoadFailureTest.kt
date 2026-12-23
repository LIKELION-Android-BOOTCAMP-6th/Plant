package com.a32b.plant.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.a32b.plant.data.model.BlockedUserDto
import com.a32b.plant.data.source.remote.block.BlockRemoteDataSource
import com.a32b.plant.domain.model.BlockedUser
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.getOrNull
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 차단 목록 구독이 실패할 때 (#873).
 * 실패 경로가 android.util.Log와 FirebaseFirestoreException.Code를 쓰는데 둘 다 JVM 단위 테스트에서 동작하지 않아 기기에서 확인한다.
 */
@RunWith(AndroidJUnit4::class)
class BlockRepositoryImplLoadFailureTest {

    // 앱 범위 스코프와 같은 구성. 실패가 스코프 밖으로 새면 테스트 프로세스가 죽는다
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val remote = FakeRemote()
    private val repository = BlockRepositoryImpl(remote, scope)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun failureBeforeFirstList_isEmitted_andSubscribingAgainStartsNewListener() = runBlocking {
        remote.behaviors += { throw denied() }
        remote.behaviors += { emit(listOf(BlockedUserDto(uid = "bad"))); awaitCancellation() }

        assertTrue(firstResult() is Result.Failure)
        assertEquals(listOf("bad"), firstResult().getOrNull()?.map { it.uid })
        assertEquals(2, remote.subscribeCount)
    }

    @Test
    fun screenStillHoldingFailure_doesNotBlockRetryFromAnotherScreen() = runBlocking {
        remote.behaviors += { throw denied() }
        remote.behaviors += { emit(emptyList()); awaitCancellation() }

        // 백스택에 남은 목록 화면: 실패를 받은 채 계속 구독 중
        val backStackScreen = launch { repository.observeBlockedUsers(UID).collect {} }
        assertTrue(firstResult() is Result.Failure)

        assertEquals(Result.Success(emptyList<BlockedUser>()), firstResult())
        backStackScreen.cancel()
    }

    @Test
    fun failureAfterList_keepsReceivedListWithoutFailure() = runBlocking {
        remote.behaviors += { emit(listOf(BlockedUserDto(uid = "bad"))); throw denied() }

        val results = mutableListOf<Result<List<BlockedUser>>>()
        withTimeoutOrNull(500) { repository.observeBlockedUsers(UID).collect { results += it } }

        assertEquals(listOf(listOf("bad")), results.map { result -> result.getOrNull()?.map { it.uid } })
    }

    private suspend fun firstResult() = withTimeout(5_000) { repository.observeBlockedUsers(UID).first() }

    private fun denied() = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)

    /** 구독할 때마다 [behaviors]를 앞에서부터 하나씩 쓴다 */
    private class FakeRemote : BlockRemoteDataSource {
        val behaviors = mutableListOf<suspend FlowCollector<List<BlockedUserDto>>.() -> Unit>()

        @Volatile
        var subscribeCount = 0

        override fun observeBlockedUsers(uid: String): Flow<List<BlockedUserDto>> = flow { behaviors[subscribeCount++](this) }

        override fun blockUser(uid: String, blockedUid: String, nickname: String, profileImg: String): Task<Void> = error("Unused")
        override fun unblockUser(uid: String, blockedUid: String): Task<Void> = error("Unused")
    }

    private companion object {
        const val UID = "uid-1"
    }
}
