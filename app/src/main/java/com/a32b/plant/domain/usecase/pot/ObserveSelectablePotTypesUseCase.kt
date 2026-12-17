package com.a32b.plant.domain.usecase.pot

import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.type.PotType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * 새 화분을 만들 때 고를 수 있는 종류 (#889): 기본 종류 + 산 종류(ownedPotTypes)
 * 순서는 PotType 순서(기본이 맨 앞). 앱이 모르는 종류는 그릴 수 없어 넣지 않는다.
 * 유저 정보가 아직 없으면 기본 종류만 준다
 */
class ObserveSelectablePotTypesUseCase @Inject constructor(
    private val userRepository: UserRepository
) {
    operator fun invoke(): Flow<List<PotType>> = userRepository.currentUser
        .map { user ->
            val owned = user?.ownedPotTypes.orEmpty()
            PotType.entries.filter { it == PotType.DEFAULT || it.id in owned }
        }
        .distinctUntilChanged()
}
