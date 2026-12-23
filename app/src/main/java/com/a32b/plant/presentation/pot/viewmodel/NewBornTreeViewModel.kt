package com.a32b.plant.presentation.pot.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.NETWORK_SLOW_MESSAGE
import com.a32b.plant.di.CurrentUser
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.model.TagCategory
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.usecase.pot.ObserveSelectablePotTypesUseCase
import com.a32b.plant.domain.util.PotNameRule
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val POT_CREATED_MESSAGE = "화분을 만들었어요."

sealed class NewBornTreeEvent {
    data class ShowToast(val message: String) : NewBornTreeEvent()

    /** 화분을 만들었으니 [notice]를 보여 주고 화면을 닫는다 */
    data class Created(val notice: String) : NewBornTreeEvent()
}

@HiltViewModel
class NewBornTreeViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val potRepository: PotRepository,
    observeSelectablePotTypesUseCase: ObserveSelectablePotTypesUseCase,
) : BaseViewModel() {

    private val currentUid: String get() = CurrentUser.uid

    //1. 고를 수 있는 태그: 대분류 10개 (#893). Firestore Tags를 읽지 않는다
    val tags: List<Tag> = TagCategory.ALL

    //2. 상태 관리 -> 로딩, 성공 등
    private val _isUploading = MutableStateFlow(false)
    val isUploading = _isUploading.asStateFlow()

    // 실패 안내는 같은 문구가 이어져도 매번 한 번씩만 보여야 해서 StateFlow가 아닌 Channel로 보낸다 (#1005)
    // 완료도 Channel로 보내, 저장을 기다리는 동안 화면이 회전해도 새로 만들어진 화면이 받아서 닫는다 (#613)
    private val _event = Channel<NewBornTreeEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    //3. 화분 종류 (#889): 기본 + 산 종류 중에서 고른다
    val selectablePotTypes: StateFlow<List<PotType>> = observeSelectablePotTypesUseCase()
        .stateIn(viewModelScope, SharingStarted.Eagerly, listOf(PotType.DEFAULT))

    // 화면이 저장해 두는 태그·이름처럼, 앱이 종료됐다가 복원돼도 고른 종류가 남게 id를 저장한다 (#613)
    private val pickedPotTypeId = savedStateHandle.getStateFlow<String?>(KEY_POT_TYPE_ID, null)

    /** 고른 종류. 고를 수 있는 목록에서 빠지면(목록 갱신 등) 기본 종류로 돌아간다 */
    val selectedPotType: StateFlow<PotType> = combine(pickedPotTypeId, selectablePotTypes) { pickedId, selectable ->
        val picked = PotType.fromId(pickedId)
        if (picked in selectable) picked else PotType.DEFAULT
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PotType.DEFAULT)

    fun selectPotType(type: PotType) {
        // 저장 중에는 바꾸지 않는다 (저장에 쓴 종류와 화면이 달라지지 않게)
        if (_isUploading.value) return
        savedStateHandle[KEY_POT_TYPE_ID] = type.id
    }

    init {
        // 태그를 코드에서 바로 쓰므로 기다릴 것이 없다 (예전에는 Tags 첫 방출 때 해제, #384)
        loaded()
    }

    /**
     * DB -> 새 화분 생성.
     * 성공하면 [NewBornTreeEvent.Created]로 화면을 닫으면서 보여줄 안내 문구를 보낸다: 저장됐으면 완료 안내(#1001), 오프라인이면 네트워크 안내만.
     * 오프라인(Pending)이어도 기기 캐시에 이미 반영됐으므로 화면을 닫는다 — 같은 화면에서 다시 누를 수 없게 하기 위함 (#640)
     */
    fun createPot(tag: Tag, name: String){
        // 저장 중 연타 무시 (#672). 화면 버튼의 enabled는 화면이 다시 그려져야 반영되므로 ViewModel에서도 막는다
        if (_isUploading.value) return
        if(currentUid.isEmpty()){
            sendToast("사용자 정보가 없어요. 다시 로그인해주세요.")
            return
        }
        _isUploading.value = true
        viewModelScope.launch {
            // 이름 변경과 같은 규칙으로 앞뒤 공백을 지운 뒤 저장 (#563)
            val result = potRepository.addPot(currentUid, tag, PotNameRule.normalize(name), selectedPotType.value)
            _isUploading.value = false

            result.onSuccess { saveResult ->
                _event.send(NewBornTreeEvent.Created(if (saveResult == SaveResult.Pending) NETWORK_SLOW_MESSAGE else POT_CREATED_MESSAGE))
            }
                .onFailure { exception ->
                    val msg = exception.message ?: "화분 생성에 실패했어요. 다시 시도해주세요"
                    sendToast(msg)
                }
        }
    }

    private fun sendToast(message: String) {
        viewModelScope.launch { _event.send(NewBornTreeEvent.ShowToast(message)) }
    }

    private companion object {
        const val KEY_POT_TYPE_ID = "newBornTreePotTypeId"
    }
}