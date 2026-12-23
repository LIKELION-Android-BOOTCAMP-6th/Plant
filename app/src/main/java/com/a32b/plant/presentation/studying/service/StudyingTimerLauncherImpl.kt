package com.a32b.plant.presentation.studying.service

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.a32b.plant.presentation.studying.session.StudyingTimerLauncher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class StudyingTimerLauncherImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val notifications: StudyingNotifications
) : StudyingTimerLauncher {

    override fun start() {
        ContextCompat.startForegroundService(context, serviceIntent(StudyingTimerService.ACTION_START))
    }

    override fun sync() {
        // stopService로 바로 멈추면 방금 보낸 시작 요청이 startForeground를 부르기 전에 서비스가 끝나 앱이 죽을 수 있어,
        // 요청을 보내 순서대로 처리하게 한다
        try {
            context.startService(serviceIntent(StudyingTimerService.ACTION_SYNC))
        } catch (e: IllegalStateException) {
            // 서비스가 이미 없고 앱이 백그라운드면 시작이 막힌다. 멈출 서비스가 없는 상태이므로 남은 것만 정리한다
            Log.w("StudyingTimer", "타이머 서비스 정리 요청 실패", e)
            context.stopService(Intent(context, StudyingTimerService::class.java))
        }
    }

    override fun showPaused(timeMs: Long) = notifications.showPaused(timeMs)

    override fun showTimeLimit() = notifications.showTimeLimit()

    override fun cancelTimeLimit() = notifications.cancelTimeLimit()

    override fun cancelAll() {
        notifications.cancelPaused()
        notifications.cancelTimeLimit()
    }

    private fun serviceIntent(action: String) =
        Intent(context, StudyingTimerService::class.java).setAction(action)
}
