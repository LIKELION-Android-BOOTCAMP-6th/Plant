package com.a32b.plant.presentation

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.a32b.plant.presentation.studying.service.StudyingNotifications
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 학습 알림과 앱 아이콘을 번갈아 눌러도 MainActivity가 겹쳐 쌓이지 않는지 확인한다 — 겹치면 뒤에 끝난 학습 화면이 남는다 (#883) */
@RunWith(AndroidJUnit4::class)
class MainActivityStackTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Before
    @After
    fun closeApp() {
        context.getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
        SystemClock.sleep(1_500L)
    }

    @Test
    fun opensFromLauncherAfterNotification_keepsSingleActivity() {
        openFromNotification()
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        SystemClock.sleep(1_500L)
        assertEquals("홈으로 나간 뒤", 0, mainActivityCount(listOf(Stage.RESUMED)))
        openFromLauncher()

        assertSingleMainActivityOnTop()
    }

    @Test
    fun opensFromNotificationOverSettings_keepsSingleActivity() {
        openFromLauncher()
        openNotificationSettings()
        openFromNotification()

        assertSingleMainActivityOnTop()
    }

    /** 알림으로 연 앱에서 설정 화면을 띄운 채 나갔다가 아이콘으로 다시 열면, 보던 설정 화면이 그대로 보이고 뒤로 가면 원래 화면이다 */
    @Test
    fun opensFromLauncherOverSettingsAfterNotification_keepsSingleActivity() {
        openFromNotification()
        openNotificationSettings()
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        SystemClock.sleep(1_500L)
        openFromLauncher()

        assertEquals("전체 MainActivity", 1, mainActivityCount(Stage.entries - Stage.DESTROYED))
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        SystemClock.sleep(2_000L)
        assertSingleMainActivityOnTop()
    }

    private fun openNotificationSettings() {
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first().startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
        SystemClock.sleep(2_500L)
        assertEquals("설정 화면을 연 뒤", 0, mainActivityCount(listOf(Stage.RESUMED)))
    }

    private fun openFromLauncher() {
        context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )
        SystemClock.sleep(3_500L)
    }

    /** 실제 알림에 넣는 PendingIntent를 그대로 보낸다 */
    private fun openFromNotification() {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            options.pendingIntentBackgroundActivityStartMode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        }
        StudyingNotifications(context).buildRunning(0L).contentIntent
            .send(context, 0, null, null, null, null, options.toBundle())
        SystemClock.sleep(3_500L)
    }

    /** 화면에 보이는 것까지 확인한다 — 열기가 막혀도 뒤에 남은 하나 때문에 개수만으로는 통과한다 */
    private fun assertSingleMainActivityOnTop() {
        assertEquals("보이는 MainActivity", 1, mainActivityCount(listOf(Stage.RESUMED)))
        assertEquals("전체 MainActivity", 1, mainActivityCount(Stage.entries - Stage.DESTROYED))
    }

    private fun mainActivityCount(stages: List<Stage>): Int {
        var count = 0
        instrumentation.runOnMainSync {
            count = stages.sumOf { stage ->
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage).count { it is MainActivity }
            }
        }
        return count
    }
}
