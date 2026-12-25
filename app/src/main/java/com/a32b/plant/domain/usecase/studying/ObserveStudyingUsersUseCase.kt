package com.a32b.plant.domain.usecase.studying

import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.domain.model.StudyingUsersSnapshot
import com.a32b.plant.domain.repository.StudyingRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * 같은 분류로 공부 중인 사용자 구독 — 유령(강제 종료로 남은 문서)을 빼고 상위 limit명만 보낸다 (#618)
 * 분류는 화분 태그의 대분류 이름이다 (TagCategory, #893)
 *
 * 공부 중인 앱은 10분마다 studying/{uid}의 updatedAt을 서버 시각으로 갱신한다 (StudySessionController.tick, #615).
 * 단, 화면을 끈 채 공부하면 갱신이 멈출 수 있다 (#618에서 실기기로 멈춤 확인, 원인은 CPU 절전으로 추정).
 * 강제 종료된 사용자의 문서는 서버 예약 함수(functions/index.js cleanUpStaleStudying)가 지우지만
 * 지우기 전까지 최대 약 35분(기준 25분 + 실행 간격 10분) 남으므로, 그 사이 화면에서 숨긴다.
 * - updatedAt이 [STALE_THRESHOLD_MS]보다 오래됐거나 없으면 뺀다 (없으면 오래된 것으로 보는 건 서버 isStaleStudying과 같음)
 * - 유령은 문서를 바꾸지 않아 리스너가 다시 불리지 않으므로, [REFILTER_INTERVAL_MS]마다 마지막 목록을 다시 거른다
 *   (일시정지 중에도 목록이 보이므로 공부 중일 때만 도는 tick이 아니라 여기서 돈다)
 * - updatedAt은 서버 시각, 비교하는 현재 시각은 기기 시각이라 기기 시계가 빠른 만큼 일찍 숨겨진다.
 *   (기준 시간 − 갱신 간격)보다 빠르면 공부 중인 사람도 갱신 사이에 잠깐씩 숨겨질 수 있고, 기준 시간 이상 빠르면 계속 숨겨질 수 있다
 *
 * 저장된 studyingTime은 마지막 갱신 시점 값이다. 화면이 켜져 있으면 갱신 주기(10분)마다 쓰므로 그만큼까지 늦고,
 * 화면을 꺼 갱신이 멈추면 더 늦을 수 있다. 그래서 마지막 갱신 뒤 지난 시간을 더해 보여주고, 다시 거를 때마다 함께 늘어난다 (#615)
 * - 화면을 꺼 갱신이 멈춘 사람과 강제 종료로 남은 문서(유령)도 숨겨지기 전까지는 계속 늘어난 시간으로 보인다
 * - updatedAt은 서버가 쓰기를 받은 시각이라, 오프라인 대기열에 쌓였다가 늦게 전송된 쓰기는
 *   전송 순간 보이는 시간이 (갱신 주기 미만으로) 줄었다가 다음 갱신 때 맞춰진다
 * - 보는 기기 시계가 빠르면 그만큼(기준 시간 미만) 길게, 느리면 그만큼 짧게 보이되 저장된 값보다 짧아지지는 않는다
 * - 더한 시간으로 순서가 바뀔 수 있어 다시 정렬한 뒤 앞에서 자른다 (쿼리는 저장된 값 기준 정렬)
 */
class ObserveStudyingUsersUseCase(
    private val repository: StudyingRepository,
    private val currentTimeMs: () -> Long
) {
    @Inject
    constructor(repository: StudyingRepository) : this(repository, { System.currentTimeMillis() })

    /**
     * @param limit 보낼 최대 인원. 공부 화면 카드는 "더 보기"를 보일지 알기 위해 [MAX_DISPLAY_COUNT] + 1명을 받는다
     */
    operator fun invoke(tag: String, limit: Int): Flow<StudyingUsersSnapshot> =
        combine(repository.observeStudyingUser(tag, queryLimitFor(limit)), refilterTicks()) { snapshot, _ ->
            snapshot.copy(users = filterActive(snapshot.users, currentTimeMs(), limit))
        }

    private fun refilterTicks(): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(REFILTER_INTERVAL_MS)
        }
    }

    companion object {
        // 공부 화면 카드(StudyingUserCard)에 보이는 인원 (#893, 예전 3명)
        const val MAX_DISPLAY_COUNT = 5

        // "더 보기" 창에 보이는 인원 (#893)
        const val MORE_DISPLAY_COUNT = 20

        // 유령(강제 종료로 남은 문서)을 걸러낸 뒤에도 limit명이 남도록 쿼리를 이만큼 더 넉넉하게 가져온다 (#618, 예전 쿼리 10개 − 표시 3명)
        // 유령이 이 수보다 많이 위에 있으면 실제 공부 중인 사람이 밀려날 수 있다
        private const val GHOST_MARGIN = 7

        /** 표시할 [limit]명에 유령 여유분을 더한 쿼리 개수 */
        fun queryLimitFor(limit: Int): Int = limit + GHOST_MARGIN

        // 서버 정리 기준(functions/studyingCleanup.js STUDYING_STALE_MS)과 같은 값 — 서버 정리를 기다리지 않고 화면에서 숨긴다
        // 서버보다 짧게 두면 화면을 끈 채 공부해 갱신이 멈춘 사람이 서버보다 먼저 숨겨진다
        // 갱신 주기(StudyingConstants.STUDYING_USER_UPDATE_INTERVAL_MS, 10분)의 2배 이상으로 둔다 (#615) — 서버 기준을 바꾸면 함께 바꾼다
        const val STALE_THRESHOLD_MS = 25 * 60 * 1000L

        // 마지막 목록을 다시 거르는 주기 — 유령은 오래된 지 최대 이 시간 뒤에 사라지고, 보이는 학습 시간도 이 주기로 늘어난다
        const val REFILTER_INTERVAL_MS = 60 * 1000L

        /**
         * 기준 시간 안에 갱신된 사용자만 남기고, 학습 시간에 마지막 갱신 뒤 지난 시간을 더해
         * 학습 시간 내림차순으로 앞에서 [limit]명
         */
        internal fun filterActive(users: List<StudyingUser>, nowMs: Long, limit: Int): List<StudyingUser> =
            users.mapNotNull { user ->
                val updatedAt = user.updatedAt ?: return@mapNotNull null
                // 기기 시계가 느려 updatedAt이 미래면 음수 → 공부 중으로 보고, 지난 시간은 더하지 않는다
                val sinceUpdateMs = nowMs - updatedAt
                if (sinceUpdateMs >= STALE_THRESHOLD_MS) return@mapNotNull null
                // 한 세션은 최대 24시간에서 멈추므로(#623) 그 이상으로 보이지 않게 한다
                val shownTime = StudyLog.capStudyingTime(user.studyingTime + sinceUpdateMs.coerceAtLeast(0L))
                user.copy(studyingTime = shownTime)
            }.sortedByDescending { it.studyingTime }
                .take(limit)
    }
}
