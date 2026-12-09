package com.a32b.plant.presentation.mypage.viewmodel

import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.LegalUrls
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed class TermsAndPoliciesEvent {
    data class OpenUrl(val url: String) : TermsAndPoliciesEvent()
}

@HiltViewModel
class TermsAndPoliciesViewModel @Inject constructor() : BaseViewModel() {
    private val _eventChannel = Channel<TermsAndPoliciesEvent>(Channel.BUFFERED)
    val events = _eventChannel.receiveAsFlow()

    fun onTermsOfServiceClick() {
        viewModelScope.launch {
            _eventChannel.send(TermsAndPoliciesEvent.OpenUrl(LegalUrls.TERMS_OF_SERVICE))
        }
    }

    fun onPrivacyPolicyClick() {
        viewModelScope.launch {
            _eventChannel.send(TermsAndPoliciesEvent.OpenUrl(LegalUrls.PRIVACY_POLICY))
        }
    }
}
