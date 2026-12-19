package com.a32b.plant.data.repository

import com.a32b.plant.domain.type.PotType
import android.util.Log
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.data.firestore.WriteResult
import com.a32b.plant.data.firestore.awaitServerWrite
import com.a32b.plant.data.firestore.isRuleRejection
import com.a32b.plant.data.source.remote.pot.PotRemoteDataSource
import com.a32b.plant.data.mapper.toDomain
import com.a32b.plant.data.source.remote.pot.PotNotFoundException
import com.a32b.plant.data.source.local.SettingsLocalDataSource
import com.a32b.plant.di.qualifier.ApplicationScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotSortType
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

@Singleton
class PotRepositoryImpl @Inject constructor(
    private val potRemoteDataSource: PotRemoteDataSource,
    private val db: FirebaseFirestore,
    private val settingsLocalDataSource: SettingsLocalDataSource,
    @param:ApplicationScope private val scope: CoroutineScope
) : PotRepository {

    /** 정렬 기준 읽기·저장을 부른 순서대로 처리한다 — 연달아 고르면 마지막 값이 남고, 저장 중에 읽으면 저장 뒤 값을 읽는다 (#803) */
    private val sortTypeMutex = Mutex()

    override fun getPots(uid: String): Flow<List<Pot>> =
        potRemoteDataSource.getPots(uid)
            .map { dtoList -> dtoList.map { it.toDomain() } }
            // 로그아웃 등으로 인증 토큰이 무효화된 직후에도 리스너가 잠깐 살아있을 수 있다.
            // 이때 서버가 PERMISSION_DENIED를 반환하는데, 처리하지 않으면 앱 전체가 죽는다.
            .catch { e -> Log.e("PotRepository", "화분 목록 구독 실패: ${e.message}", e) }

    override suspend fun addPot(uid: String, tag: Tag, name: String, potType: PotType): Result<SaveResult> =
        safeRunCatching {
            // 이름 변경과 같은 방식 (#640): 오프라인이면 응답이 오지 않으므로 시간 초과(Pending)는 "전송 대기"로 처리한다.
            // 기기 캐시에는 이미 반영됐고 연결되면 전송되므로, 같은 쓰기를 다시 보내지 않는다.
            potRemoteDataSource.addPot(uid, tag, name, potType)
                .awaitServerWrite(WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                when (write) {
                    WriteResult.Confirmed -> Result.Success(SaveResult.Saved)
                    WriteResult.Pending -> Result.Success(SaveResult.Pending)
                    is WriteResult.Rejected -> {
                        Log.e("PotRepository", "화분 추가 거부", write.error)
                        Result.Failure(handleError(write.error, ADD_POT_ERROR_MESSAGE, isWrite = true))
                    }
                }
            },
            onFailure = { e ->
                Log.e("PotRepository", "화분 추가 실패", e)
                Result.Failure(handleError(e, ADD_POT_ERROR_MESSAGE, isWrite = true))
            }
        )

    //특정 화분 정보 조회
    override suspend fun getUserPotById(uid: String, potId: String): Pot? {
        val document = db.collection("users").document(uid)
            .collection("pots").document(potId)
            .get().await()
        return document?.toObject(com.a32b.plant.data.model.PotDto::class.java)?.toDomain()
    }

    override suspend fun updatePotName(uid: String, potId: String, newName: String): Result<SaveResult> =
        safeRunCatching {
            // 쓰기를 시작하고(대기열 등록) 서버 반영을 제한 시간만큼만 기다린다.
            // 오프라인이면 응답이 오지 않으므로 시간 초과(Pending)는 실패가 아니라 "전송 대기"로 처리한다.
            // 기기 캐시에는 이미 반영됐고 연결되면 전송되므로, 같은 쓰기를 다시 보내지 않는다.
            potRemoteDataSource.updatePotName(uid, potId, newName)
                .awaitServerWrite(WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                when (write) {
                    WriteResult.Confirmed -> Result.Success(SaveResult.Saved)
                    WriteResult.Pending -> Result.Success(SaveResult.Pending)
                    is WriteResult.Rejected -> {
                        Log.e("PotRepository", "화분 이름 변경 거부", write.error)
                        Result.Failure(handleError(write.error, RENAME_ERROR_MESSAGE, isWrite = true))
                    }
                }
            },
            onFailure = { e ->
                Log.e("PotRepository", "화분 이름 변경 실패", e)
                Result.Failure(handleError(e, RENAME_ERROR_MESSAGE, isWrite = true))
            }
        )

    // 이름 변경과 같은 방식: 시간 초과(Pending)는 실패가 아니라 "전송 대기"이고, 같은 쓰기를 다시 보내지 않는다
    override suspend fun updateGoalPresets(uid: String, potId: String, goalPresets: List<String>): Result<SaveResult> =
        safeRunCatching {
            potRemoteDataSource.updateGoalPresets(uid, potId, goalPresets)
                .awaitServerWrite(WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                when (write) {
                    WriteResult.Confirmed -> Result.Success(SaveResult.Saved)
                    WriteResult.Pending -> Result.Success(SaveResult.Pending)
                    is WriteResult.Rejected -> {
                        Log.e("PotRepository", "자주 쓰는 목표 저장 거부", write.error)
                        Result.Failure(handleError(write.error, GOAL_PRESETS_ERROR_MESSAGE, isWrite = true))
                    }
                }
            },
            onFailure = { e ->
                Log.e("PotRepository", "자주 쓰는 목표 저장 실패", e)
                Result.Failure(handleError(e, GOAL_PRESETS_ERROR_MESSAGE, isWrite = true))
            }
        )

    override suspend fun deleteEntirePot(uid: String, potId: String): Result<SaveResult> =
        safeRunCatching {
            // 차감량은 화면 값이 아니라 저장된 화분 값으로 정한다 (규칙이 저장된 값과 같은지 확인)
            val pot = potRemoteDataSource.getPotPreferringCache(uid, potId)
                // 이미 지워진 화분 (연타, 다른 기기에서 삭제) → 보낼 것이 없다
                ?: return@safeRunCatching WriteResult.Confirmed
            potRemoteDataSource.deletePot(uid, potId, pot.potTotalStudyingTime, pot.isCompleted)
                .awaitServerWrite(WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                write.toSaveResult("화분 삭제", DELETE_POT_ERROR_MESSAGE) {
                    // 거부됐지만 서버에 화분이 없으면 먼저 도착한 같은 삭제가 반영된 것
                    potRemoteDataSource.getPotOnServer(uid, potId) == null
                }
            },
            onFailure = { e ->
                Log.e("PotRepository", "화분 삭제 실패", e)
                Result.Failure(handleError(e, DELETE_POT_ERROR_MESSAGE, isWrite = true))
            }
        )

    override suspend fun completeStudyPlan(uid: String, potId: String): Result<SaveResult> =
        safeRunCatching {
            val pot = potRemoteDataSource.getPotPreferringCache(uid, potId) ?: throw PotNotFoundException()
            // 이미 완료된 화분은 보내지 않는다 (연타, 다른 기기에서 완료) — 보내더라도 규칙이 거부해 완료 수는 1번만 오른다
            if (pot.isCompleted) return@safeRunCatching WriteResult.Confirmed
            potRemoteDataSource.completePot(uid, potId).awaitServerWrite(WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                write.toSaveResult("화분 완료", COMPLETE_ERROR_MESSAGE) {
                    // 거부됐지만 서버에서 이미 완료 상태면 먼저 도착한 같은 완료가 반영된 것
                    val serverPot = potRemoteDataSource.getPotOnServer(uid, potId) ?: throw PotNotFoundException()
                    serverPot.isCompleted
                }
            },
            onFailure = { e ->
                Log.e("PotRepository", "화분 완료 실패", e)
                Result.Failure(handleError(e, COMPLETE_ERROR_MESSAGE, isWrite = true))
            }
        )

    override suspend fun restoreCompletedPot(uid: String, potId: String): Result<SaveResult> =
        safeRunCatching {
            val pot = potRemoteDataSource.getPotPreferringCache(uid, potId) ?: throw PotNotFoundException()
            // 이미 완료가 아닌 화분은 보내지 않는다 (연타, 다른 기기에서 되돌림) — 보내더라도 규칙이 거부해 완료 수는 1번만 줄어든다
            if (!pot.isCompleted) return@safeRunCatching WriteResult.Confirmed
            potRemoteDataSource.restorePot(uid, potId).awaitServerWrite(WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                write.toSaveResult("화분 완료 되돌리기", RESTORE_ERROR_MESSAGE) {
                    // 거부됐지만 서버에서 이미 미완료 상태면 먼저 도착한 같은 되돌리기가 반영된 것
                    val serverPot = potRemoteDataSource.getPotOnServer(uid, potId) ?: throw PotNotFoundException()
                    !serverPot.isCompleted
                }
            },
            onFailure = { e ->
                Log.e("PotRepository", "화분 완료 되돌리기 실패", e)
                Result.Failure(handleError(e, RESTORE_ERROR_MESSAGE, isWrite = true))
            }
        )

    /**
     * 서버 반영 결과를 [SaveResult]로 바꾼다 (#455).
     * - 제한 시간 안에 응답이 없으면 [SaveResult.Pending] (실패 아님, 다시 보내지 않음)
     * - 규칙 거부면 규칙은 사유를 알려주지 않으므로 [isAlreadyApplied]로 서버 상태를 확인한다.
     *   이미 반영된 상태면 연타·재전송으로 먼저 도착한 같은 쓰기가 있었던 것이므로 성공으로 본다
     * - 서버 상태를 읽지 못하면(연결 끊김 등) 판단할 수 없으므로 실패
     */
    private suspend fun WriteResult.toSaveResult(
        action: String,
        errorMessage: String,
        isAlreadyApplied: suspend () -> Boolean
    ): Result<SaveResult> = when (this) {
        WriteResult.Confirmed -> Result.Success(SaveResult.Saved)
        WriteResult.Pending -> Result.Success(SaveResult.Pending)
        is WriteResult.Rejected -> {
            Log.e("PotRepository", "$action 거부", error)
            if (!error.isRuleRejection()) {
                Result.Failure(handleError(error, errorMessage, isWrite = true))
            } else {
                safeRunCatching { isAlreadyApplied() }.fold(
                    onSuccess = { applied ->
                        if (applied) Result.Success(SaveResult.Saved)
                        else Result.Failure(AppError.Custom(errorMessage))
                    },
                    onFailure = { e ->
                        Log.e("PotRepository", "$action 거부 후 서버 상태 확인 실패", e)
                        Result.Failure(handleError(e, errorMessage, isWrite = true))
                    }
                )
            }
        }
    }

    override suspend fun getTodayStudyLogs(uid: String, potId: String, startOfToday: Date): Result<List<StudyLog>> {
        return safeRunCatching {
            val dtoList = potRemoteDataSource.getTodayStudyLogs(uid, potId, startOfToday)
            dtoList.map { it.toDomain() }
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { throwable ->
                Log.e("PotRepository", "오늘 학습 로그 조회 실패: ${throwable.message}", throwable)
                Result.Failure(handleError(throwable, "오늘 학습 시간 조회 중 오류가 발생했어요."))
            }
        )
    }

    private fun handleError(e: Throwable, defaultMessage: String, isWrite: Boolean = false): AppError = when (e) {
        is AppError -> e

        is PotNotFoundException -> AppError.Custom(POT_NOT_FOUND_MESSAGE)

        is FirebaseFirestoreException -> when (e.code) {
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> AppError.Network()

            FirebaseFirestoreException.Code.PERMISSION_DENIED -> AppError.Permission()

            // 없는 문서를 update하면 NOT_FOUND (예: 다른 기기에서 화분을 삭제한 뒤 이름 변경) (#563)
            FirebaseFirestoreException.Code.NOT_FOUND -> AppError.Custom(POT_NOT_FOUND_MESSAGE)

            else -> if (isWrite) AppError.Upload() else AppError.Custom(defaultMessage)
        }
        is IllegalArgumentException -> AppError.Unknown()
        else -> if (isWrite) AppError.Upload() else AppError.Custom(defaultMessage)
    }

    override suspend fun getPotPreferringCache(uid: String, potId: String): Result<Pot?> =
        safeRunCatching {
            potRemoteDataSource.getPotPreferringCache(uid, potId)?.toDomain()
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { e ->
                Log.e("PotRepository", "화분 조회 실패", e)
                Result.Failure(handleError(e, POT_LOAD_ERROR_MESSAGE))
            }
        )

    override suspend fun levelUpPot(
        uid: String,
        potId: String,
        currentLevel: Int,
        items: Map<ItemType, Int>
    ): Result<SaveResult> {
        val newLevel = currentLevel + 1
        return safeRunCatching {
            potRemoteDataSource.levelUpPot(uid, potId, newLevel, items).awaitServerWrite(WRITE_TIMEOUT)
        }.fold(
            onSuccess = { write ->
                write.toSaveResult("화분 레벨업", LEVEL_UP_ERROR_MESSAGE) {
                    // 거부됐지만 서버 레벨이 목표 레벨이면 먼저 도착한 같은 레벨업이 반영된 것 (연타·재전송)
                    val serverPot = potRemoteDataSource.getPotOnServer(uid, potId) ?: throw PotNotFoundException()
                    serverPot.potLevel == newLevel
                }
            },
            onFailure = { e ->
                Log.e("PotRepository", "화분 레벨업 실패", e)
                Result.Failure(handleError(e, LEVEL_UP_ERROR_MESSAGE, isWrite = true))
            }
        )
    }

    override suspend fun readSortType(): Result<PotSortType> = safeRunCatching {
        sortTypeMutex.withLock { settingsLocalDataSource.readPotSortType() }
    }.fold(
        onSuccess = { name -> Result.Success(PotSortType.fromName(name)) },
        onFailure = { e ->
            Log.e("PotRepository", "정렬 기준 읽기 실패", e)
            Result.Failure(AppError.Local("불러오기 실패"))
        }
    )

    // 고르자마자 다른 탭으로 가면 ViewModel 스코프가 취소되므로, 앱 스코프에서 써서 저장이 끊기지 않게 한다.
    // 실패 로그도 앱 스코프 안에서 남긴다 — 호출한 쪽이 먼저 취소되면 결과를 받을 곳이 없다.
    // UNDISPATCHED: 호출한 순서대로 잠금 대기열에 들어가게 (IO 스레드로 넘어가며 순서가 뒤바뀌지 않게)
    override suspend fun saveSortType(sortType: PotSortType): Result<Unit> =
        scope.async(start = CoroutineStart.UNDISPATCHED) {
            safeRunCatching {
                sortTypeMutex.withLock { settingsLocalDataSource.savePotSortType(sortType.name) }
            }.fold(
                onSuccess = { Result.Success(Unit) },
                onFailure = { e ->
                    Log.e("PotRepository", "정렬 기준 저장 실패", e)
                    Result.Failure(AppError.Local())
                }
            )
        }.await()

    companion object {
        /** 화분 생성·이름 변경·자주 쓰는 목표 저장·완료·되돌리기·삭제·레벨업 제한 시간 — 학습 기록 저장(StudyingRepositoryImpl.SAVE_TIMEOUT)과 같은 5초 */
        private val WRITE_TIMEOUT = 5.seconds
        private const val ADD_POT_ERROR_MESSAGE = "화분 추가에 실패했어요."
        private const val RENAME_ERROR_MESSAGE = "화분 이름 변경에 실패했어요."
        private const val GOAL_PRESETS_ERROR_MESSAGE = "자주 쓰는 목표 저장에 실패했어요."
        private const val COMPLETE_ERROR_MESSAGE = "학습 완료에 실패했어요. 다시 시도해주세요."
        private const val RESTORE_ERROR_MESSAGE = "다시 키우기에 실패했어요. 다시 시도해주세요."
        private const val DELETE_POT_ERROR_MESSAGE = "화분 삭제에 실패했어요. 다시 시도해주세요."
        private const val POT_NOT_FOUND_MESSAGE = "존재하지 않거나 삭제된 화분이에요."
        private const val POT_LOAD_ERROR_MESSAGE = "화분 정보를 불러오지 못했어요."
        // 규칙은 거부 사유를 알려주지 않는다 — 예: 다른 기기에서 아이템을 먼저 써서 서버 기준으로 부족해진 경우
        private const val LEVEL_UP_ERROR_MESSAGE = "레벨업에 실패했어요. 아이템과 학습 시간을 확인해주세요."
    }
}
