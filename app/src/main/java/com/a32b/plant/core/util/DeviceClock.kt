package com.a32b.plant.core.util

import android.os.SystemClock
import javax.inject.Inject

/** 기기 시계 — 테스트에서 바꿔 끼우려고 분리 */
interface DeviceClock {
    /** 기기에 설정된 현재 시각(ms). 사용자가 날짜를 바꾸면 함께 바뀐다 */
    fun wallClockMs(): Long

    /** 기기가 켜진 뒤 흐른 시간(ms, 잠든 시간 포함). 날짜를 바꿔도 영향을 받지 않는다 */
    fun elapsedMs(): Long
}

class SystemDeviceClock @Inject constructor() : DeviceClock {
    override fun wallClockMs(): Long = System.currentTimeMillis()
    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
}
