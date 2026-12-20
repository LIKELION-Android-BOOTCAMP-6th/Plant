package com.a32b.plant.presentation.community.viewmodel

import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.StudyLog

/**
 * 글쓰기 화면의 공부 기록 불러오기 시트 (#894). 화분 선택 → 기록 선택 두 단계
 * [pot]이 null이면 화분 선택 단계, 아니면 그 화분의 기록 선택 단계
 */
data class StudyLogPicker(
    val pot: Pot? = null,
    // null이면 받은 목록이 없음: 불러오는 중이거나 실패 (실패는 isPotsFailed, logs는 logsErrorMessage로 구분)
    val pots: List<Pot>? = null,
    val isPotsFailed: Boolean = false,
    val logs: List<StudyLog>? = null,
    val logsErrorMessage: String? = null,
    val selectedLogIds: Set<String> = emptySet()
) {
    val isAllSelected: Boolean
        get() = !logs.isNullOrEmpty() && logs.all { it.id in selectedLogIds }
}
