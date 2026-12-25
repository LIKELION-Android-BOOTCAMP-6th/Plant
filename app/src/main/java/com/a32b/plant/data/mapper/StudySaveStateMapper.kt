package com.a32b.plant.data.mapper

import com.a32b.plant.data.model.StudySaveStateDto
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudySaveResult
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.StudySaveRejection

/** 사유를 찾지 못한 저장 거부 안내 — 백업은 남아 홈 복구 창에서 다시 저장할 수 있다 */
internal const val UNRESOLVED_REJECTION_MESSAGE =
    "저장하지 못했어요. 기기 시간이 빠르면 잠시 후 다시 저장해 주세요."

/**
 * 거부된 뒤 서버 상태로 사유 판단 — 순서는 firestore.rules 학습 기록 저장 검증의 확인 항목 기준
 * 다시 보내도 안 되는 거부로 확인된 경우만 [StudySaveResult.Rejected] (호출부가 백업 삭제)
 * 사유를 찾지 못하면 실패로 돌려 백업을 남긴다. 대표적인 경우는 기기 시계가 허용 오차(5분)보다 빨라
 * 종료 시각이 서버 시각보다 늦은 것인데, 이 거부는 시간이 지나면 같은 기록이 통과하므로 지우면 안 된다
 * [nowMillis]는 기기의 현재 시각 — 허용 기간(7일) 경계를 테스트할 수 있게 인자로 받는다 (#872)
 */
internal fun StudySaveStateDto.toSaveResult(log: StudyLog, nowMillis: Long): Result<StudySaveResult> {
    val reason = when {
        // 같은 세션이 먼저 저장됨 (대기열의 저장 + 재전송, 응답 유실 후 복구)
        logExists -> return Result.Success(StudySaveResult.AlreadySaved)
        !potExists -> StudySaveRejection.POT_NOT_FOUND
        potCompleted -> StudySaveRejection.POT_COMPLETED
        log.studyingTime <= 0L || log.studyingTime > StudyLog.MAX_STUDYING_TIME_MS ->
            StudySaveRejection.INVALID_TIME
        // 앱 사전 검사(FinishStudyingUseCase)는 통과했지만 규칙 검사 시점에 허용 기간을 넘긴 경계 (#633)
        StudyLog.isTooOldToSave(log.startedAt, nowMillis) -> StudySaveRejection.TOO_OLD
        (lastStudyEndedAt?.toDate()?.time ?: 0L) > log.startedAt -> StudySaveRejection.OVERLAPPED
        else -> return Result.Failure(AppError.Custom(UNRESOLVED_REJECTION_MESSAGE))
    }
    return Result.Success(StudySaveResult.Rejected(reason))
}
