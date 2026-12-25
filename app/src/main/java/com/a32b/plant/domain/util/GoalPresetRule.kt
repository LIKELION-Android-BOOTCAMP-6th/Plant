package com.a32b.plant.domain.util

/**
 * 화분별 자주 쓰는 목표 기준 (#895).
 * firestore.rules의 isValidGoalPresets와 같은 값으로 맞춘다 (개수 maxGoalPresetCount, 길이 maxStudyGoalLength)
 */
object GoalPresetRule {
    const val MAX_COUNT = 20
    const val MAX_LENGTH = 100

    /** 목표 하나를 저장할 형태로 바꾼다: 앞뒤 공백 제거 (가운데 공백·줄바꿈은 그대로) */
    fun normalize(goal: String): String = goal.trim()

    /**
     * 목록을 저장할 형태로 바꾼다. 공백을 지운 뒤에 빈 칸·중복을 걸러 낸다
     * (순서가 반대면 "목표"와 "목표 "가 같은 글이 되어 규칙이 거부한다)
     */
    fun normalizeAll(goals: List<String>): List<String> =
        goals.map(::normalize).filter { it.isNotEmpty() }.distinct()
}
