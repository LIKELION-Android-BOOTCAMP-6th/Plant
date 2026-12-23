package com.a32b.plant.presentation.studying.session

import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.domain.model.StudyingSession

/** 진행 중인 세션의 학습 화면 */
fun StudyingSession.toStudyingRoute() = Routes.Studying(
    potId = potId,
    tagId = tagId,
    tagName = tag,
    title = title,
    level = level,
    potType = potType
)
