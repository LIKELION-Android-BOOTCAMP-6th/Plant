package com.a32b.plant.data.firestore

import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.result.Result

/*
 * 서버가 거부한 쓰기의 결과 판정 공통 함수 (#872).
 *
 * FirebaseFirestoreException.Code는 내부에서 Android 클래스(SparseArray)를 써서 JVM 단위 테스트에서 만들 수 없다.
 * 그래서 예외 코드를 직접 보지 않고 "규칙 거부인가"(isRuleRejection 결과)를 받아 테스트할 수 있게 분리했다.
 * android.util.Log도 같은 이유로 여기서 부르지 않고 호출부가 남긴다.
 */

/**
 * 거부된 쓰기의 결과를 정한다. 규칙은 거부 사유를 알려주지 않으므로 [checkServer]로 서버 상태를 읽어 판단한다.
 * - 규칙 거부가 아닌 오류([isRuleRejection] = false)는 서버를 읽지 않고 실패
 * - [checkServer]가 실패하면(연결 끊김 등) 판단할 수 없으므로 실패. [onCheckFailed]는 이때 로그를 남기는 용도
 */
internal suspend fun <T> resolveRejectedWrite(
    error: Throwable,
    isRuleRejection: Boolean,
    toAppError: (Throwable) -> AppError,
    onCheckFailed: (Throwable) -> Unit = {},
    checkServer: suspend () -> Result<T>
): Result<T> {
    if (!isRuleRejection) return Result.Failure(toAppError(error))

    return safeRunCatching { checkServer() }.getOrElse { e ->
        onCheckFailed(e)
        Result.Failure(toAppError(e))
    }
}

/**
 * 거부된 뒤 읽은 서버 상태가 이미 반영된 상태([applied])면 성공
 * — 연타·재전송으로 먼저 도착한 같은 쓰기가 반영된 것이다. 아니면 [errorMessage]로 실패
 */
internal fun alreadyAppliedResult(applied: Boolean, errorMessage: String): Result<SaveResult> =
    if (applied) Result.Success(SaveResult.Saved)
    else Result.Failure(AppError.Custom(errorMessage))
