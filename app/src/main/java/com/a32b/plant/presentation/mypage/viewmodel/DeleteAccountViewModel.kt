package com.a32b.plant.presentation.mypage.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.usecase.auth.DeleteAccountUseCase
import com.a32b.plant.presentation.studying.session.StudySessionController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DeleteAccountUiState(
    val isLoading: Boolean = false,
    // 화면이 회전해도 확인 단계가 유지되게 ViewModel에 둔다 (#613)
    val confirmStep: DeleteConfirmStep? = null
)

/** 탈퇴 확인 창 단계 */
enum class DeleteConfirmStep { FIRST, SECOND }

sealed class DeleteAccountEvent {
    data class ShowToast(val message: String) : DeleteAccountEvent()
    object NavigateToSignIn : DeleteAccountEvent()
    object RequestGoogleReauth : DeleteAccountEvent()
    object OpenGoogleAccountSettings : DeleteAccountEvent()
}

@HiltViewModel
class DeleteAccountViewModel @Inject constructor(
    private val deleteAccountUseCase: DeleteAccountUseCase,
    private val studySessionController: StudySessionController
) : ViewModel() {

    private val _uiState = MutableStateFlow(DeleteAccountUiState())
    val uiState = _uiState.asStateFlow()

    private val _eventChannel = Channel<DeleteAccountEvent>(Channel.BUFFERED)
    val events = _eventChannel.receiveAsFlow()

    // 서버가 users/{uid}를 지운 뒤 멈춰 세션이 끊긴 상태. 이후 시도는 현재 유저 확인 없이 남은 단계를 이어서 처리한다 (#904).
    // 다시 시도가 실패해도 users/{uid}는 이미 지워진 뒤이므로, 한 번 켜지면 이 ViewModel이 끝날 때까지 유지한다
    private var isDeletionIncomplete = false

    fun openDeleteConfirm() {
        _uiState.update { it.copy(confirmStep = DeleteConfirmStep.FIRST) }
    }

    fun dismissDeleteConfirm() {
        _uiState.update { it.copy(confirmStep = null) }
    }

    /** 확인 창의 확인 버튼: 1차면 2차로 넘어가고, 2차면 창을 닫고 탈퇴를 시작한다 */
    fun onDeleteConfirmClick() {
        when (_uiState.value.confirmStep) {
            DeleteConfirmStep.FIRST -> _uiState.update { it.copy(confirmStep = DeleteConfirmStep.SECOND) }
            DeleteConfirmStep.SECOND -> {
                dismissDeleteConfirm()
                requestDeleteAccount()
            }
            null -> Unit
        }
    }

    /** 2단계 확인 완료 후 Google 재인증 요청 */
    fun requestDeleteAccount() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            _eventChannel.send(DeleteAccountEvent.RequestGoogleReauth)
        }
    }

    fun cancelLoading() {
        _uiState.update { it.copy(isLoading = false) }
    }

    fun openGoogleAccountSettings() {
        viewModelScope.launch {
            _eventChannel.send(DeleteAccountEvent.OpenGoogleAccountSettings)
        }
    }

    /**
     * 구글 유저: idToken으로 재인증 후 삭제 (idToken은 Screen에서 Credential Manager로 획득).
     * 재인증은 UseCase가 세션 구독을 끊은 뒤 한다 (#902).
     */
    fun reauthenticateWithGoogleAndDelete(idToken: String) {
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            // 탈퇴하는 동안 타이머가 "공부 중" 표시를 다시 쓰지 않게 먼저 정리한다. 탈퇴에 실패하면 홈 복구 창에서 이어서 처리한다 (#883)
            studySessionController.closeKeepingBackup()
            deleteAccountUseCase(idToken, resumingIncomplete = isDeletionIncomplete)
                .onSuccess {
                    _uiState.update { it.copy(isLoading = false) }
                    _eventChannel.send(DeleteAccountEvent.ShowToast("회원 탈퇴가 완료되었어요."))
                    _eventChannel.send(DeleteAccountEvent.NavigateToSignIn)
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isLoading = false) }
                    if (error is AppError.AccountDeletionIncomplete) isDeletionIncomplete = true
                    // UnknownUser는 세션 만료 안내가 따로 나가므로 토스트를 띄우지 않는다
                    if (error !is AppError.UnknownUser) {
                        _eventChannel.send(DeleteAccountEvent.ShowToast(error.message))
                    }
                }
        }
    }
}
