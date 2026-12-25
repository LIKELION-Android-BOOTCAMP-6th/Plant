package com.a32b.plant.data.repository

import com.a32b.plant.data.datasource.StudyLogRemoteDataSource
import com.a32b.plant.data.model.StudyLogDto
import com.a32b.plant.data.datasource.GetPotLogsInPeriodResult
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.result.Result
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.firebase.Timestamp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 학습 기록 삭제를 보내는 조건과 보낸 뒤의 결과 (#872)
 * 거부 경로는 android.util.Log를 불러 JVM 단위 테스트에서 실행할 수 없으므로, 이미 반영됐는지 정하는 조건만 따로 확인한다
 * (거부된 뒤의 공통 흐름은 RejectedWritesTest)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StudyLogRepositoryImplDeleteTest {

    private val remote = FakeStudyLogRemoteDataSource()

    private suspend fun delete() = StudyLogRepositoryImpl(remote).deleteStudyLog("uid-1", "pot-1", "log-1")

    @Test
    fun `이미 지워진 기록이면 보내지 않고 성공한다`() = runTest {
        remote.storedLog = null

        assertEquals(Result.Success(SaveResult.Saved), delete())
        assertTrue(remote.deletedStudyingTimes.isEmpty())
    }

    @Test
    fun `저장된 기록의 학습 시간만큼 차감하도록 보낸다`() = runTest {
        remote.storedLog = StudyLogDto(studyingTime = 60_000L)
        remote.deleteWrite.setResult(null)

        assertEquals(Result.Success(SaveResult.Saved), delete())
        assertEquals(listOf(60_000L), remote.deletedStudyingTimes)
    }

    @Test
    fun `응답이 없으면(오프라인) 5초 뒤 Pending이고 다시 보내지 않는다`() = runTest {
        remote.storedLog = StudyLogDto(studyingTime = 60_000L)

        assertEquals(Result.Success(SaveResult.Pending), delete())
        assertEquals(5_000L, currentTime)
        assertEquals(1, remote.deletedStudyingTimes.size)
    }

    @Test
    fun `거부된 뒤 서버에 기록이 없으면 이미 반영된 것이고, 남아 있으면 아니다`() {
        assertTrue(StudyLogRepositoryImpl.isStudyLogDeleteApplied(existsOnServer = false))
        assertFalse(StudyLogRepositoryImpl.isStudyLogDeleteApplied(existsOnServer = true))
    }
}

/** 삭제에 쓰는 함수만 구현한 [StudyLogRemoteDataSource]. 테스트에서 쓰지 않는 함수는 호출되면 실패한다 */
private class FakeStudyLogRemoteDataSource : StudyLogRemoteDataSource {
    var storedLog: StudyLogDto? = null
    val deleteWrite = TaskCompletionSource<Void>()

    /** deleteStudyLog에 넘긴 차감할 학습 시간 (보낸 순서대로) */
    val deletedStudyingTimes = mutableListOf<Long>()

    override suspend fun getStudyLogPreferringCache(uid: String, potId: String, logId: String): StudyLogDto? = storedLog

    override fun deleteStudyLog(uid: String, potId: String, logId: String, studyingTime: Long): Task<Void> {
        deletedStudyingTimes += studyingTime
        return deleteWrite.task
    }

    override suspend fun existsStudyLogOnServer(uid: String, potId: String, logId: String): Boolean = error("Unused")
    override fun getStudyLogs(uid: String, potId: String): Flow<List<StudyLogDto>> = error("Unused")
    override suspend fun getPotLogs(uid: String, potId: String): List<StudyLogDto> = error("Unused")
    override suspend fun getSelectedStudyLog(uid: String, potId: String, logId: String): StudyLogDto? = error("Unused")
    override suspend fun getPotLogsInPeriod(
        uid: String,
        potId: String,
        startInclusive: Timestamp,
        endExclusive: Timestamp
    ): GetPotLogsInPeriodResult = error("Unused")
}
