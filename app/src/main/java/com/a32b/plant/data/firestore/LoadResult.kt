package com.a32b.plant.data.firestore

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.result.Result
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * 실시간 목록 구독의 실패를 화면까지 전달한다 (#873). 예외는 여기서 흡수하므로 앱이 죽지 않는다.
 *
 * - 목록을 한 번도 받지 못하고 실패하면 [Result.Failure]를 한 번 보내고 끝낸다 → 화면이 "비어 있음"과 "불러오기 실패"를 구분한다
 * - 목록을 받은 뒤 끊기면(로그아웃 직후 PERMISSION_DENIED 등) 아무것도 보내지 않고 끝낸다 → 화면은 받은 목록을 유지한다
 *
 * @param toError 오류를 [AppError]로 바꾼다. 두 경우 모두 불리므로 로그도 여기서 남긴다
 */
fun <T> Flow<T>.asLoadResult(toError: (Throwable) -> AppError): Flow<Result<T>> {
    val source = this
    return flow {
        var received = false
        emitAll(
            source
                .map<T, Result<T>> {
                    received = true
                    Result.Success(it)
                }
                .catch { e ->
                    val error = toError(e)
                    if (!received) emit(Result.Failure(error))
                }
        )
    }
}
