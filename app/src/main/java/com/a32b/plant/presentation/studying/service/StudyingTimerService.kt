package com.a32b.plant.presentation.studying.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.a32b.plant.R
import com.a32b.plant.core.appcheck.AppCheckTokenMonitor
import com.a32b.plant.core.appcheck.AppCheckTrigger
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.usecase.studying.UpdateLocalStudyingTimeUseCase
import com.a32b.plant.presentation.MainActivity
import com.a32b.plant.presentation.studying.StudyingConstants.APP_CHECK_CHECK_INTERVAL_MS
import com.a32b.plant.presentation.studying.StudyingConstants.LOCAL_BACKUP_INTERVAL_MS
import com.a32b.plant.presentation.studying.StudyingConstants.TIME_LIMIT_NOTIFICATION_MESSAGE
import com.a32b.plant.presentation.studying.StudyingConstants.TIME_LIMIT_TITLE
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class StudyingTimerService : Service() {

    companion object {
        private val _elapsed = MutableStateFlow(0L)
        val elapsed: StateFlow<Long> = _elapsed

        // 주기 저장 결과 — 학습 화면이 살아 있으면 받아서 저장 실패 안내(isLocalSaved)를 갱신한다
        // 지난 세션의 결과가 새 화면에 전달되지 않도록 다시 보내 주지 않는다(replay 0). 화면이 없으면 버려진다
        private val _localSaveResult = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
        val localSaveResult: SharedFlow<Boolean> = _localSaveResult

        const val ACTION_START = "ACTION_START"
        const val ACTION_PAUSE = "ACTION_PAUSE"
        const val ACTION_STOP = "ACTION_STOP"
        const val EXTRA_ACCUMULATED = "EXTRA_ACCUMULATED"
        const val EXTRA_SESSION_ID = "EXTRA_SESSION_ID"

        private const val NOTIFICATION_ID = 9001
        // 24시간 도달 안내 알림 (#623) — 서비스가 멈춘 뒤에도 남아야 하므로 진행 알림(onDestroy에서 지움)과 다른 ID
        private const val TIME_LIMIT_NOTIFICATION_ID = 9002
        const val CHANNEL_ID = "studying_timer_channel"

        /**
         * 24시간 도달 안내 알림 지우기 (#623) — 서비스가 이미 멈춘 뒤에도 알림은 남으므로
         * 서비스 안(시작·종료), 서비스 밖(StudyingTimerServiceController.stop), 학습 화면의 도달 안내 확인에서 함께 쓴다
         */
        fun cancelTimeLimitNotification(context: Context) {
            context.getSystemService(NotificationManager::class.java).cancel(TIME_LIMIT_NOTIFICATION_ID)
        }
    }

    // 포그라운드 해제 직후 진행 중이던 알림 갱신이 알림을 되살리지 않도록 메인 스레드에서 순서대로 처리한다.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var timerJob: Job? = null
    private var segmentStart = 0L
    private var accumulatedMs = 0L
    // 주기 저장할 백업의 세션 ID — 시작할 때 학습 화면이 넘겨준다. 백업이 이 세션일 때만 시간을 갱신한다
    private var sessionId = ""
    // 24시간 도달로 스스로 멈출 때 마지막으로 받은 요청 ID로 멈춘다 — 그 뒤 시스템에 들어왔지만
    // 아직 onStartCommand에 전달되지 않은 시작 요청이 있으면 멈추지 않게 (이미 전달된 요청은 timerJob을 취소해 여기까지 오지 않음)
    private var lastStartId = 0

    // 주기 저장은 화면(ViewModel)이 아니라 서비스가 한다 — 화면이 먼저 정리되고 서비스만 남아도 저장이 이어지게 (#668)
    // 로그인한 유저가 없으면 쓰지 않는다 — 백그라운드에서 세션이 만료돼도 앱으로 돌아올 때까지 서비스가 돌기 때문
    @Inject lateinit var updateLocalStudyingTimeUseCase: UpdateLocalStudyingTimeUseCase

    // 화면이 꺼진 채 타이머만 도는 동안의 App Check 토큰 발급 실패를 기록한다 (#920)
    @Inject lateinit var appCheckTokenMonitor: AppCheckTokenMonitor

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        when (intent?.action) {
            ACTION_START -> {
                accumulatedMs = intent.getLongExtra(EXTRA_ACCUMULATED, 0L)
                sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
                startTimer()
            }
            // 일시정지 중에는 실행할 작업이 없으므로 서비스를 멈춘다. 재개 시 ViewModel이 누적 시간을 다시 넘겨준다.
            // startId를 넘겨 그사이 도착한 재개 요청까지 함께 멈추지 않도록 한다.
            ACTION_PAUSE -> {
                pauseTimer()
                stopSelf(startId)
            }
            ACTION_STOP -> {
                stopTimer()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startTimer() {
        // 다시 시작하면 지난 24시간 도달 안내는 더 이상 맞지 않으므로 지운다
        cancelTimeLimitNotification(this)
        // 학습 화면은 24시간이면 시작·재개를 막지만(startStopwatch) 디버그 +1h(addDebugTime)는 정확히 24시간으로 보낼 수 있다.
        // 어느 쪽이든 24시간을 넘겨 표시하지 않는다.
        // startForegroundService로 시작됐으므로 아래 루프에서 바로 멈추더라도 startForeground는 먼저 부른다
        accumulatedMs = StudyLog.capStudyingTime(accumulatedMs)
        _elapsed.value = accumulatedMs
        startForeground(NOTIFICATION_ID, buildNotification(accumulatedMs))
        segmentStart = SystemClock.elapsedRealtime()
        timerJob?.cancel()
        timerJob = scope.launch {
            var lastNotificationMs = accumulatedMs
            // 시작·재개할 때는 학습 화면이 바로 저장하므로 첫 주기 저장은 지금부터 한 주기 뒤
            var lastSaveMs = accumulatedMs
            var lastAppCheckMs = accumulatedMs
            while (true) {
                delay(200)
                val ms = StudyLog.capStudyingTime(accumulatedMs + (SystemClock.elapsedRealtime() - segmentStart))
                _elapsed.value = ms
                // 세션 하나에 저장할 수 있는 최대 시간이라 더 세지 않고 멈춘다 (#623)
                if (ms >= StudyLog.MAX_STUDYING_TIME_MS) {
                    pauseAtTimeLimit()
                    return@launch
                }
                if (ms - lastNotificationMs >= 1_000L) {
                    lastNotificationMs = ms
                    updateNotification(ms)
                }
                if (ms - lastSaveMs >= LOCAL_BACKUP_INTERVAL_MS) {
                    lastSaveMs = ms
                    saveTime(ms)
                }
                if (ms - lastAppCheckMs >= APP_CHECK_CHECK_INTERVAL_MS) {
                    lastAppCheckMs = ms
                    // 타이머 루프를 막지 않도록 따로 실행한다
                    scope.launch { appCheckTokenMonitor.check(AppCheckTrigger.STUDYING_TIMER) }
                }
            }
        }
    }

    /**
     * 백업의 학습 시간만 갱신 — 타이머 루프를 막지 않도록 따로 실행한다
     * 목표·일시정지 여부 등 나머지는 바뀔 때 학습 화면이 저장한다
     * 일시정지·종료 직후 늦게 도착해도 백업이 일시정지·종료 상태면 쓰지 않는다 (StudyingRepository.updateLocalSessionTime 조건)
     */
    private fun saveTime(ms: Long) {
        // 세션 ID는 실행을 미루기 전에 읽는다 — 그사이 다른 세션의 시작 요청이 먼저 처리돼도 이 시간이 그 세션 백업에 쓰이지 않게
        val id = sessionId
        scope.launch { writeTime(id, ms) }
    }

    private suspend fun writeTime(id: String, ms: Long) {
        if (id.isBlank()) return
        updateLocalStudyingTimeUseCase(id, ms)
            .onSuccess { _localSaveResult.tryEmit(true) }
            // 학습 화면 저장(saveSession)과 같이 저장 공간 부족(Custom)일 때만 안내한다
            // 유저 없음(UnknownUser)은 UseCase가 세션 만료를 알려 MainActivity가 처리한다
            .onFailure { e -> if (e is AppError.Custom) _localSaveResult.tryEmit(false) }
    }

    /**
     * 24시간 도달 — 학습 화면의 명령을 기다리지 않고 서비스가 스스로 일시정지한다 (#623)
     * 주기 저장과 같이 학습 화면이 먼저 정리되고 서비스만 남아 있을 수 있기 때문이다 (#668)
     * 1. 마지막 주기 저장 뒤 시간까지 24시간으로 백업 — 화면이 백업을 다시 쓰기 전에 프로세스가 끝나도 24시간으로 복원된다
     *    (타이머 루프 안에서 기다리므로, 그사이 온 일시정지·종료·재시작 요청이 이 작업을 취소하면 아래는 실행되지 않는다)
     * 2. 진행 알림을 내리고 도달 안내 알림을 띄운 뒤 서비스를 멈춘다
     * 일시정지 상태 백업(isPaused)과 화면 안내는 학습 화면이 경과 시간(24시간)을 보고 한다 (StudyingViewModel.pauseAtTimeLimit)
     */
    private suspend fun pauseAtTimeLimit() {
        accumulatedMs = StudyLog.MAX_STUDYING_TIME_MS
        writeTime(sessionId, StudyLog.MAX_STUDYING_TIME_MS)
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationManager.notify(TIME_LIMIT_NOTIFICATION_ID, buildTimeLimitNotification())
        stopSelf(lastStartId)
    }

    private fun pauseTimer() {
        // 서비스가 없을 때 온 일시정지 요청은 segmentStart가 0이라 시간을 계산하면 안 된다.
        if (timerJob?.isActive != true) return
        // 24시간 도달 처리(pauseAtTimeLimit) 중에 온 요청이면 이미 24시간이라 더하지 않는다
        accumulatedMs = StudyLog.capStudyingTime(accumulatedMs + (SystemClock.elapsedRealtime() - segmentStart))
        timerJob?.cancel()
        _elapsed.value = accumulatedMs
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun stopTimer() {
        timerJob?.cancel()
        accumulatedMs = 0L
        stopForeground(STOP_FOREGROUND_REMOVE)
        // 학습 종료·홈 이동으로 멈추면 24시간 도달 안내도 더 필요 없다
        cancelTimeLimitNotification(this)
    }

    private fun buildNotification(ms: Long) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Plant 학습 중")
            .setContentText(TimeFormatter.formatToDigitalClock(ms))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    // 알림 탭 시 기존 MainActivity가 남아 있으면 재사용해 학습 화면으로 복귀시킨다.
    // 싱글 액티비티 구조라 SINGLE_TOP만으로 Compose NavController 백스택이 그대로 유지된다.
    // NEW_TASK: 프로세스가 종료되어 태스크가 없는 상태에서도 PendingIntent가 안정적으로 실행되도록 함.
    // (CLEAR_TASK는 절대 추가하지 말 것 — 기존 백스택이 초기화되어 진행 중인 학습 화면이 사라짐)
    private val contentIntent: PendingIntent by lazy {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    // 24시간 도달 안내 — 포그라운드 서비스 알림과 따로 띄우는 일반 알림(ongoing 아님)이라 서비스가 멈춘 뒤에도 남는다
    // 밀어서 지울 수 있고, 탭하면 지워진다(autoCancel)
    // 탭하면 진행 알림과 같은 contentIntent로 MainActivity를 연다 — 학습 화면이 남아 있으면 그 화면으로 돌아가고,
    // 없으면(최근 앱 목록에서 닫음 등) 처음 화면부터 시작한다 (로그인 상태면 홈 복구 창이 처리)
    private fun buildTimeLimitNotification() =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(TIME_LIMIT_TITLE)
            .setContentText(TIME_LIMIT_NOTIFICATION_MESSAGE)
            .setStyle(NotificationCompat.BigTextStyle().bigText(TIME_LIMIT_NOTIFICATION_MESSAGE))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()

    private val notificationManager: NotificationManager
        get() = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private fun updateNotification(ms: Long) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(ms))
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "학습 타이머",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "학습 중 경과 시간을 표시해요"
            setSound(null, null)
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        // stopService로 멈춘 뒤 서비스 표시가 없는 일반 알림으로 남아 지워지지 않는 경우가 있었다 (#509 검증 중 확인).
        // 시스템이 포그라운드 알림을 지운 뒤 직전에 보낸 알림 갱신(notify)이 반영된 것으로 추정하며,
        // 위에서 갱신을 멈춘 뒤 직접 지워 마지막 갱신이 남지 않게 한다.
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
    }
}
