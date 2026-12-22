package com.a32b.plant.presentation.studying.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import com.a32b.plant.R
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.presentation.MainActivity
import com.a32b.plant.presentation.studying.StudyingConstants.PAUSED_NOTIFICATION_TIMEOUT_MS
import com.a32b.plant.presentation.studying.StudyingConstants.TIME_LIMIT_NOTIFICATION_MESSAGE
import com.a32b.plant.presentation.studying.StudyingConstants.TIME_LIMIT_TITLE
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 학습 타이머 알림 3종 (#883)
 * - 도는 중: 포그라운드 서비스 알림, 오른쪽에 일시정지 버튼
 * - 일시정지 중: 지울 수 있는 일반 알림, 오른쪽에 재생 버튼. 30분 뒤 자동으로 사라진다
 * - 24시간 도달 안내: 다시 시작할 수 없으므로 버튼 없음 (#623)
 *
 * 서비스가 멈추면서 도는 중 알림을 지울 때 나머지가 함께 지워지지 않도록 알림 ID를 따로 쓴다.
 */
@Singleton
class StudyingNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "학습 타이머", NotificationManager.IMPORTANCE_LOW).apply {
            description = "학습 중 경과 시간을 표시해요"
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildRunning(timeMs: Long): Notification {
        val pause = PendingIntent.getService(
            context, REQUEST_PAUSE, serviceIntent(StudyingTimerService.ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE
        )
        return timerBuilder("Plant 학습 중", timeMs, R.drawable.ic_notification_pause, "일시정지", pause)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun updateRunning(timeMs: Long) = manager.notify(RUNNING_ID, buildRunning(timeMs))

    fun cancelRunning() = manager.cancel(RUNNING_ID)

    fun showPaused(timeMs: Long) {
        // 백그라운드에서도 서비스를 시작할 수 있도록 알림 버튼이 포그라운드 서비스를 직접 시작한다
        // 프로세스가 정리된 뒤 눌러도 바로 시간을 보여줄 수 있게 학습 시간을 함께 넣는다 (매번 바뀌므로 UPDATE_CURRENT)
        val resume = PendingIntent.getForegroundService(
            context,
            REQUEST_RESUME,
            serviceIntent(StudyingTimerService.ACTION_RESUME).putExtra(StudyingTimerService.EXTRA_TIME, timeMs),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        createChannel()
        manager.notify(
            PAUSED_ID,
            timerBuilder("학습 일시정지", timeMs, R.drawable.ic_notification_play, "학습 다시 시작", resume)
                .setTimeoutAfter(PAUSED_NOTIFICATION_TIMEOUT_MS)
                .build()
        )
    }

    fun cancelPaused() = manager.cancel(PAUSED_ID)

    fun showTimeLimit() {
        createChannel()
        manager.notify(
            TIME_LIMIT_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(TIME_LIMIT_TITLE)
                .setContentText(TIME_LIMIT_NOTIFICATION_MESSAGE)
                .setStyle(NotificationCompat.BigTextStyle().bigText(TIME_LIMIT_NOTIFICATION_MESSAGE))
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(openStudyingIntent())
                .setAutoCancel(true)
                .build()
        )
    }

    fun cancelTimeLimit() = manager.cancel(TIME_LIMIT_ID)

    /**
     * 표준 알림 버튼은 알림을 펼쳐야 아래쪽에 보이므로, 접힌 상태에서도 오른쪽에 버튼이 보이게 직접 만든 레이아웃을 쓴다.
     * 앱 이름·아이콘 등 나머지 모양은 시스템이 그린다 (DecoratedCustomViewStyle)
     */
    private fun timerBuilder(
        title: String,
        timeMs: Long,
        @DrawableRes buttonIcon: Int,
        buttonDescription: String,
        buttonIntent: PendingIntent
    ): NotificationCompat.Builder {
        val timeText = TimeFormatter.formatToDigitalClock(timeMs)
        val content = RemoteViews(context.packageName, R.layout.notification_studying_timer).apply {
            setTextViewText(R.id.notification_title, title)
            setTextViewText(R.id.notification_time, timeText)
            setImageViewResource(R.id.notification_button, buttonIcon)
            setContentDescription(R.id.notification_button, buttonDescription)
            setOnClickPendingIntent(R.id.notification_button, buttonIntent)
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            // 직접 만든 레이아웃을 쓰지 않는 곳(워치 등)에서도 내용이 보이도록 함께 넣는다
            .setContentTitle(title)
            .setContentText(timeText)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(content)
            .setCustomBigContentView(content)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openStudyingIntent())
            .setOnlyAlertOnce(true)
            .setSilent(true)
    }

    // 알림을 누르면 기존 MainActivity가 있으면 그대로 쓰고(onNewIntent), 없으면 새로 연다.
    // CLEAR_TOP: 앱에서 연 설정 화면이 위에 떠 있으면 그 화면을 닫고 돌아간다. 없으면 MainActivity가 하나 더 쌓인다
    // 어느 쪽이든 MainActivity가 ACTION_OPEN_STUDYING을 보고 학습 화면으로 보낸다
    // CLEAR_TASK는 추가하지 말 것 — 백스택이 초기화되어 진행 중인 학습 화면이 사라진다
    private fun openStudyingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_STUDYING)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, REQUEST_OPEN, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun serviceIntent(action: String) =
        Intent(context, StudyingTimerService::class.java).setAction(action)

    companion object {
        const val CHANNEL_ID = "studying_timer_channel"
        const val RUNNING_ID = 9001
        private const val TIME_LIMIT_ID = 9002
        private const val PAUSED_ID = 9003

        private const val REQUEST_OPEN = 0
        private const val REQUEST_PAUSE = 1
        private const val REQUEST_RESUME = 2
    }
}
