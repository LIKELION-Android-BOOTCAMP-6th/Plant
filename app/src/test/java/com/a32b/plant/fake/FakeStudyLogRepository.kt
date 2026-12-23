package com.a32b.plant.fake

import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.repository.StudyLogRepository
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/**
 * 테스트 공용 [StudyLogRepository]. 화분 id별 기록을 [logsByPot]에 넣는다 (없는 화분은 빈 목록).
 * [logsFailure]를 넣으면 기록 목록 구독이 실패를 보낸다. [getPotLogs]는 호출되면 실패한다.
 */
class FakeStudyLogRepository(
    val logsByPot: Map<String, MutableStateFlow<Result<List<StudyLog>>>> = emptyMap(),
    var logsFailure: Result.Failure? = null
) : StudyLogRepository {

    override fun getStudyLogs(uid: String, potId: String): Flow<Result<List<StudyLog>>> =
        logsFailure?.let { flowOf(it) } ?: logsByPot[potId] ?: flowOf(Result.Success(emptyList()))

    override suspend fun getSelectedStudyLog(uid: String, potId: String, logId: String): Result<StudyLog?> {
        val logs = logsByPot[potId]?.value as? Result.Success ?: return Result.Success(null)
        return Result.Success(logs.data.find { it.id == logId })
    }

    override suspend fun getPotLogs(uid: String, potId: String): Result<List<StudyLog>> = error("Unused")

    /** deleteStudyLog 결과 — 넣지 않으면 호출 시 실패 */
    var deleteStudyLogResult: Result<SaveResult>? = null

    /** deleteStudyLog 호출 기록 (uid, potId, logId) */
    val deletedLogs = mutableListOf<Triple<String, String, String>>()

    override suspend fun deleteStudyLog(uid: String, potId: String, logId: String): Result<SaveResult> {
        val result = deleteStudyLogResult ?: error("Unused")
        deletedLogs += Triple(uid, potId, logId)
        return result
    }
}
