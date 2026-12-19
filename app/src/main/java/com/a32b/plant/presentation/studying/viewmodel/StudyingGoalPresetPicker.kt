package com.a32b.plant.presentation.studying.viewmodel

import com.a32b.plant.domain.util.GoalPresetRule

/** 학습 목표 창 위에 뜨는 불러오기 창 (#895). [targetIndex]: 고른 목표로 바꿀 칸 */
data class StudyingGoalPresetPicker(
    val targetIndex: Int,
    val isLoading: Boolean = true,
    val presets: List<String> = emptyList(),
    val errorMessage: String? = null
)

/**
 * 작성 중인 목표에서 [index]번째 칸을 불러온 [preset]으로 바꾼 목록.
 * 다른 칸에 같은 목표가 있으면 null (앞뒤 공백만 다른 경우도 같은 목표로 본다)
 */
internal fun List<String>.withLoadedPreset(index: Int, preset: String): List<String>? {
    val logs = ifEmpty { listOf("") }
    val target = index.coerceIn(0, logs.lastIndex)
    val isInOtherSlot = logs.withIndex().any { (i, log) -> i != target && GoalPresetRule.normalize(log) == preset }
    return if (isInOtherSlot) null else logs.toMutableList().apply { this[target] = preset }
}
