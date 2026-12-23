package com.a32b.plant.presentation.pot.viewmodel

import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.repository.PotRepository
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.type.PotSortType
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.util.sortedByType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PotListViewModel @Inject constructor(
    private val getPotListUseCase: GetPotListUseCase,
    private val potRepository: PotRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) : BaseViewModel() {


    // 전체 화분 리스트
    private val _pots = MutableStateFlow<List<Pot>>(emptyList())
    val pots = _pots.asStateFlow()

    // 목록을 한 번도 받지 못하고 실패함 (#873). 빈 목록과 구분해 실패 안내 + 다시 시도를 보여 준다
    private val _isLoadFailed = MutableStateFlow(false)
    val isLoadFailed = _isLoadFailed.asStateFlow()

    // 정렬 — 기기에 저장된 값을 loadData()에서 읽어 덮어쓴다 (#803)
    private val _sortType = MutableStateFlow(PotSortType.DEFAULT)
    val sortType: StateFlow<PotSortType> = _sortType.asStateFlow()

    fun setSortType(sortType: PotSortType) {
        if (_sortType.value == sortType) return
        _sortType.value = sortType
        // 저장에 실패해도 이 화면에 있는 동안은 고른 정렬을 그대로 보여 준다
        // (다른 탭에 갔다 오면 마지막으로 저장된 값, 없거나 읽지 못하면 "생성일"로 돌아감. 토스트 없음, 로그는 Repository에서)
        viewModelScope.launch { potRepository.saveSortType(sortType) }
    }

    // 공부 중인 화분 리스트
   val studyingPots: StateFlow<List<Pot>> = combine(_pots, _sortType) { pots, sortType ->
       pots.filter { !it.isCompleted }.sortedByType(sortType)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // 공부 완료된 화분 리스트
    val completedPots: StateFlow<List<Pot>> = combine(_pots, _sortType) { pots, sortType ->
        pots.filter { it.isCompleted }.sortedByType(sortType)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )


    init {
        loadData()
    }

    private fun loadData() {
        viewModelScope.launch {
            // 저장된 정렬을 목록보다 먼저 읽는다 — 로딩(LoadableScreen)이 풀릴 때 "생성일" 순서가 잠깐 보이지 않게 (#803)
            // 읽기에 실패하면 기본값("생성일") 그대로
            potRepository.readSortType().onSuccess { _sortType.value = it }

            safeRunCatching {
                ensureCurrentUserUseCase { user ->
                    val uid = user.uid

                    var received = false
                    getPotListUseCase(uid).collect { result ->
                        result.onSuccess { allPots ->
                            received = true
                            _pots.value = allPots
                            loaded() // BaseViewModel: 최초 방출 시 LoadableScreen 해제 (#384)
                        }
                    }
                    // 받은 뒤 끊겼으면 받은 목록을 그대로 둔다 (#873)
                    _isLoadFailed.value = !received
                }
            }
            // 세션 만료(유저 없음)나 구독 실패로 끝난 경우에도 로딩 해제
            loaded()
        }
    }

    /** 실패 안내의 "다시 시도" (#873). 결과가 올 때까지 첫 로딩과 같은 로딩 화면을 보여 준다 */
    fun retry() {
        if (!_isLoadFailed.value) return
        _isLoadFailed.value = false
        _isLoading.value = true
        loadData()
    }
}