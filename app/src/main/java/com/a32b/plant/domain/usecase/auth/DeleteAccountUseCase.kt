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
 *
 * 서버 함수 호출이 실패하면 세션을 다시 시작하기 전에 서버가 어디까지 지웠는지 확인한다 (#904, [checkProgressAfterCallFailure]).
 * Auth 계정까지 지워졌으면 탈퇴 완료로, users/{uid}까지 지워지고 Auth 계정은 남았으면 [AppError.AccountDeletionIncomplete]로 실패하고
 * 세션을 끊어 둔 채 같은 화면에서 다시 시도하기를 기다린다.
 */
class DeleteAccountUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val studyingRepository: StudyingRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) {
    /**
     * [resumingIncomplete]: 앞선 호출이 [AppError.AccountDeletionIncomplete]로 실패한 뒤 같은 화면에서 다시 시도하면 true.
     * 이때는 유저 문서가 지워져 세션이 끊겨 있으므로 현재 유저를 확인하지 않고, 기기에 로그인된 계정으로 이어서 탈퇴한다.
     *
     * 현재 유저가 없거나([EnsureCurrentUserUseCase]가 만료를 알림), 이어서 다시 시도할 때 기기에 로그인 정보가 없거나([notifySessionExpired]가 만료를 알림),
     * 재인증·토큰 갱신·서버 함수 호출이 실패한 뒤 기기에 로그인 정보가 없으면
     * (다시 시작한 세션이나 [notifySessionExpired]가 만료를 알림) [AppError.UnknownUser]로 실패한다.
     * 어느 경우든 세션 만료 안내가 따로 나가므로 화면은 안내하지 않는다.
     */
    suspend operator fun invoke(googleIdToken: String, resumingIncomplete: Boolean = false): Result<Unit> {
        if (resumingIncomplete) return resumeIncompleteDeletion(googleIdToken)

        val user = when (val result = ensureCurrentUserUseCase()) {
            is Result.Success -> result.data
            is Result.Failure -> return result // UnknownUser — 세션 만료 이벤트 이미 발송됨
        }

        // 재인증·토큰 갱신이 계정 없음 등으로 실패하면 Firebase Auth SDK가 그 자리에서 스스로 로그아웃한다.
        // 세션이 살아 있으면 로그인 상태 구독(#842)이 이를 세션 만료로 받아 로그인 화면으로 보낼 수 있으므로
        // 재인증 전에 세션을 끊는다 (#902).
        // 서버가 users/{uid}를 지우는 동안 문서 구독이 문서 삭제를 세션 만료로 받는 것도 이 순서로 막는다.
        // 탈퇴가 끝나지 않으면(실패·취소) 세션을 다시 시작한다. 단, 서버에서 읽어 users/{uid}가 없다고 확인되면 다시 시작하지 않는다(확인하지 못하면 다시 시작한다).
        userRepository.endUserSession()
        var restoreSession = true
        try {
            when (val outcome = deleteOnServer(googleIdToken, user.uid)) {
                ServerDeletion.Deleted -> restoreSession = false
                ServerDeletion.UserDocumentDeleted -> {
                    // 세션을 다시 시작하면 문서 구독이 문서 없음을 받아 곧바로 세션 만료로 이어지므로
                    // 끊어 둔 채 다시 시도(resumingIncomplete = true)를 기다린다 (#904)
                    restoreSession = false
                    return Result.Failure(AppError.AccountDeletionIncomplete())
                }
                is ServerDeletion.Failed -> {
                    // 기기에 로그인 정보가 없다(재인증 전부터 없었거나, 처리 중에 로그아웃됨 — SDK가 스스로 로그아웃하는 경우 등). 아래 finally에서 다시 시작한 세션의
                    // 로그인 상태 구독이 곧바로 세션 만료로 안내하므로, 실패 안내가 겹치지 않게 UnknownUser로 돌려준다.
                    if (authRepository.currentUid() == null) return Result.Failure(AppError.UnknownUser())
                    return Result.Failure(outcome.error)
                }
            }
        } finally {
            if (restoreSession) userRepository.startUserSession(user)
        }

        return finishLocally()
    }

    /**
     * users/{uid}까지 지워지고 Auth 계정은 남은 탈퇴를 이어서 다시 시도한다 (#904). 세션은 다시 시작하지 않는다(유저 문서가 없어 곧바로 만료되므로).
     * 다시 실패해도 users/{uid}는 이미 없으므로 화면은 계속 다시 시도할 수 있다.
     */
    private suspend fun resumeIncompleteDeletion(googleIdToken: String): Result<Unit> {
        // 앞선 시도에서 끊어 둔 세션이다. 그 사이 다시 시작됐더라도 재인증 전에 끊는다 (SDK 로그아웃을 세션 만료로 받지 않게)
        userRepository.endUserSession()
        val uid = authRepository.currentUid() ?: return notifySessionExpired()
        return when (val outcome = deleteOnServer(googleIdToken, uid)) {
            ServerDeletion.Deleted -> finishLocally()
            ServerDeletion.UserDocumentDeleted -> Result.Failure(AppError.AccountDeletionIncomplete())
            // 세션이 끊겨 있어 로그인 상태 구독이 없으므로, 로그인 정보가 사라졌으면 여기서 만료를 알린다
            is ServerDeletion.Failed ->
                if (authRepository.currentUid() == null) notifySessionExpired() else Result.Failure(outcome.error)
        }
    }

    /** 세션이 끊긴 상태에서 기기 로그인 정보가 없을 때 세션 만료 안내를 보내고 [AppError.UnknownUser]로 실패한다. */
    private fun notifySessionExpired(): Result<Unit> {
        // 세션을 끊어 현재 유저가 없으므로 EnsureCurrentUserUseCase가 세션 만료 이벤트를 보낸다
        ensureCurrentUserUseCase()
        return Result.Failure(AppError.UnknownUser())
    }

    /**
     * 재인증 → 토큰 갱신 → 서버 함수 호출. 서버 함수가 성공했거나, 재인증·토큰 갱신이 계정 없음으로 실패하면
     * (Auth 계정이 없으면 서버에서 탈퇴가 끝난 것으로 본다) [ServerDeletion.Deleted]를 돌려준다.
     * 서버 함수 호출이 실패하면 [checkProgressAfterCallFailure]로 서버가 어디까지 지웠는지 확인한다.
     */
    private suspend fun deleteOnServer(googleIdToken: String, uid: String): ServerDeletion {
        val reauthResult = authRepository.reauthenticateWithGoogle(googleIdToken)
        if (reauthResult is Result.Failure) {
            // 이전 요청에서 서버가 Auth 계정까지 지웠는데 응답만 받지 못한 경우 → 탈퇴 완료로 처리
            if (reauthResult.error is AppError.AccountNotFound) return ServerDeletion.Deleted
            if (isAccountAlreadyDeleted(reauthResult.error)) return ServerDeletion.Deleted
            return ServerDeletion.Failed(reauthResult.error)
        }

        // 서버는 최근에 재인증했는지(토큰의 auth_time)를 확인한다.
        // 재인증 직후에도 기존 토큰이 그대로 쓰일 수 있으므로 새 토큰을 받은 뒤 호출한다.
        val refreshResult = authRepository.refreshIdToken()
        if (refreshResult is Result.Failure) {
            if (refreshResult.error is AppError.AccountNotFound) return ServerDeletion.Deleted
            return ServerDeletion.Failed(refreshResult.error)
        }

        return when (val callResult = authRepository.deleteAccount()) {
            is Result.Success -> ServerDeletion.Deleted
            is Result.Failure -> checkProgressAfterCallFailure(uid, callResult.error)
        }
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

    /**
     * 서버 함수 호출이 실패했을 때 서버가 어디까지 지웠는지 확인한다 (#904).
     * 응답을 받지 못했어도 서버는 끝까지 지웠거나, users/{uid}를 지운 뒤 다음 단계에서 멈췄을 수 있다
     * (서버 순서: 데이터 → 닉네임 → users/{uid} → 남의 차단 목록 속 나 → Auth 계정, functions/accountDeletion.js).
     * - 토큰 갱신이 계정 없음 → Auth 계정까지 지워짐 → [ServerDeletion.Deleted]
     * - 계정은 있고 서버에서 읽은 유저 문서가 없음 → users/{uid}까지 지운 뒤 멈춤 → [ServerDeletion.UserDocumentDeleted]
     * - 그 외(유저 문서가 있음, 확인 실패, 서버가 아니라 캐시에서 읽음) → 원래 호출 오류로 [ServerDeletion.Failed]
     */
    private suspend fun checkProgressAfterCallFailure(uid: String, callError: AppError): ServerDeletion {
        // SDK가 이미 로그아웃했으면 토큰 갱신·문서 읽기를 할 수 없다
        if (authRepository.currentUid() == null) return ServerDeletion.Failed(callError)
        val probe = authRepository.refreshIdToken()
        if (probe is Result.Failure) {
            return if (probe.error is AppError.AccountNotFound) ServerDeletion.Deleted else ServerDeletion.Failed(callError)
        }
        val snapshot = userRepository.getUserPreferringServer(uid)
        val userDocumentDeleted = snapshot is Result.Success && snapshot.data.isFromServer && snapshot.data.user == null
        return if (userDocumentDeleted) ServerDeletion.UserDocumentDeleted else ServerDeletion.Failed(callError)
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

    /** 서버 탈퇴를 시도한 결과 */
    private sealed interface ServerDeletion {
        /** Auth 계정까지 지워짐 (서버 함수 성공, 또는 재인증·토큰 갱신이나 호출 실패 뒤 확인에서 계정 없음) */
        data object Deleted : ServerDeletion
        /** users/{uid}는 지워졌고 Auth 계정은 남음 — 다시 호출하면 남은 단계를 이어서 처리한다 */
        data object UserDocumentDeleted : ServerDeletion
        /** 재인증·토큰 갱신이 실패해 서버 함수를 부르지 않았거나, 서버가 users/{uid}를 지우기 전에 멈췄거나, 어디까지 지웠는지 알 수 없음 */
        data class Failed(val error: AppError) : ServerDeletion
    }
}
