package com.a32b.plant.domain.usecase.pot

import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.util.GoalPresetRule
import javax.inject.Inject

class UpdatePotGoalPresetsUseCase @Inject constructor(
    private val potRepository: PotRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) {
    /**
     * 화분의 자주 쓰는 목표 목록을 [newPresets]로 바꾼다 (#895).
     * - 유저 없음: 세션 만료 처리 후 `AppError.UnknownUser` 실패 (호출부는 토스트를 띄우지 않는다)
     * - 앞뒤 공백·빈 칸·중복을 걸러 낸 목록([GoalPresetRule.normalizeAll])을 저장한다
     * - 걸러 낸 목록이 [currentPresets]와 같으면 저장하지 않고 [SaveResult.Saved]
     */
    suspend operator fun invoke(
        potId: String,
        currentPresets: List<String>,
        newPresets: List<String>
    ): Result<SaveResult> {
        val user = when (val result = ensureCurrentUserUseCase()) {
            is Result.Success -> result.data
            is Result.Failure -> return Result.Failure(result.error)
        }

        val presets = GoalPresetRule.normalizeAll(newPresets)
        if (presets == currentPresets) return Result.Success(SaveResult.Saved)

        return potRepository.updateGoalPresets(user.uid, potId, presets)
    }
}
