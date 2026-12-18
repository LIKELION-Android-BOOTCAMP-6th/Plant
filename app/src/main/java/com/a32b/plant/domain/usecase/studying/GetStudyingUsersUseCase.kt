package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.result.Result
import javax.inject.Inject

/**
 * 같은 분류로 공부 중인 사용자를 한 번 불러온다 — 공부 화면 "더 보기" 창 (#893)
 * 창이 열릴 때만 부르고 구독하지 않는다. 서버에서만 읽어 오프라인이면 실패한다
 * 유령을 빼고 학습 시간을 보정하는 기준은 [ObserveStudyingUsersUseCase.filterActive]와 같다 (불러온 시점 기준, 창이 열려 있는 동안 늘어나지 않음)
 */
class GetStudyingUsersUseCase(
    private val repository: StudyingRepository,
    private val currentTimeMs: () -> Long
) {
    @Inject
    constructor(repository: StudyingRepository) : this(repository, { System.currentTimeMillis() })

    suspend operator fun invoke(
        tag: String,
        limit: Int = ObserveStudyingUsersUseCase.MORE_DISPLAY_COUNT
    ): Result<List<StudyingUser>> =
        when (val result = repository.getStudyingUsers(tag, ObserveStudyingUsersUseCase.queryLimitFor(limit))) {
            is Result.Success -> Result.Success(ObserveStudyingUsersUseCase.filterActive(result.data, currentTimeMs(), limit))
            is Result.Failure -> result
        }
}
