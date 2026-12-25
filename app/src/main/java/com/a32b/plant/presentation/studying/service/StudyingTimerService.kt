package com.a32b.plant.presentation.studying.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.a32b.plant.presentation.studying.session.StudySessionController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 타이머가 도는 동안만 떠 있는 포그라운드 서비스
 * 세션 상태는 [StudySessionController]가 들고 있고, 여기서는 시간을 흘려보내고([StudySessionController.tick]) 알림을 그린다 (#883)
 */
@AndroidEntryPoint
class StudyingTimerService : Service() {

    companion object {
        const val ACTION_START = "ACTION_START"
        // 도는 중 알림의 일시정지 버튼
        const val ACTION_PAUSE = "ACTION_PAUSE"
        // 일시정지 알림의 재생 버튼
        const val ACTION_RESUME = "ACTION_RESUME"
        // 세션 상태가 바뀜 — 타이머가 돌지 않으면 서비스를 멈춘다
        const val ACTION_SYNC = "ACTION_SYNC"
        const val EXTRA_TIME = "EXTRA_TIME"

        private const val TICK_INTERVAL_MS = 200L
    }

    @Inject lateinit var controller: StudySessionController
    @Inject lateinit var notifications: StudyingNotifications

    // 포그라운드 해제 직후 진행 중이던 알림 갱신이 알림을 되살리지 않도록 메인 스레드에서 순서대로 처리한다
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var timerJob: Job? = null
    private var lastStartId = 0

    // 재생 버튼을 눌러 세션을 복원하는 중 — 끝나기 전에 온 다른 요청이 서비스를 멈추지 않게 한다
    private var isResuming = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_START -> {
                enterForeground(0L)
                applySession()
            }
            ACTION_RESUME -> {
                enterForeground(intent.getLongExtra(EXTRA_TIME, 0L))
                resume()
            }
            ACTION_PAUSE -> {
                controller.pause()
                applySession()
            }
            else -> applySession()
        }
        return START_NOT_STICKY
    }

    /** startForegroundService로 시작됐으면 바로 멈추더라도 먼저 불러야 한다. [fallbackTimeMs]는 세션을 복원하기 전에 보여줄 시간 */
    private fun enterForeground(fallbackTimeMs: Long) {
        val time = controller.activeSession?.time ?: fallbackTimeMs
        // API 34 이상에서, 매니페스트에 타입이 더 생겨도 specialUse로만 시작하도록 명시한다 (#614)
        ServiceCompat.startForeground(
            this,
            StudyingNotifications.RUNNING_ID,
            notifications.buildRunning(time),
            //noinspection InlinedApi -- 34 미만에서는 ServiceCompat이 이 타입을 걸러낸다 (#630)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
    }

    private fun resume() {
        if (isResuming) return
        isResuming = true
        scope.launch {
            try {
                controller.resumeFromNotification()
            } finally {
                isResuming = false
            }
            applySession()
        }
    }

    /** 세션 상태에 맞춰 타이머를 돌리거나 서비스를 멈춘다 */
    private fun applySession() {
        if (controller.isRunning) {
            if (timerJob?.isActive != true) startTimer()
            return
        }
        if (isResuming) return
        timerJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        // 아직 전달되지 않은 시작 요청이 있으면 멈추지 않게 마지막으로 받은 요청 ID로 멈춘다
        stopSelf(lastStartId)
    }

    private fun startTimer() {
        timerJob = scope.launch {
            var shownSecond = -1L
            // 도는 중이 아니게 되면 관리자가 보낸 ACTION_SYNC가 이어서 서비스를 멈춘다
            while (controller.tick()) {
                val time = controller.activeSession?.time ?: break
                if (time / 1_000L != shownSecond) {
                    shownSecond = time / 1_000L
                    notifications.updateRunning(time)
                }
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    // 최근 앱에서 밀어 닫아도 타이머는 계속 돈다. 그 뒤 프로세스가 끝나도 덜 잃도록 바로 저장한다
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        controller.saveBackup()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        // 서비스가 멈춘 뒤 알림이 일반 알림으로 남는 경우가 있었다 (#509 검증 중 확인, 원인은 직전 알림 갱신으로 추정). 그래서 직접 지운다
        notifications.cancelRunning()
    }
}
