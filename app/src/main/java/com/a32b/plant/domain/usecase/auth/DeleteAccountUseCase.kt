package com.a32b.plant.domain.usecase.auth

import com.a32b.plant.di.CurrentUser
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.repository.AuthRepository
import com.a32b.plant.domain.repository.StudyingRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import javax.inject.Inject

/**
 * 회원탈퇴. Screen이 Credential Manager로 받은 Google idToken으로 재인증한 뒤 탈퇴한다.
 * 데이터·닉네임·Auth 계정 삭제는 서버 함수(deleteAccount)가 처리하고, 앱은 재인증·함수 호출과 로컬 정리만 한다 (#457).
 *
 * 이전 탈퇴 요청이 서버에서 끝났는데 응답만 받지 못한 뒤 다시 시도하면 재인증이나 토큰 갱신이 실패한다.
 * 재인증이 받는 오류는 확인하지 못해, 계정 없음이 아니면 토큰 갱신으로 계정이 지워졌는지 확인한다
 * (확인하지 않는 경우는 [isAccountAlreadyDeleted] 참고).
 * Auth 계정이 없으면(서버 함수는 Auth 계정을 마지막에 지우므로) 서버에서 탈퇴가 끝난 것으로 보고 탈퇴 완료로 처리한다 (#902).
 */
class DeleteAccountUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val studyingRepository: StudyingRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) {
    /**
     * 현재 유저가 없거나([EnsureCurrentUserUseCase]가 만료를 알림), 재인증·토큰 갱신·서버 함수 호출이 실패한 뒤 기기에 로그인 정보가 없으면
     * (다시 시작한 세션이 만료를 알림) [AppError.UnknownUser]로 실패한다.
     * 어느 쪽이든 세션 만료 안내가 따로 나가므로 화면은 안내하지 않는다.
     */
    suspend operator fun invoke(googleIdToken: String): Result<Unit> {
        val user = when (val result = ensureCurrentUserUseCase()) {
            is Result.Success -> result.data
            is Result.Failure -> return result // UnknownUser — 세션 만료 이벤트 이미 발송됨
        }

        // 재인증·토큰 갱신이 계정 없음 등으로 실패하면 Firebase Auth SDK가 그 자리에서 스스로 로그아웃한다.
        // 세션이 살아 있으면 로그인 상태 구독(#842)이 이를 세션 만료로 받아 로그인 화면으로 보낼 수 있으므로
        // 재인증 전에 세션을 끊는다 (#902).
        // 서버가 users/{uid}를 지우는 동안 문서 구독이 문서 삭제를 세션 만료로 받는 것도 이 순서로 막는다.
        // 탈퇴가 끝나지 않으면(실패·취소) 세션을 다시 시작한다.
        userRepository.endUserSession()
        var deleted = false
        try {
            val deleteResult = deleteOnServer(googleIdToken)
            if (deleteResult is Result.Failure) {
                // 기기에 로그인 정보가 없다(재인증 전부터 없었거나, 처리 중에 로그아웃됨 — SDK가 스스로 로그아웃하는 경우 등). 아래 finally에서 다시 시작한 세션의
                // 로그인 상태 구독이 곧바로 세션 만료로 안내하므로, 실패 안내가 겹치지 않게 UnknownUser로 돌려준다.
                if (authRepository.currentUid() == null) return Result.Failure(AppError.UnknownUser())
                return deleteResult
            }
            deleted = true
        } finally {
            // 서버가 users/{uid}까지 지운 뒤 실패했다면, 다시 시작한 구독이 문서 없음을 받아
            // 세션 만료(로그인 화면)로 이어진다.
            if (!deleted) userRepository.startUserSession(user)
        }

        return finishLocally()
    }

    /**
     * 재인증 → 토큰 갱신 → 서버 함수 호출. 서버 함수가 성공했거나, 재인증·토큰 갱신이 계정 없음으로 실패하면
     * (Auth 계정이 없으면 서버에서 탈퇴가 끝난 것으로 본다) 성공을 돌려준다.
     */
    private suspend fun deleteOnServer(googleIdToken: String): Result<Unit> {
        val reauthResult = authRepository.reauthenticateWithGoogle(googleIdToken)
        if (reauthResult is Result.Failure) {
            // 이전 요청에서 서버가 Auth 계정까지 지웠는데 응답만 받지 못한 경우 → 탈퇴 완료로 처리
            if (reauthResult.error is AppError.AccountNotFound) return Result.Success(Unit)
            if (isAccountAlreadyDeleted(reauthResult.error)) return Result.Success(Unit)
            return reauthResult
        }

        // 서버는 최근에 재인증했는지(토큰의 auth_time)를 확인한다.
        // 재인증 직후에도 기존 토큰이 그대로 쓰일 수 있으므로 새 토큰을 받은 뒤 호출한다.
        val refreshResult = authRepository.refreshIdToken()
        if (refreshResult is Result.Failure) {
            if (refreshResult.error is AppError.AccountNotFound) return Result.Success(Unit)
            return refreshResult
        }

        return authRepository.deleteAccount()
    }

    /**
     * 재인증이 계정 없음이 아닌 오류로 실패했을 때 서버에서 Auth 계정이 이미 지워졌는지 토큰 갱신으로 확인한다.
     * 계정이 지워진 Google 계정으로 재인증하면 어떤 오류를 받는지 확인하지 못해, 오류 종류와 관계없이 확인한다 (#902).
     * 네트워크 오류면 토큰 갱신도 실패할 가능성이 높아 확인하지 않는다. SDK가 이미 로그아웃했으면 토큰을 갱신할 수 없으므로 확인하지 않는다.
     */
    private suspend fun isAccountAlreadyDeleted(reauthError: AppError): Boolean {
        if (reauthError is AppError.Network) return false
        if (authRepository.currentUid() == null) return false
        val probe = authRepository.refreshIdToken()
        return probe is Result.Failure && probe.error is AppError.AccountNotFound
    }

    /** 서버에서 탈퇴가 끝난 뒤 기기에 남은 로그인 정보와 설정을 정리한다. */
    private suspend fun finishLocally(): Result<Unit> {
        userRepository.endUserSession()
        // TODO: CurrentUser 전역 싱글톤 제거 대상.
        //  아직 CurrentUser를 직접 읽는 화면이 남아 있어 과도기 동안 함께 초기화한다.
        //  모든 화면이 UserRepository로 전환되면 이 줄과 di/CurrentUser.kt를 함께 삭제할 것.
        CurrentUser.clear()
        // 서버에서 Auth 계정을 지워도 기기에는 로그인 상태가 남아 있으므로 직접 로그아웃한다.
        authRepository.signOut()

        // 저장 실패는 Repository에서 로그를 남기며, 완료된 회원탈퇴 결과는 유지한다.
        userRepository.updateDarkMode(false)
        studyingRepository.clearLocalSession()

        return Result.Success(Unit)
    }
}
