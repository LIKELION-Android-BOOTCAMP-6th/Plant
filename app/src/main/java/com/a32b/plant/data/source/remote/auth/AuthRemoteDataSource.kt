package com.a32b.plant.data.source.remote.auth

import kotlinx.coroutines.flow.Flow

interface AuthRemoteDataSource {

    fun currentUid(): String?
    fun currentEmail(): String?
    fun hasSession(): Boolean
    fun getSignInProvider(): String?

    /**
     * 기기의 로그인 uid를 구독한다. 구독을 시작하면 현재 값을 먼저 보내고, 로그인·로그아웃할 때마다 보낸다.
     * 로그아웃 상태면 null. 서버에서 계정이 삭제돼 SDK가 스스로 로그아웃한 경우에도 null이 온다 (#842).
     */
    fun observeAuthUid(): Flow<String?>

    suspend fun signInWithGoogle(idToken: String): String
    suspend fun reauthenticateWithGoogle(idToken: String)
    /** ID 토큰을 서버에서 새로 받는다. 재인증 직후 새 auth_time을 토큰에 반영할 때 사용한다. */
    suspend fun refreshIdToken()
    /** 회원탈퇴 함수(deleteAccount)를 호출한다. 데이터·닉네임·Auth 계정 삭제는 서버가 처리한다. */
    suspend fun deleteAccount()
    fun signOut()
}
