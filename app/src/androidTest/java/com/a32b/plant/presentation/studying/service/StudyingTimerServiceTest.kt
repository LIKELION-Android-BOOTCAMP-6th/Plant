package com.a32b.plant.presentation.studying.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.presentation.MainActivity
import com.a32b.plant.presentation.studying.StudyingConstants.PAUSED_NOTIFICATION_TIMEOUT_MS
import com.a32b.plant.presentation.studying.session.StudySessionController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 알림창의 일시정지·재생 버튼을 실제로 눌러 타이머 서비스와 알림이 함께 바뀌는지 확인한다 (#883)
 * 로그인하지 않은 기기에서만 돈다 — 로그인된 계정의 세션과 백업을 건드리지 않기 위해서다
 */
@RunWith(AndroidJUnit4::class)
class StudyingTimerServiceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val manager = context.getSystemService(NotificationManager::class.java)

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var controller: StudySessionController
    private var currentUser: MutableStateFlow<User?>? = null

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            automation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        // 알림창은 앱 창이 아니라서 모든 창을 조회할 수 있게 켜야 버튼을 찾을 수 있다
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { controller = it.studySessionController }
        val repository = controller.privateField<UserRepository>("userRepository")
        // 자동 로그인 판단이 끝날 시간을 준 뒤 확인한다
        SystemClock.sleep(3_000L)
        assumeTrue("로그인된 기기", repository.currentUser.value == null)
        // startUserSession으로 넣으면 기기에 로그인이 없어 바로 세션 만료로 정리되므로 값만 넣는다
        val user = repository.privateField<MutableStateFlow<User?>>("_currentUser").also { currentUser = it }
        onMain {
            user.value = User.create().copy(uid = UID)
            controller.open(session())
            controller.start()
        }
        // 화면이 없는 상태에서 알림만으로 조작한다
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        SystemClock.sleep(1_000L)
    }

    @After
    fun tearDown() {
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        currentUser?.let { user ->
            onMain { controller.close(); user.value = null }
            runBlocking { controller.privateField<StudyingRepository>("repository").clearLocalSession() }
        }
        scenario.close()
    }

    @Test
    fun 앱이_뒤에_있어도_알림에서_일시정지하고_다시_시작한다() {
        val running = waitForNotification("Plant 학습 중")
        assertTrue(running.isOngoing)

        clickInShade("일시정지")
        val paused = waitForNotification("학습 일시정지")
        waitUntil("도는 중 알림이 사라짐") { find("Plant 학습 중") == null }
        assertFalse(controller.isRunning)
        // 사용자가 밀어서 지울 수 있고 30분 뒤 스스로 사라진다
        assertTrue(paused.isClearable)
        assertEquals(PAUSED_NOTIFICATION_TIMEOUT_MS, paused.notification.timeoutAfter)
        val pausedTime = controller.activeSession!!.time
        SystemClock.sleep(1_500L)
        assertEquals(pausedTime, controller.activeSession!!.time)

        clickInShade("학습 다시 시작")
        waitForNotification("Plant 학습 중")
        waitUntil("일시정지 알림이 사라짐") { find("학습 일시정지") == null }
        waitUntil("시간이 이어서 늘어남") { controller.activeSession!!.time > pausedTime }
    }

    @Test
    fun 최근_앱에서_닫아도_타이머가_계속_돌고_바로_저장한다() {
        waitForNotification("Plant 학습 중")
        SystemClock.sleep(2_000L)

        scenario.onActivity { it.finishAndRemoveTask() }

        // 주기 저장(30초) 전이므로 onTaskRemoved에서 저장한 값이다
        waitUntil("닫을 때 저장") { savedTime() >= 2_000L }
        val timeAtClose = controller.activeSession!!.time
        waitUntil("계속 돎") { controller.activeSession!!.time > timeAtClose }
        assertTrue(waitForNotification("Plant 학습 중").isOngoing)
    }

    @Test
    fun 세션을_정리하면_알림이_남지_않는다() {
        waitForNotification("Plant 학습 중")

        onMain { controller.close() }

        waitUntil("알림이 모두 사라짐") { manager.activeNotifications.isEmpty() }
        SystemClock.sleep(1_500L)
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test
    fun 시작_직후_바로_정리해도_앱이_죽지_않는다() {
        repeat(20) {
            onMain {
                controller.close()
                controller.open(session())
                controller.start()
                controller.pause()
                controller.start()
                controller.close()
            }
        }
        // startForegroundService 뒤 startForeground를 부르지 않은 서비스가 있으면 이 사이 프로세스가 죽는다
        SystemClock.sleep(12_000L)
        assertEquals(0, manager.activeNotifications.size)
    }

    private fun savedTime(): Long = runBlocking {
        controller.privateField<StudyingRepository>("repository").readLocalSession().getOrNull()?.time ?: 0L
    }

    private fun session() = StudyingSession(
        userId = UID, tag = "토익", title = "영어", potId = "pot", time = 0L, log = emptyList(),
        startedAt = System.currentTimeMillis(), isPaused = true, status = StudyingSessionStatus.STUDYING,
        sessionId = StudyingSession.newSessionId(), completed = emptyList(), tagId = "tag", level = "Lv.1",
        potType = PotType.DEFAULT_ID
    )

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun find(title: String): StatusBarNotification? = manager.activeNotifications.firstOrNull {
        it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == title
    }

    private fun waitForNotification(title: String): StatusBarNotification {
        waitUntil("알림: $title") { find(title) != null }
        return find(title)!!
    }

    private fun clickInShade(description: String) {
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        waitUntil("알림창 버튼: $description") {
            automation.windows.asSequence()
                .mapNotNull { it.root }
                .flatMap { it.selfAndDescendants() }
                .firstOrNull { it.contentDescription?.toString() == description }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    private fun AccessibilityNodeInfo.selfAndDescendants(): Sequence<AccessibilityNodeInfo> = sequence {
        yield(this@selfAndDescendants)
        for (i in 0 until childCount) getChild(i)?.let { yieldAll(it.selfAndDescendants()) }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 8_000L
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) throw AssertionError("기다렸지만 되지 않음 — $what")
            SystemClock.sleep(100L)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> Any.privateField(name: String): T =
        javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this) as T

    private companion object {
        const val UID = "timer-service-test"
    }
}
