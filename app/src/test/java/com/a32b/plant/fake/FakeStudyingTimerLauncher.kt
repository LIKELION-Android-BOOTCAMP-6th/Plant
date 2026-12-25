package com.a32b.plant.fake

import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.presentation.studying.session.StudySessionController
import com.a32b.plant.presentation.studying.session.StudyingTimerLauncher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** 테스트용 [StudyingTimerLauncher]. 받은 명령을 순서대로 기록하고 지금 떠 있을 알림을 흉내 낸다 */
class FakeStudyingTimerLauncher : StudyingTimerLauncher {
    val calls = mutableListOf<String>()

    /** 떠 있는 일시정지 알림의 학습 시간. 없으면 null */
    var pausedTimeMs: Long? = null
    var isTimeLimitShown = false

    override fun start() { calls += "start" }
    override fun sync() { calls += "sync" }
    override fun showPaused(timeMs: Long) { pausedTimeMs = timeMs }
    override fun showTimeLimit() { isTimeLimitShown = true }
    override fun cancelTimeLimit() { isTimeLimitShown = false }
    override fun cancelAll() {
        pausedTimeMs = null
        isTimeLimitShown = false
    }
}

/** 테스트용 [StudySessionController]. 세션을 쓰지 않는 테스트는 기본값 그대로 쓴다 */
fun createStudySessionController(
    repository: StudyingRepository = FakeStudyingRepository(),
    users: UserRepository = FakeUserRepository(),
    auth: AuthRepository = FakeAuthRepository(),
    timer: StudyingTimerLauncher = FakeStudyingTimerLauncher(),
    clock: FakeDeviceClock = FakeDeviceClock(),
    scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
    onSessionExpired: () -> Unit = {}
) = StudySessionController(
    repository = repository,
    userRepository = users,
    authRepository = auth,
    ensureCurrentUserUseCase = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
        override fun notifySessionExpired(reason: SessionExpiredReason) = onSessionExpired()
    }),
    timer = timer,
    clock = clock,
    scope = scope
)

/** uid-1이 공부하는 중인(타이머가 도는) [StudySessionController] */
fun createRunningStudySessionController(
    repository: StudyingRepository,
    users: UserRepository,
    auth: AuthRepository
) = createStudySessionController(repository = repository, users = users, auth = auth).apply {
    open(
        StudyingSession(
            userId = "uid-1",
            tag = "토익",
            title = "영어",
            potId = "pot-1",
            time = 0L,
            log = emptyList(),
            startedAt = 0L,
            isPaused = true,
            status = StudyingSessionStatus.STUDYING,
            sessionId = "session-1",
            completed = emptyList(),
            tagId = "tag-1",
            level = "Lv.2",
            potType = PotType.DEFAULT_ID
        )
    )
    start()
}
