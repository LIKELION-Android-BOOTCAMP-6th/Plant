package com.a32b.plant.domain.type

import com.a32b.plant.domain.model.StudyLog

/**
 * 보안 규칙이 학습 기록 저장을 거부한 사유 (#453) — 모두 다시 보내도 저장되지 않는 거부라 백업을 지운다
 * 규칙은 사유를 알려주지 않으므로, 거부된 뒤 서버 상태(화분·유저·기록)를 조회해 앱이 판단한다
 * 사유를 찾지 못한 거부(기기 시계가 빠름 등)는 시간이 지나면 통과할 수 있어 여기에 두지 않고 실패로 처리한다
 */
enum class StudySaveRejection(val message: String) {
    /** 이전 세션의 종료 시각(users.lastStudyEndedAt)보다 먼저 시작한 세션 */
    OVERLAPPED("이전 학습 기록과 시간이 겹쳐 저장할 수 없어요."),

    /** 화분이 없음 (삭제됨) */
    POT_NOT_FOUND("화분이 삭제되어 학습 기록을 저장할 수 없어요."),

    /** 이미 완료된 화분 */
    POT_COMPLETED("이미 완료된 화분이라 학습 기록을 저장할 수 없어요."),

    /**
     * 학습 시간이 0 이하이거나 24시간 초과
     * 24시간 초과는 앱이 24시간으로 맞춰 보내므로(FinishStudyingUseCase, #623) 서버 거부 사유 판단에서만 남아 있다
     */
    INVALID_TIME("학습 시간이 올바르지 않아 저장할 수 없어요."),

    /** 학습을 시작한 지 오프라인 동기화 허용 기간(StudyLog.MAX_OFFLINE_SYNC_DAYS)이 지남 (#633) */
    TOO_OLD("학습을 시작한 지 ${StudyLog.MAX_OFFLINE_SYNC_DAYS}일이 지나 기록을 저장할 수 없어요.")
}
