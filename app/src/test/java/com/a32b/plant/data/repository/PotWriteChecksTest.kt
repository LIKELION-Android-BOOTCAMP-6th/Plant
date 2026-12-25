package com.a32b.plant.data.repository

import com.a32b.plant.data.firestore.alreadyAppliedResult
import com.a32b.plant.data.firestore.resolveRejectedWrite
import com.a32b.plant.data.model.PotDto
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 화분 삭제·완료·되돌리기·레벨업이 규칙에 거부된 뒤의 판정 (#872)
 *
 * [PotRepositoryImpl]은 FirebaseFirestore를 받아 JVM 단위 테스트에서 만들 수 없으므로,
 * 거부 뒤에 쓰는 함수들을 같은 순서로 이어 확인한다 (Repository가 맞는 함수를 부르는지는 확인하지 않는다)
 */
class PotWriteChecksTest {

    private val saved = Result.Success(SaveResult.Saved)
    private val failed = Result.Failure(AppError.Custom("실패 안내"))
    private val potNotFound = Result.Failure(AppError.Custom("존재하지 않거나 삭제된 화분이에요."))

    private suspend fun afterRejection(isApplied: () -> Boolean): Result<SaveResult> = resolveRejectedWrite(
        error = IllegalStateException("PERMISSION_DENIED"),
        isRuleRejection = true,
        toAppError = { PotRepositoryImpl.handleError(it, "실패 안내", isWrite = true) }
    ) { alreadyAppliedResult(isApplied(), "실패 안내") }

    @Test
    fun `삭제 - 서버에 화분이 없으면 성공, 남아 있으면 실패`() = runTest {
        assertEquals(saved, afterRejection { isPotDeleteApplied(null) })
        assertEquals(failed, afterRejection { isPotDeleteApplied(PotDto()) })
    }

    @Test
    fun `완료 - 서버에서 이미 완료됐으면 성공, 아니면 실패`() = runTest {
        assertEquals(saved, afterRejection { isPotCompleteApplied(PotDto(isCompleted = true)) })
        assertEquals(failed, afterRejection { isPotCompleteApplied(PotDto(isCompleted = false)) })
    }

    @Test
    fun `완료 되돌리기 - 서버에서 이미 미완료면 성공, 아니면 실패`() = runTest {
        assertEquals(saved, afterRejection { isPotRestoreApplied(PotDto(isCompleted = false)) })
        assertEquals(failed, afterRejection { isPotRestoreApplied(PotDto(isCompleted = true)) })
    }

    @Test
    fun `레벨업 - 서버 레벨이 목표 레벨이면 성공, 낮거나 높으면 실패`() = runTest {
        assertEquals(saved, afterRejection { isPotLevelUpApplied(PotDto(potLevel = 3), newLevel = 3) })
        assertEquals(failed, afterRejection { isPotLevelUpApplied(PotDto(potLevel = 2), newLevel = 3) })
        assertEquals(failed, afterRejection { isPotLevelUpApplied(PotDto(potLevel = 4), newLevel = 3) })
    }

    @Test
    fun `완료·되돌리기·레벨업 - 서버에 화분이 없으면 없는 화분이라고 안내한다`() = runTest {
        assertEquals(potNotFound, afterRejection { isPotCompleteApplied(null) })
        assertEquals(potNotFound, afterRejection { isPotRestoreApplied(null) })
        assertEquals(potNotFound, afterRejection { isPotLevelUpApplied(null, newLevel = 3) })
    }
}
