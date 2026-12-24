package com.a32b.plant.data.source.remote.studying

import com.a32b.plant.data.model.StudyingUserDto

/** 공부 중인 사람 구독 결과. [isFromCache]가 true면 서버에서 확인하지 못한 목록이다 (#1028) */
data class ObserveStudyingUsersResult(val users: List<StudyingUserDto>, val isFromCache: Boolean)
