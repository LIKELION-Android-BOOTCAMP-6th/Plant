package com.a32b.plant.data.mapper

import com.a32b.plant.core.extension.toLong
import com.a32b.plant.core.extension.toTimestamp
import com.a32b.plant.data.model.PotDto
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.type.PotType

fun PotDto.toDomain(): Pot = Pot(
    id = id,
    tagId = tagId,
    tagName = tagName,
    name = name,
    potTotalStudyingTime = potTotalStudyingTime,
    createdAt = createdAt.toLong(),
    completedAt = completedAt.toLong(),
    isCompleted = isCompleted,
    lastStudiedAt = lastStudiedAt.toLong(),
    potLevel = potLevel,
    potType = PotType.fromId(potType),
    goalPresets = goalPresets
)

fun Pot.toDto(): PotDto = PotDto(
    id = id,
    tagId = tagId,
    tagName = tagName,
    name = name,
    potTotalStudyingTime = potTotalStudyingTime,
    createdAt = createdAt.toTimestamp(),
    completedAt = if(isCompleted) completedAt.toTimestamp() else null,
    isCompleted = isCompleted,
    lastStudiedAt = lastStudiedAt.toTimestamp(),
    potLevel = potLevel,
    potType = potType.id,
    goalPresets = goalPresets
)