package com.a32b.plant.data.firestore

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 거부된 쓰기의 결과 판정 공통 흐름 (#872) — 학습 기록 저장·삭제와 화분 삭제·완료·되돌리기·레벨업이 함께 쓴다
 *
 * 예외가 규칙 거부인지 가리는 isRuleRejection은 여기서 확인하지 않는다.
 * FirebaseFirestoreException.Code를 JVM 단위 테스트에서 만들 수 없기 때문 (AppConfigRepositoryImplTest 주석 참고)
 */
class RejectedWritesTest {

    private val writeError = IllegalStateException("write")
    private val mapped = mutableListOf<Throwable>()
    private val checkFailures = mutableListOf<Throwable>()
    private var serverChecks = 0

    private suspend fun resolve(isRuleRejection: Boolean, checkServer: () -> Result<SaveResult>) =
        resolveRejectedWrite(
            error = writeError,
            isRuleRejection = isRuleRejection,
            toAppError = { e ->
                mapped += e
                AppError.Network()
            },
            onCheckFailed = { checkFailures += it }
        ) {
            serverChecks++
            checkServer()
        }

    @Test
    fun `규칙 거부가 아닌 오류는 서버 상태를 읽지 않고 쓰기 오류로 실패한다`() = runTest {
        val result = resolve(isRuleRejection = false) { Result.Success(SaveResult.Saved) }

        assertEquals(Result.Failure(AppError.Network()), result)
        assertSame(writeError, mapped.single())
        assertEquals(0, serverChecks)
        assertTrue(checkFailures.isEmpty())
    }

    @Test
    fun `규칙 거부 뒤 서버 상태를 읽지 못하면 읽기 오류로 실패한다`() = runTest {
        val readError = IllegalStateException("read")

        val result = resolve(isRuleRejection = true) { throw readError }

        assertEquals(Result.Failure(AppError.Network()), result)
        assertSame(readError, mapped.single())
        assertSame(readError, checkFailures.single())
    }

    @Test
    fun `규칙 거부 뒤 서버 상태를 읽으면 그 판정 결과를 그대로 돌려준다`() = runTest {
        for (checked in listOf(Result.Success(SaveResult.Saved), Result.Failure(AppError.Custom("판정")))) {
            assertEquals(checked, resolve(isRuleRejection = true) { checked })
        }
        assertEquals(2, serverChecks)
        assertTrue(mapped.isEmpty())
        assertTrue(checkFailures.isEmpty())
    }

    @Test
    fun `서버 상태를 읽다가 취소되면 실패로 바꾸지 않고 취소를 전달한다`() = runTest {
        try {
            resolve(isRuleRejection = true) { throw CancellationException("cancelled") }
            fail("취소가 전달되지 않음")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
        assertTrue(mapped.isEmpty())
        assertTrue(checkFailures.isEmpty())
    }

    @Test
    fun `이미 반영됐으면 성공, 아니면 안내 문구로 실패한다`() {
        assertEquals(Result.Success(SaveResult.Saved), alreadyAppliedResult(applied = true, errorMessage = "실패"))
        assertEquals(Result.Failure(AppError.Custom("실패")), alreadyAppliedResult(applied = false, errorMessage = "실패"))
    }
}
