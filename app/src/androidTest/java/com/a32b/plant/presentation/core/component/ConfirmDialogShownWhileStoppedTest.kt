package com.a32b.plant.presentation.core.component

import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.a32b.plant.presentation.core.extension.isScreenStarted
import com.a32b.plant.presentation.theme.PlantTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 화면이 안 보이는 동안(ON_STOP 뒤) 켜진 [ConfirmDialog]가 돌아왔을 때 보이는지 확인 (#919)
 *
 * 학습 화면의 24시간 도달 안내가 이 경우다 — 앱 밖에서 24시간에 도달하면 안내 상태가 켜지고, 알림을 눌러 돌아온다.
 * 학습 화면과 같이 [isScreenStarted]로 감싸, 창이 화면이 보이는 동안에만 만들어지는지와 돌아온 뒤 창 크기가 있는지를 본다.
 *
 * Compose 테스트 규칙(createAndroidComposeRule)을 쓰지 않는다 — 규칙을 쓰면 화면이 안 보이는 동안 상태를 바꿔도
 * 다이얼로그가 만들어지지 않아, [isScreenStarted] 조건이 없어도 통과했다 (API 33 에뮬레이터에서 확인.
 * 규칙이 recomposition을 테스트 시계로 돌리기 때문으로 보임, 미확인). 실제 앱처럼 다시 그려지게 Activity에 직접 내용을 넣고,
 * 다이얼로그 창은 [WindowInspector]로 찾는다 (API 29 이상).
 */
@RunWith(AndroidJUnit4::class)
class ConfirmDialogShownWhileStoppedTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(ComponentActivity::class.java)

    private var isShown by mutableStateOf(false)

    // 다이얼로그가 컴포지션에 들어온 시점의 화면 상태 — STARTED 미만이 있으면 안 보이는 동안 창을 만든 것이다
    private val statesWhenDialogEntered = mutableListOf<Lifecycle.State>()

    @Before
    fun setScreen() {
        assumeTrue("WindowInspector는 API 29 이상", Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        activityRule.scenario.onActivity { activity ->
            activity.setContent {
                PlantTheme(darkTheme = false) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        val isScreenStarted = isScreenStarted()
                        val lifecycle = LocalLifecycleOwner.current.lifecycle
                        if (isShown && isScreenStarted) {
                            DisposableEffect(Unit) {
                                statesWhenDialogEntered += lifecycle.currentState
                                onDispose {}
                            }
                            ConfirmDialog(
                                text = "학습 시간이 24시간에 도달했어요",
                                semiText = "한 번에 최대 24시간까지 기록할 수 있어 타이머를 일시정지했어요.",
                                isSingleBtn = true,
                                onDismiss = {},
                                onConfirm = {}
                            )
                        }
                    }
                }
            }
        }
        waitForFrames()
    }

    @Test
    fun dialogTurnedOnWhileStoppedIsCreatedAfterReturn() {
        val scenario = activityRule.scenario

        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.onActivity { isShown = true }
        SystemClock.sleep(STOPPED_WAIT_MS)
        scenario.moveToState(Lifecycle.State.RESUMED)
        waitForFrames()

        assertDialogCreatedWhileVisibleWithSize()
    }

    // 화면을 끈 동안 켜진 경우 — 이슈 재현 경로(화면 끔 → 24시간 도달 → 화면 켬)에 더 가깝다
    // 화면 잠금이 없는 에뮬레이터용 — 잠금(PIN·패턴)이 걸린 기기는 wm dismiss-keyguard로 풀리지 않아 실패한다
    @Test
    fun dialogTurnedOnWhileScreenOffIsCreatedAfterWakeUp() {
        val scenario = activityRule.scenario

        shell("input keyevent KEYCODE_SLEEP")
        try {
            // 화면이 실제로 안 보이게 된 뒤에 켠다 — 꺼지지 않았으면 "보는 중" 테스트와 같아지므로 실패시킨다
            waitUntil("화면을 껐는데 화면이 안 보이는 상태(STARTED 미만)가 되지 않음") {
                !scenario.state.isAtLeast(Lifecycle.State.STARTED)
            }
            scenario.onActivity { isShown = true }
            SystemClock.sleep(STOPPED_WAIT_MS)
        } finally {
            // 중간에 실패해도 화면이 꺼진 채 남아 다음 테스트까지 실패하지 않게 한다
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
        }
        waitUntil("화면을 켰는데 RESUMED로 돌아오지 않음") { scenario.state == Lifecycle.State.RESUMED }
        waitForFrames()

        assertDialogCreatedWhileVisibleWithSize()
    }

    // 회귀 방지: 화면을 보는 중에 켜지면 지금처럼 바로 보인다
    @Test
    fun dialogTurnedOnWhileResumedIsVisible() {
        activityRule.scenario.onActivity { isShown = true }
        waitForFrames()

        assertDialogCreatedWhileVisibleWithSize()
    }

    // 안내 창이 떠 있는 채로 나갔다 돌아오면 창만 닫혔다가 다시 만들어진다 (표시 상태는 그대로)
    @Test
    fun dialogShownBeforeStopIsRecreatedAfterReturn() {
        val scenario = activityRule.scenario
        scenario.onActivity { isShown = true }
        waitForFrames()

        scenario.moveToState(Lifecycle.State.CREATED)
        SystemClock.sleep(STOPPED_WAIT_MS)
        scenario.onActivity { assertEquals("안 보이는 동안 남아 있는 다이얼로그 창", 0, dialogWindowSizes().size) }
        scenario.moveToState(Lifecycle.State.RESUMED)
        waitForFrames()

        assertDialogCreatedWhileVisibleWithSize()
        scenario.onActivity { assertEquals("다이얼로그를 만든 횟수", 2, statesWhenDialogEntered.size) }
    }

    private fun assertDialogCreatedWhileVisibleWithSize() {
        lateinit var entered: List<Lifecycle.State>
        lateinit var sizes: List<Pair<Int, Int>>
        activityRule.scenario.onActivity {
            entered = statesWhenDialogEntered.toList()
            sizes = dialogWindowSizes()
        }
        assertTrue("다이얼로그가 만들어지지 않음", entered.isNotEmpty())
        assertTrue("화면이 안 보이는 동안 다이얼로그를 만듦: $entered", entered.all { it.isAtLeast(Lifecycle.State.STARTED) })
        assertEquals("다이얼로그 창 개수: $sizes", 1, sizes.size)
        assertTrue("다이얼로그 창 크기가 0임: $sizes", sizes.all { (width, height) -> width > 0 && height > 0 })
    }

    /** 지금 떠 있는 Compose Dialog 창들의 크기(decorView 기준). 메인 스레드에서 부른다 */
    private fun dialogWindowSizes(): List<Pair<Int, Int>> =
        WindowInspector.getGlobalWindowViews()
            .filter { it.hasDialogLayout() }
            .map { it.width to it.height }

    private fun View.hasDialogLayout(): Boolean =
        this is DialogWindowProvider ||
            (this is ViewGroup && (0 until childCount).any { getChildAt(it).hasDialogLayout() })

    private fun waitForFrames() {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        SystemClock.sleep(FRAME_WAIT_MS)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    /** [condition]이 참이 될 때까지 기다린다. [STATE_WAIT_TIMEOUT_MS] 안에 안 되면 [message]로 실패. 메인 스레드 밖에서 부른다 */
    private fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + STATE_WAIT_TIMEOUT_MS
        while (!condition()) {
            if (SystemClock.uptimeMillis() > deadline) throw AssertionError(message)
            SystemClock.sleep(STATE_POLL_INTERVAL_MS)
        }
    }

    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    private companion object {
        const val STOPPED_WAIT_MS = 2_000L
        const val STATE_WAIT_TIMEOUT_MS = 10_000L
        const val STATE_POLL_INTERVAL_MS = 100L
        const val FRAME_WAIT_MS = 1_000L
    }
}
