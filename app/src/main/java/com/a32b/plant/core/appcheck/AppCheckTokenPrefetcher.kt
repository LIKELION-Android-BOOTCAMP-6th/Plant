package com.a32b.plant.core.appcheck

import com.google.firebase.appcheck.FirebaseAppCheck
import javax.inject.Inject

/** 서버 함수를 부르기 전에 App Check 토큰을 미리 받아 둔다 (#882) */
fun interface AppCheckTokenPrefetcher {
    fun prefetch()
}

class FirebaseAppCheckTokenPrefetcher @Inject constructor() : AppCheckTokenPrefetcher {
    // forceRefresh = false: 유효한 토큰이 있으면 새로 발급하지 않는다
    // 결과는 기다리지 않고, 실패해도 화면에 알리지 않는다. 발급 실패 기록은 AppCheckTokenObserver가 남긴다
    override fun prefetch() {
        FirebaseAppCheck.getInstance().getAppCheckToken(false)
    }
}
