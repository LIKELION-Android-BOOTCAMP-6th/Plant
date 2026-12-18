package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.result.onSuccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * 같은 분류로 공부 중인 전체 인원 (#893, #841에서 옮김)
 *
 * - 서버 개수 세기(count)로 `updatedAt > 지금 − 유령 기준`인 문서를 센다. 유령 기준은 목록 거르기와 같은
 *   [ObserveStudyingUsersUseCase.STALE_THRESHOLD_MS]. 기준 시각은 기기 시각으로 계산하므로 기기 시계가 어긋난 만큼 목록 거르기와 똑같이 어긋난다
 * - 실시간 구독이 아니라 [visibleUsers]가 올 때 다시 센다: 목록에 보이는 사람(uid)이 바뀌었거나, 같은 사람들이면 마지막으로 센 뒤 [MIN_RECOUNT_GAP_MS]가 지났을 때.
 *   [visibleUsers]는 [ObserveStudyingUsersUseCase]의 1분 주기 신호와 구독 갱신 때 오므로, 같은 사람들이면 보통 1분마다 센다 (30초 안에 두 번 세지는 않는다)
 *   학습 시간·updatedAt만 바뀌는 갱신마다 세지는 않는다 (읽기 비용)
 * - 보내는 값은 max(센 값, 목록 인원). 방금 쓴 내 문서가 아직 서버에 없는 등 센 값이 목록보다 작을 수 있다
 * - 세기에 실패하면(오프라인 등) 마지막으로 성공한 값을 쓴다. 한 번도 성공하지 못했으면 null (화면은 인원 수만 숨긴다)
 * - 분류가 빈 값이면 세지 않고 null
 * - 세는 동안 온 목록은 마지막 것만 남긴다 (conflate). 세기가 늦어도 [visibleUsers]를 보내는 쪽을 막지 않는다
 */
class ObserveStudyingUserCountUseCase(
    private val repository: StudyingRepository,
    private val currentTimeMs: () -> Long
) {
    @Inject
    constructor(repository: StudyingRepository) : this(repository, { System.currentTimeMillis() })

    operator fun invoke(tag: String, visibleUsers: Flow<List<StudyingUser>>): Flow<Int?> = flow {
        var lastCount: Long? = null
        var lastCountedUids: Set<String>? = null
        var lastCountedAtMs = 0L

        visibleUsers.conflate().collect { users ->
            val nowMs = currentTimeMs()
            val uids = users.mapTo(HashSet()) { it.uid }
            val shouldCount = tag.isNotBlank() &&
                (uids != lastCountedUids || nowMs - lastCountedAtMs >= MIN_RECOUNT_GAP_MS)
            if (shouldCount) {
                // 실패해도 센 것으로 기록한다 — 같은 사람들이면 [MIN_RECOUNT_GAP_MS]가 지나기 전에는 다시 세지 않는다
                lastCountedUids = uids
                lastCountedAtMs = nowMs
                repository.countStudyingUsers(tag, nowMs - ObserveStudyingUsersUseCase.STALE_THRESHOLD_MS)
                    .onSuccess { lastCount = it }
            }
            emit(lastCount?.let { maxOf(it, users.size.toLong()).toInt() })
        }
    }

    companion object {
        // 같은 사람들이면 마지막으로 센 뒤 이만큼 지나야 다시 센다 — 목록을 다시 거르는 주기(1분)의 절반.
        // 주기와 같게 두면 센 뒤 1분이 조금 안 돼 온 주기 신호를 건너뛰어 2분 가까이 그대로다 (#893 실기기)
        const val MIN_RECOUNT_GAP_MS = ObserveStudyingUsersUseCase.REFILTER_INTERVAL_MS / 2
    }
}
