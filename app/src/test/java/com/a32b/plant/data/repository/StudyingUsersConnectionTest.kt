package com.a32b.plant.data.repository

import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.StudyingUsersSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 공부 중 목록 구독이 끊겼을 때 마지막 목록의 서버 확인 표시를 내리는지 확인한다 (#1028) */
class StudyingUsersConnectionTest {

    private val error = IllegalStateException("끊김")
    private val snapshot = StudyingUsersSnapshot(
        users = listOf(StudyingUser("uid-1", "나", "0", "자격증", 0L, 0L)),
        isFromServer = true
    )

    /** 보낸 목록들과 내려온 오류 */
    private suspend fun collect(source: Flow<StudyingUsersSnapshot>): Pair<List<StudyingUsersSnapshot>, Throwable?> {
        var caught: Throwable? = null
        val emitted = source.markNotFromServerOnError().catch { caught = it }.toList()
        return emitted to caught
    }

    @Test
    fun `목록을 받은 뒤 끊기면 같은 목록을 서버 확인 안 됨으로 한 번 더 보내고 오류를 내려보낸다`() = runTest {
        val (emitted, caught) = collect(flow { emit(snapshot); throw error })

        assertEquals(listOf(snapshot, snapshot.copy(isFromServer = false)), emitted)
        assertSame(error, caught)
    }

    @Test
    fun `목록을 받기 전에 실패하면 아무 목록도 보내지 않고 오류를 내려보낸다`() = runTest {
        val (emitted, caught) = collect(flow { throw error })

        assertEquals(emptyList<StudyingUsersSnapshot>(), emitted)
        assertSame(error, caught)
    }
}
