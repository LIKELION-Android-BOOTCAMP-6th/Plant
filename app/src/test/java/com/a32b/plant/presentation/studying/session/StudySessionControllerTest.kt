package com.a32b.plant.presentation.studying.session

import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.UserSnapshot
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.fake.FakeAuthRepository
import com.a32b.plant.fake.FakeDeviceClock
import com.a32b.plant.fake.FakeStudyingRepository
import com.a32b.plant.fake.FakeStudyingTimerLauncher
import com.a32b.plant.fake.FakeUserRepository
import com.a32b.plant.fake.createStudySessionController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 화면·알림·서비스가 함께 쓰는 학습 세션 관리자의 일시정지·재개·복원을 확인한다 (#883) */
@OptIn(ExperimentalCoroutinesApi::class)
class StudySessionControllerTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val repo = FakeStudyingRepository()
    private val auth = FakeAuthRepository()
    private val timer = FakeStudyingTimerLauncher()
    private val clock = FakeDeviceClock()
    private var expiredCalls = 0

    private fun user(uid: String = "uid-1") = User.create().copy(uid = uid, nickname = "닉네임", profileImg = "1")

    private fun session(time: Long = 0L) = StudyingSession(
        userId = "uid-1",
        tag = "토익",
        title = "영어",
        potId = "pot-1",
        time = time,
        log = listOf("단어"),
        startedAt = clock.wallClockMs() - time,
        isPaused = true,
        status = StudyingSessionStatus.STUDYING,
        sessionId = "session-1",
        completed = listOf(false),
        tagId = "tag-1",
        level = "Lv.2",
        potType = PotType.DEFAULT_ID
    )

    private fun TestScope.create(users: FakeUserRepository = FakeUserRepository(user())) = createStudySessionController(
        repository = repo, users = users, auth = auth, timer = timer, clock = clock,
        scope = backgroundScope, onSessionExpired = { expiredCalls++ }
    )

    /** 화면이 보이는 상태에서 [time]만큼 공부한 세션을 돌리는 중 */
    private fun TestScope.running(time: Long = 0L, users: FakeUserRepository = FakeUserRepository(user())) =
        create(users).apply {
            onScreenVisibilityChanged(true)
            open(session(time))
            start()
        }

    // ---------- 일시정지·재개 ----------

    @Test
    fun 시작하면_서비스를_켜고_공부_중_표시를_등록한다() = runTest(dispatcher) {
        val controller = running()

        assertTrue(controller.isRunning)
        assertEquals(listOf("start"), timer.calls)
        assertEquals(1, repo.savedStudyingUsers.size)
        assertFalse(repo.savedLocalSessions.last().isPaused)
    }

    @Test
    fun 일시정지하면_흐른_시간을_저장하고_재생_알림을_남긴다() = runTest(dispatcher) {
        val controller = running()
        clock.advance(5_000L)

        controller.pause()

        assertFalse(controller.isRunning)
        assertEquals(5_000L, timer.pausedTimeMs)
        assertEquals("sync", timer.calls.last())
        val saved = repo.savedLocalSessions.last()
        assertTrue(saved.isPaused)
        assertEquals(5_000L, saved.time)
    }

    @Test
    fun 일시정지한_동안은_시간이_늘지_않고_재개하면_이어서_센다() = runTest(dispatcher) {
        val controller = running()
        clock.advance(5_000L)
        controller.pause()
        clock.advance(60_000L)

        controller.start()
        clock.advance(2_000L)
        controller.tick()

        assertEquals(7_000L, controller.activeSession?.time)
        assertNull(timer.pausedTimeMs)
    }

    @Test
    fun 일시정지를_연타해도_한_번만_처리한다() = runTest(dispatcher) {
        val controller = running()
        controller.pause()
        val calls = timer.calls.size
        val saves = repo.savedLocalSessions.size

        controller.pause()

        assertEquals(calls, timer.calls.size)
        assertEquals(saves, repo.savedLocalSessions.size)
    }

    @Test
    fun 알림_재생을_연타해도_한_번만_재개한다() = runTest(dispatcher) {
        val controller = running()
        controller.pause()
        val saves = repo.savedLocalSessions.size

        assertTrue(controller.resumeFromNotification())
        assertTrue(controller.resumeFromNotification())

        assertEquals(saves + 1, repo.savedLocalSessions.size)
        // 서비스가 부른 재개라 서비스를 다시 시작하지 않는다
        assertEquals(1, timer.calls.count { it == "start" })
    }

    // ---------- "공부 중" 표시 ----------

    @Test
    fun 화면이_보일_때_일시정지하면_10초_뒤에_공부_중_표시를_지운다() = runTest(dispatcher) {
        running().pause()

        advanceTimeBy(9_999L)
        assertEquals(0, repo.deleteStudyingUserCalls)
        advanceTimeBy(2L)
        assertEquals(1, repo.deleteStudyingUserCalls)
    }

    @Test
    fun 십초_안에_재개하면_공부_중_표시를_지우지_않는다() = runTest(dispatcher) {
        val controller = running()
        controller.pause()
        advanceTimeBy(5_000L)

        controller.resumeFromNotification()
        advanceTimeBy(20_000L)

        assertEquals(0, repo.deleteStudyingUserCalls)
        assertEquals(2, repo.savedStudyingUsers.size)
    }

    @Test
    fun 화면이_안_보일_때_일시정지하면_공부_중_표시를_바로_지운다() = runTest(dispatcher) {
        val controller = running()
        controller.onScreenVisibilityChanged(false)
        assertEquals(0, repo.deleteStudyingUserCalls)

        controller.pause()

        assertEquals(1, repo.deleteStudyingUserCalls)
    }

    @Test
    fun 삭제를_기다리는_중에_화면이_가려지면_바로_지운다() = runTest(dispatcher) {
        val controller = running()
        controller.pause()

        controller.onScreenVisibilityChanged(false)
        advanceTimeBy(20_000L)

        assertEquals(1, repo.deleteStudyingUserCalls)
    }

    // ---------- 주기 작업 ----------

    @Test
    fun 공부_중에는_30초마다_시간을_저장하고_10분마다_공부_중_표시를_갱신한다() = runTest(dispatcher) {
        val controller = running()

        clock.advance(29_000L)
        assertTrue(controller.tick())
        assertTrue(repo.updatedLocalSessionTimes.isEmpty())
        clock.advance(1_000L)
        controller.tick()
        assertEquals(listOf("session-1" to 30_000L), repo.updatedLocalSessionTimes)

        clock.advance(570_000L)
        controller.tick()
        assertEquals(listOf(0L, 600_000L), repo.savedStudyingUsers.map { it.studyingTime })
    }

    @Test
    fun 이십사시간에_도달하면_멈추고_재생_알림_대신_도달_안내를_띄운다() = runTest(dispatcher) {
        val controller = running(StudyLog.MAX_STUDYING_TIME_MS - 1_000L)
        clock.advance(5_000L)

        assertFalse(controller.tick())

        assertEquals(StudyLog.MAX_STUDYING_TIME_MS, repo.savedLocalSessions.last().time)
        assertTrue(repo.savedLocalSessions.last().isPaused)
        assertTrue(timer.isTimeLimitShown)
        assertNull(timer.pausedTimeMs)
        assertFalse(controller.start())
    }

    @Test
    fun 시작한_지_7일이_지나면_멈추고_백업은_그대로_둔다() = runTest(dispatcher) {
        val controller = running()
        controller.pause()
        clock.advance((StudyLog.MAX_OFFLINE_SYNC_DAYS + 1) * 24 * 60 * 60 * 1000L)

        assertFalse(controller.resumeFromNotification())

        assertEquals(true, controller.state.value?.isTooOld)
        assertNull(controller.activeSession)
        assertNull(timer.pausedTimeMs)
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    @Test
    fun 도는_중에_시작한_지_7일을_넘기면_주기_확인에서_멈춘다() = runTest(dispatcher) {
        val controller = create()
        controller.open(
            session(1_000L).copy(startedAt = clock.wallClockMs() - StudyLog.MAX_OFFLINE_SYNC_DAYS * 24 * 60 * 60 * 1000L + 10_000L)
        )
        assertTrue(controller.start())
        clock.advance(60_000L)

        assertFalse(controller.tick())

        assertEquals(true, controller.state.value?.isTooOld)
        assertFalse(controller.isRunning)
        assertEquals("sync", timer.calls.last())
        assertFalse(timer.isTimeLimitShown)
        assertEquals(1, repo.deleteStudyingUserCalls)
        assertEquals(0, repo.clearLocalSessionCalls)
    }

    // ---------- 종료·정리 ----------

    @Test
    fun 종료하면_종료_상태로_저장하고_알림을_정리한다() = runTest(dispatcher) {
        val controller = running()
        clock.advance(3_000L)

        val finished = controller.finish()

        assertEquals(3_000L, finished?.time)
        assertEquals(StudyingSessionStatus.FINISHED, repo.savedLocalSessions.last().status)
        assertEquals("sync", timer.calls.last())
        assertEquals(1, repo.deleteStudyingUserCalls)
        // 종료한 세션은 남은 알림을 눌러도 다시 시작하지 않는다
        assertFalse(controller.resumeFromNotification())
        // 종료 백업을 공부 중 백업으로 덮지 않는다
        val saves = repo.savedLocalSessions.size
        controller.onScreenVisibilityChanged(false)
        assertEquals(saves, repo.savedLocalSessions.size)
    }

    @Test
    fun 로그아웃_전에_정리하면_시간을_백업하고_공부_중_표시와_알림을_지운다() = runTest(dispatcher) {
        val controller = running()
        clock.advance(4_000L)

        controller.closeKeepingBackup()

        assertNull(controller.state.value)
        assertEquals(4_000L, repo.savedLocalSessions.last().time)
        assertTrue(repo.savedLocalSessions.last().isPaused)
        assertEquals(1, repo.deleteStudyingUserCalls)
        assertNull(timer.pausedTimeMs)
        // 도는 중 알림은 서비스가 멈추면서 지운다
        assertEquals("sync", timer.calls.last())
    }

    @Test
    fun 일시정지_중에_로그아웃_전_정리를_하면_일시정지_알림도_지운다() = runTest(dispatcher) {
        val controller = running()
        clock.advance(4_000L)
        controller.pause()
        assertEquals(4_000L, timer.pausedTimeMs)

        controller.closeKeepingBackup()

        assertNull(controller.state.value)
        assertNull(timer.pausedTimeMs)
        assertEquals(4_000L, repo.savedLocalSessions.last().time)
        assertEquals(1, repo.deleteStudyingUserCalls)
    }

    @Test
    fun 현재_유저가_사라지면_타이머와_알림을_정리한다() = runTest(dispatcher) {
        val users = FakeUserRepository(user())
        val controller = running(users = users)

        users.endUserSession()
        runCurrent()

        assertNull(controller.state.value)
        assertEquals("sync", timer.calls.last())
        // 다른 기기에서 로그인된 경우 그 기기의 "공부 중" 표시를 지우지 않는다
        assertEquals(0, repo.deleteStudyingUserCalls)
    }

    @Test
    fun 홈이_보여도_도는_타이머와_일시정지한_세션은_그대로_둔다() = runTest(dispatcher) {
        val controller = running()
        clock.advance(1_000L)
        controller.onHomeShown()
        assertTrue(controller.isRunning)

        controller.pause()
        controller.onHomeShown()
        assertNotNull(controller.activeSession)
        assertEquals(1_000L, timer.pausedTimeMs)
    }

    @Test
    fun 시작하지_않은_세션은_홈이_보이면_정리한다() = runTest(dispatcher) {
        val controller = create()
        controller.open(session())

        controller.onHomeShown()

        assertNull(controller.state.value)
    }

    // ---------- 프로세스 재시작 뒤 복원 ----------

    /** 프로세스가 다시 시작돼 자동 로그인을 거치지 않은 상태 (기기에는 로그인 정보가 남아 있음) */
    private fun signedInDeviceOnly() = FakeUserRepository(initialUser = null).apply {
        getUserPreferringServerResult = { uid -> Result.Success(UserSnapshot(user(uid), isFromServer = true)) }
    }

    @Test
    fun 프로세스가_다시_시작돼도_알림_재생으로_이어서_공부한다() = runTest(dispatcher) {
        repo.readLocalSessionResult = Result.Success(session(60_000L))
        val controller = create(signedInDeviceOnly())

        assertTrue(controller.resumeFromNotification())
        clock.advance(30_000L)
        controller.tick()

        assertEquals(90_000L, controller.activeSession?.time)
        assertFalse(repo.savedLocalSessions.last().isPaused)
        assertEquals(listOf("session-1" to 90_000L), repo.updatedLocalSessionTimes)
        assertEquals("닉네임", repo.savedStudyingUsers.single().nickname)
        // 세션 만료를 알리면 다음에 앱을 열 때 로그아웃된다
        assertEquals(0, expiredCalls)
    }

    @Test
    fun 복원한_뒤_자동_로그인이_끝나도_계속_돈다() = runTest(dispatcher) {
        repo.readLocalSessionResult = Result.Success(session(60_000L))
        val users = signedInDeviceOnly()
        val controller = create(users)
        controller.resumeFromNotification()

        users.startUserSession(user())
        runCurrent()

        assertTrue(controller.isRunning)
    }

    @Test
    fun 복원할_수_없는_백업이면_재개하지_않고_알림을_지운다() = runTest(dispatcher) {
        val cases = mapOf(
            "백업 없음" to null,
            "다른 계정" to session(60_000L).copy(userId = "uid-2"),
            "종료한 세션" to session(60_000L).copy(status = StudyingSessionStatus.FINISHED),
            "쌓인 시간 없음" to session(0L)
        )
        cases.forEach { (name, backup) ->
            repo.readLocalSessionResult = Result.Success(backup)
            timer.pausedTimeMs = 60_000L

            assertFalse(name, create(signedInDeviceOnly()).resumeFromNotification())

            assertNull(name, timer.pausedTimeMs)
        }
        assertEquals(0, expiredCalls)
    }

    @Test
    fun 기기에서_로그아웃됐으면_복원하지_않는다() = runTest(dispatcher) {
        repo.readLocalSessionResult = Result.Success(session(60_000L))
        auth.uid = null

        assertFalse(create(signedInDeviceOnly()).resumeFromNotification())
    }

    @Test
    fun 유저_정보를_불러오는_사이_일시정지하면_공부_중_표시를_등록하지_않는다() = runTest(dispatcher) {
        repo.readLocalSessionResult = Result.Success(session(60_000L))
        val gate = CompletableDeferred<Unit>()
        val users = FakeUserRepository(initialUser = null).apply {
            getUserPreferringServerResult = { uid ->
                gate.await()
                Result.Success(UserSnapshot(user(uid), isFromServer = true))
            }
        }
        val controller = create(users)
        controller.resumeFromNotification()

        controller.pause()
        gate.complete(Unit)
        runCurrent()

        assertTrue(repo.savedStudyingUsers.isEmpty())
    }

    @Test
    fun 공부하는_동안_로그인_정보가_사라지면_더_세지_않는다() = runTest(dispatcher) {
        repo.readLocalSessionResult = Result.Success(session(60_000L))
        val controller = create(signedInDeviceOnly())
        controller.resumeFromNotification()

        auth.uid = null
        clock.advance(30_000L)

        assertFalse(controller.tick())
        assertNull(controller.state.value)
        assertTrue(repo.updatedLocalSessionTimes.isEmpty())
    }

    // ---------- 알림을 눌러 앱 열기 ----------

    @Test
    fun 알림을_누르면_메모리나_백업의_세션을_연다() = runTest(dispatcher) {
        assertEquals("pot-1", running().findSessionToOpen()?.potId)

        repo.readLocalSessionResult = Result.Success(session(60_000L))
        assertEquals("pot-1", create().findSessionToOpen()?.potId)
    }

    @Test
    fun 화분_정보가_없는_이전_버전_백업은_열지_않는다() = runTest(dispatcher) {
        repo.readLocalSessionResult = Result.Success(session(60_000L).copy(tagId = "", level = ""))

        assertNull(create().findSessionToOpen())
    }

    @Test
    fun 이어서_여는_일시정지_세션은_남아_있던_알림을_지우지_않는다() = runTest(dispatcher) {
        timer.pausedTimeMs = 60_000L
        create().open(session(60_000L))
        assertEquals(60_000L, timer.pausedTimeMs)

        create().open(session())
        assertNull(timer.pausedTimeMs)
    }

    @Test
    fun 공부_중인_화분은_종료하기_전까지_진행_중으로_본다() = runTest(dispatcher) {
        val controller = running()
        assertTrue(controller.isOngoingPot("pot-1"))
        assertFalse(controller.isOngoingPot("pot-2"))

        controller.pause()
        assertTrue("일시정지 중", controller.isOngoingPot("pot-1"))

        controller.finish()
        assertFalse("종료한 뒤", controller.isOngoingPot("pot-1"))
    }

    @Test
    fun 디버그_시간을_더하면_시작_시각도_같은_만큼_앞당긴다() = runTest(dispatcher) {
        val controller = running()
        val startedAt = controller.activeSession!!.startedAt

        launch { controller.addDebugTime(3_600_000L) }

        assertEquals(3_600_000L, controller.activeSession?.time)
        assertEquals(startedAt - 3_600_000L, controller.activeSession?.startedAt)
    }
}
