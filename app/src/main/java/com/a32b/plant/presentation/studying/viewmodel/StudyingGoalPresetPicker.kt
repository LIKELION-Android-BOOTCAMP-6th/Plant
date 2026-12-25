package com.a32b.plant.presentation.studying.viewmodel

/** 학습 목표 창 위에 뜨는 불러오기 창 (#895). [targetIndex]: 고른 목표로 바꿀 칸 */
data class StudyingGoalPresetPicker(
    val targetIndex: Int,
    val isLoading: Boolean = true,
    val presets: List<String> = emptyList(),
    val errorMessage: String? = null
)

/** 작성 중인 목표에서 [index]번째 칸을 불러온 [preset]으로 바꾼 목록 */
internal fun List<String>.withLoadedPreset(index: Int, preset: String): List<String> {
    val logs = ifEmpty { listOf("") }
    return logs.toMutableList().apply { this[index.coerceIn(0, logs.lastIndex)] = preset }
}
