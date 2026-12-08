package com.a32b.plant.domain.usecase.auth

import com.a32b.plant.core.util.SessionTokenGenerator
import com.a32b.plant.di.CurrentUser
import com.a32b.plant.di.UserModel
import com.a32b.plant.domain.model.AutoLoginResult
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredReason
import javax.inject.Inject

class CheckAutoLoginUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val signOutUseCase: SignOutUseCase
) {
    suspend operator fun invoke(): Result<AutoLoginResult> {
        // 앱 화면이 없는 동안(Activity만 종료되고 프로세스는 살아 있음) 이전 세션이 만료를 감지했다면
        // 먼저 감지한 쪽을 우선해 로그아웃한다. 새 토큰을 쓰면 그사이 로그인한 다른 기기가 로그아웃되기 때문 (#509)
        takeExpiredSession()?.let { return Result.Success(it) }

        val uid = authRepository.currentUid()
            ?: return Result.Success(AutoLoginResult.NotLoggedIn)

        val getUserResult = userRepository.getUserPreferringServer(uid)

        // 유저 조회(서버 대기 제한 2초) 동안에도 이전 리스너는 살아 있으므로, 그사이 감지된 만료가 있는지 한 번 더 확인한다.
        // 조회 실패 반환, 유저 문서 없음 처리, 토큰 저장보다 먼저 확인해야 다른 기기를 로그아웃시키거나 안내를 빠뜨리지 않는다.
        // 이 확인 뒤 토큰 저장이 끝날 때까지(대기 제한 1.5초) 감지되는 경우는 막지 못한다.
        // 토큰을 쓰는 분기라면 홈으로 들어간 뒤 남아 있던 이벤트로 로그아웃된다.
        // 유저 문서가 없는 분기는 그대로 로그인 화면으로 가고, 안내는 다음 자동 로그인 때 뜬다.
        takeExpiredSession()?.let { return Result.Success(it) }

        if (getUserResult is Result.Failure) return getUserResult
        val snapshot = (getUserResult as Result.Success).data
        val user = snapshot.user

        // 세션은 있는데 Firestore 프로필이 없거나, 닉네임 미설정 상태면 로그인 화면으로 되돌린다.
        if (user == null || user.isFirstLogin == true) {
            // 캐시는 오래된 값일 수 있으므로 서버 응답을 확인한 경우에만 로그아웃한다.
            // Activity만 종료되고 남아 있던 이전 세션 구독이 이 로그아웃을 세션 만료로 받지 않도록
            // 구독을 먼저 끊는 signOutUseCase()로 로그아웃한다 (#842)
            if (snapshot.isFromServer) signOutUseCase()
            return Result.Success(AutoLoginResult.NotLoggedIn)
        }

        val activeToken = if (snapshot.isFromServer) {
            val token = SessionTokenGenerator.generate()
            val tokenResult = userRepository.updateSessionToken(uid, token)
            // 실패해도 로그인 허용. 토큰이 저장되지 않았으므로 해당 세션은 중복 로그인 감지 비활성.
            if (tokenResult is Result.Success) token else null
        } else {
            // 오프라인에서 새 토큰을 쓰면 큐에 남았다가 온라인 복귀 후 다른 기기를 로그아웃시킨다.
            // 기존 토큰을 유지하면 쓰기 없이도, 그사이 다른 기기가 로그인했는지 복귀 후 감지할 수 있다.
            user.activeSessionToken
        }

        userRepository.startUserSession(user.copy(activeSessionToken = activeToken))
        // TODO: CurrentUser 전역 싱글톤 제거 대상.
        //  아직 CurrentUser를 직접 읽는 화면이 남아 있어 과도기 동안 함께 세팅한다.
        //  모든 화면이 UserRepository로 전환되면 이 줄과 di/CurrentUser.kt를 함께 삭제할 것.
        CurrentUser.set(UserModel(uid, user.nickname, user.profileImg))

        return Result.Success(AutoLoginResult.LoggedIn(uid, user))
    }

    /** 남아 있는 세션 만료 사유가 있으면 로그아웃하고 결과를 돌려준다. 없으면 null */
    private fun takeExpiredSession(): AutoLoginResult.SessionExpired? {
        val reason: SessionExpiredReason = userRepository.takeExpiredSessionReason() ?: return null
        signOutUseCase()
        return AutoLoginResult.SessionExpired(reason)
    }
}
