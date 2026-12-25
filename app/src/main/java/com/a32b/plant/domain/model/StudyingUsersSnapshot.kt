package com.a32b.plant.domain.model

/**
 * 같은 분류로 공부 중인 사람 목록과, 그 목록을 서버에서 확인했는지 (#1028)
 *
 * @property isFromServer false면 기기에 저장된 값이거나 구독이 끊긴 뒤의 값이다.
 *   오프라인에서는 빈 목록이 올 수 있으므로, 이때는 목록이 비어 있어도 "아무도 없음"으로 보지 않는다
 */
data class StudyingUsersSnapshot(
    val users: List<StudyingUser>,
    val isFromServer: Boolean
)
