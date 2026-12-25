package com.a32b.plant.fake

import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotSortType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.Date

/** [FakePotRepository.levelUpPot] 호출 기록 */
data class LevelUpRequest(val uid: String, val potId: String, val currentLevel: Int, val items: Map<ItemType, Int>)

/** 테스트 공용 [PotRepository]. 테스트에서 쓰지 않는 함수는 호출되면 실패한다. */
class FakePotRepository(
    var cachedPot: Pot? = null,
    var levelUpResult: Result<SaveResult> = Result.Success(SaveResult.Saved),
    var updatePotNameResult: Result<SaveResult> = Result.Success(SaveResult.Saved),
    /** getPots가 돌려줄 목록 Flow — 넣지 않으면 호출 시 실패. 목록 없이 끝나는 Flow면 실패(Failure)를 보내지 않고 끝난다 */
    var pots: Flow<List<Pot>>? = null,
    /** getTodayStudyLogs 결과 — 넣지 않으면 호출 시 실패 */
    var todayStudyLogsResult: Result<List<StudyLog>>? = null,
    /** addPot 결과 — 넣지 않으면 호출 시 실패 */
    var addPotResult: Result<SaveResult>? = null
) : PotRepository {
    /** addPot 호출 기록 (uid, tag, name) */
    val addedPots = mutableListOf<Triple<String, Tag, String>>()
    /** addPot에 넘긴 화분 종류 (#889), addedPots와 같은 순서 */
    val addedPotTypes = mutableListOf<PotType>()

    /** 넣으면 addPot이 게이트가 완료될 때까지 끝나지 않는다 (저장 대기 재현) */
    var addPotGate: CompletableDeferred<Unit>? = null

    val levelUps = mutableListOf<LevelUpRequest>()

    /** 넣으면 levelUpPot이 게이트가 완료될 때까지 끝나지 않는다 (처리 중 상태 확인용) */
    var levelUpGate: CompletableDeferred<Unit>? = null

    /** 넣으면 levelUpPot이 결과를 돌려주기 전에 호출된다 (쓰기가 기기 캐시에 먼저 반영되는 상황 흉내용) */
    var onLevelUp: (() -> Unit)? = null

    /** updatePotName 호출 기록 (uid, potId, newName) */
    val updates = mutableListOf<Triple<String, String, String>>()

    override suspend fun getPotPreferringCache(uid: String, potId: String): Result<Pot?> = Result.Success(cachedPot)

    override suspend fun levelUpPot(
        uid: String,
        potId: String,
        currentLevel: Int,
        items: Map<ItemType, Int>
    ): Result<SaveResult> {
        levelUps += LevelUpRequest(uid, potId, currentLevel, items)
        onLevelUp?.invoke()
        levelUpGate?.await()
        return levelUpResult
    }

    override suspend fun updatePotName(uid: String, potId: String, newName: String): Result<SaveResult> {
        updates += Triple(uid, potId, newName)
        return updatePotNameResult
    }

    /** updateGoalPresets 결과 (#895) */
    var updateGoalPresetsResult: Result<SaveResult> = Result.Success(SaveResult.Saved)

    /** 넣으면 updateGoalPresets가 게이트가 완료될 때까지 끝나지 않는다 (저장 중 상태 확인용) */
    var updateGoalPresetsGate: CompletableDeferred<Unit>? = null

    /** updateGoalPresets 호출 기록 (uid, potId, goalPresets) */
    val goalPresetsUpdates = mutableListOf<Triple<String, String, List<String>>>()

    override suspend fun updateGoalPresets(uid: String, potId: String, goalPresets: List<String>): Result<SaveResult> {
        goalPresetsUpdates += Triple(uid, potId, goalPresets)
        updateGoalPresetsGate?.await()
        return updateGoalPresetsResult
    }

    /** 넣으면 getPots가 목록을 보내지 않고 이 실패를 한 번 보낸 뒤 끝난다 (첫 목록 전 구독 실패 재현, #873) */
    var potsFailure: Result.Failure? = null

    /** getPots 호출 횟수 */
    var getPotsCalls = 0

    override fun getPots(uid: String): Flow<Result<List<Pot>>> {
        getPotsCalls++
        potsFailure?.let { return flowOf(it) }
        return (pots ?: error("Unused")).map { Result.Success(it) }
    }
    override suspend fun addPot(uid: String, tag: Tag, name: String, potType: PotType): Result<SaveResult> {
        val result = addPotResult ?: error("Unused")
        addedPots += Triple(uid, tag, name)
        addedPotTypes += potType
        addPotGate?.await()
        return result
    }
    /** getUserPotById 결과 — 넣지 않으면 호출 시 실패 */
    var userPotResult: Result<Pot?>? = null

    override suspend fun getUserPotById(uid: String, potId: String): Pot? =
        (userPotResult ?: error("Unused")).getOrNull()


    /** deleteEntirePot·completeStudyPlan 결과 — 넣지 않으면 호출 시 실패 */
    var deleteEntirePotResult: Result<SaveResult>? = null
    var completeStudyPlanResult: Result<SaveResult>? = null

    /** deleteEntirePot·completeStudyPlan 호출 기록 (uid, potId) */
    val deletedPots = mutableListOf<Pair<String, String>>()
    val completedPots = mutableListOf<Pair<String, String>>()

    override suspend fun deleteEntirePot(uid: String, potId: String): Result<SaveResult> {
        val result = deleteEntirePotResult ?: error("Unused")
        deletedPots += uid to potId
        return result
    }

    override suspend fun completeStudyPlan(uid: String, potId: String): Result<SaveResult> {
        val result = completeStudyPlanResult ?: error("Unused")
        completedPots += uid to potId
        return result
    }

    override suspend fun restoreCompletedPot(uid: String, potId: String): Result<SaveResult> = error("Unused")
    override suspend fun getTodayStudyLogs(uid: String, potId: String, startOfToday: Date): Result<List<StudyLog>> =
        todayStudyLogsResult ?: error("Unused")

    /** readSortType 결과 — 넣지 않으면 호출 시 실패 */
    var readSortTypeResult: Result<PotSortType>? = null

    /** 넣으면 readSortType이 게이트가 완료될 때까지 끝나지 않는다 (저장된 정렬 읽기 전 상태 확인용) */
    var readSortTypeGate: CompletableDeferred<Unit>? = null

    var saveSortTypeResult: Result<Unit> = Result.Success(Unit)

    /** saveSortType 호출 기록 */
    val savedSortTypes = mutableListOf<PotSortType>()

    override suspend fun readSortType(): Result<PotSortType> {
        val result = readSortTypeResult ?: error("Unused")
        readSortTypeGate?.await()
        return result
    }

    override suspend fun saveSortType(sortType: PotSortType): Result<Unit> {
        savedSortTypes += sortType
        return saveSortTypeResult
    }
}
