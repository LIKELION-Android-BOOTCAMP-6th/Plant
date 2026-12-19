package com.a32b.plant.domain.model

import com.a32b.plant.domain.type.PotType

/**
PotInfo -> Pot으로 변경
 */
//화분 정보 모음
data class Pot(
    val id: String,
    val tagId: String,
    val tagName: String,
    val name: String,
    val potTotalStudyingTime: Long,
    val createdAt: Long?,
    val completedAt: Long?,
    val isCompleted: Boolean,
    val lastStudiedAt: Long?,
    val potLevel: Int,
    // 화분 종류 (#889). 옛 화분·앱이 모르는 종류는 기본 화분
    val potType: PotType,
    // 자주 쓰는 학습 목표 (#895). 기준은 GoalPresetRule
    val goalPresets: List<String>,
    ) {

    companion object {
        val EMPTY = Pot(
            id = "",
            tagId = "",
            tagName = "",
            name = "화분을 추가해주세요",
            potTotalStudyingTime = 0L,
            createdAt = null,
            completedAt = null,
            isCompleted = false,
            lastStudiedAt = null,
            potLevel = 0,
            potType = PotType.DEFAULT,
            goalPresets = emptyList()
        )
    }
}