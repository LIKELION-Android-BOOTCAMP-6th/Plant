package com.a32b.plant.presentation.studying.session

/**
 * 타이머 서비스와 알림에 보내는 명령 (#883)
 * [StudySessionController]가 Android에 의존하지 않고 단위 테스트할 수 있도록 분리한다. 구현은 StudyingTimerLauncherImpl
 */
interface StudyingTimerLauncher {
    /** 타이머 서비스를 포그라운드로 시작한다 (앱 화면이 보일 때만 부른다) */
    fun start()

    /** 돌고 있는 서비스가 지금 세션 상태를 다시 보게 한다 — 타이머가 돌지 않으면 서비스가 스스로 멈춘다 */
    fun sync()

    /** 일시정지 알림(재생 버튼)을 띄운다 */
    fun showPaused(timeMs: Long)

    /** 24시간 도달 안내 알림을 띄운다 (#623) */
    fun showTimeLimit()

    fun cancelTimeLimit()

    /** 일시정지 알림과 24시간 도달 안내를 지운다. 도는 중 알림은 서비스가 멈추면서 지운다 */
    fun cancelAll()
}
