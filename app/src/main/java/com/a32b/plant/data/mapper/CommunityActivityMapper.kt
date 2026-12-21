package com.a32b.plant.data.mapper

import com.a32b.plant.core.extension.toLong
import com.a32b.plant.core.extension.toTimestamp
import com.a32b.plant.data.model.CommunityActivityDto
import com.a32b.plant.domain.model.CommunityActivity

fun CommunityActivityDto.toDomain() : CommunityActivity = CommunityActivity(
    id, uid, type, title, targetId, comment, commentId, createAt?.toLong()
)

// createAt이 null이면 서버 시각으로 저장된다 (CommunityActivityDto @ServerTimestamp, #625)
fun CommunityActivity.toDto() : CommunityActivityDto = CommunityActivityDto(
    id, uid, type, title, targetId, comment, commentId, createAt?.toTimestamp()

)
