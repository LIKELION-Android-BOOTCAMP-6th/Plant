package com.a32b.plant.domain.model

import com.a32b.plant.domain.session.SessionExpiredReason

data class SignInResult(
    val uid: String,
    val nickname: String,
    val isFirstLogin: Boolean
)

sealed class AutoLoginResult {
    data class LoggedIn(val uid: String, val user: User) : AutoLoginResult()
    object NotLoggedIn : AutoLoginResult()
    /**
     * 세션 만료로 로그아웃한 경우. 로그인 화면에서 사유를 안내한다.
     * 앱 화면이 없는 동안 이전 세션이 만료를 감지한 경우(#509)와, 세션을 시작하기 전에 SDK가 스스로 로그아웃한 경우(#842)다.
     */
    data class SessionExpired(val reason: SessionExpiredReason) : AutoLoginResult()
}
