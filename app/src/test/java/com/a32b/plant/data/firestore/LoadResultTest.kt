package com.a32b.plant.data.firestore

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** [asLoadResult] 검증 (#873). 저장소의 화분·내 활동·학습 기록 구독이 함께 쓴다 */
class LoadResultTest {

    private val errors = mutableListOf<Throwable>()

    private fun toError(e: Throwable): AppError {
        errors += e
        return AppError.Permission()
    }

    @Test
    fun `첫 목록 전에 실패하면 실패를 한 번 보내고 끝난다`() = runTest {
        val results = flow<List<Int>> { throw IllegalStateException() }.asLoadResult(::toError).toList()

        assertEquals(listOf(Result.Failure(AppError.Permission())), results)
        assertEquals(1, errors.size)
    }

    @Test
    fun `목록을 받은 뒤 끊기면 오류를 기록하고 실패는 보내지 않는다`() = runTest {
        val results = flow {
            emit(listOf(1))
            throw IllegalStateException()
        }.asLoadResult(::toError).toList()

        assertEquals(listOf(Result.Success(listOf(1))), results)
        assertEquals(1, errors.size)
    }

    @Test
    fun `빈 목록은 실패가 아니다`() = runTest {
        val results = flow { emit(emptyList<Int>()) }.asLoadResult(::toError).toList()

        assertEquals(listOf(Result.Success(emptyList<Int>())), results)
        assertEquals(0, errors.size)
    }

    // 받았는지 여부가 구독마다 따로여야, 받은 적 있는 구독 뒤의 다시 시도도 실패를 보낸다
    @Test
    fun `같은 Flow를 다시 구독하면 처음부터 판단한다`() = runTest {
        var fails = false
        val source = flow {
            if (fails) throw IllegalStateException()
            emit(listOf(1))
        }.asLoadResult(::toError)

        assertEquals(Result.Success(listOf(1)), source.first())
        fails = true
        assertEquals(Result.Failure(AppError.Permission()), source.first())
    }
}
