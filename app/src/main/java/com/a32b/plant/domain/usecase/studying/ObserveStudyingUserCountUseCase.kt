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
 * - 실시간 구독이 아니라 [visibleUsers]가 올 때 다시 센다: 목록에 보이는 사람(uid)이 바뀌었거나, 마지막으로 센 뒤 [MIN_RECOUNT_GAP_MS]가 지났을 때.
 *   [visibleUsers]는 [ObserveStudyingUsersUseCase]가 다시 거르는 주기(1분)마다 오므로 대개 1분마다 다시 센다.
 *   첫 목록이나 사람이 바뀐 목록은 주기 신호와 어긋난 시각에 와서, 간격을 주기(1분)로 두면 바로 다음 주기 신호를 건너뛰어
 *   2분 가까이 다시 세지 않는다. 그래서 간격은 주기의 절반으로 둔다 — 다시 세는 사이는 길어도 1분 30초 미만, 같은 사람들이면 세기는 1분에 많아야 2번 (사람이 바뀌면 그때마다 센다)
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
                // 실패해도 같은 목록이면 다음 주기까지 다시 세지 않는다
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
        // 주기와 같게 두면 주기 신호가 마지막으로 센 시각보다 조금만 일찍 와도 건너뛰어 2분 가까이 그대로다
        const val MIN_RECOUNT_GAP_MS = ObserveStudyingUsersUseCase.REFILTER_INTERVAL_MS / 2
    }
}
