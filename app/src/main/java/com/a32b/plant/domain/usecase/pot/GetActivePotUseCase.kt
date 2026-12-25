package com.a32b.plant.domain.usecase.pot

import com.a32b.plant.domain.model.Pot
import javax.inject.Inject

class GetActivePotUseCase @Inject constructor() {
    /**
     * 공부 중 화분 목록에서 대표 화분 선택
     * 목록에서 선택한 화분을 찾고, 없으면 첫 화분, 목록이 비면 Pot.EMPTY.
     */
    operator fun invoke(studyingPots: List<Pot>, selectedPotId: String): Pot =
        studyingPots.find { it.id == selectedPotId }
            ?: studyingPots.firstOrNull()
            ?: Pot.EMPTY
}
