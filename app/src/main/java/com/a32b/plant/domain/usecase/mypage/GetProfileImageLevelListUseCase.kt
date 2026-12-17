package com.a32b.plant.domain.usecase.mypage

import com.a32b.plant.domain.model.PotImage
import com.a32b.plant.domain.model.PotLevelConditions
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.map
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import javax.inject.Inject

/**
 * 프로필 이미지 후보: 해금한 화분 그림 (#602, #889)
 * - 기본 화분: 0..unlockedProfileLevel
 * - 산 종류마다: 0..unlockedProfileLevels[id] (해금 기록이 없으면 0만)
 * 순서는 PotType 순서(기본이 맨 앞), 같은 종류 안에서는 레벨 순이다.
 * 앱이 모르는 종류(앱보다 새 종류)는 그릴 수 없어 넣지 않는다
 */
class GetProfileImageLevelListUseCase @Inject constructor(
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) {
    operator fun invoke(): Result<List<PotImage>> = ensureCurrentUserUseCase().map { user ->
        PotType.entries.flatMap { type ->
            val unlockedLevel = when {
                type == PotType.DEFAULT -> user.unlockedProfileLevel
                type.id in user.ownedPotTypes -> user.unlockedProfileLevels[type.id] ?: 0
                else -> return@flatMap emptyList()
            }
            (0..unlockedLevel.coerceIn(0, PotLevelConditions.MAX_LEVEL)).map { PotImage(type, it) }
        }
    }
}
