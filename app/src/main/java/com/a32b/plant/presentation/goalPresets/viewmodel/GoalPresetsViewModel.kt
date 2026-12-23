package com.a32b.plant.presentation.goalPresets.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.a32b.plant.core.base.BaseViewModel
import com.a32b.plant.core.util.NETWORK_SLOW_MESSAGE
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.SaveResult
import com.a32b.plant.domain.result.getOrNull
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.usecase.pot.GetPotListUseCase
import com.a32b.plant.domain.usecase.pot.UpdatePotGoalPresetsUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.util.GoalPresetRule
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 목표 입력 창. [original]: 수정 중인 저장된 목표 (새로 추가하는 중이면 null) */
data class GoalPresetEditor(val original: String?, val text: String) {
    val isEditing: Boolean get() = original != null
}

data class GoalPresetsUiState(
    // 저장·삭제 중: 입력 창의 버튼을 막는다 (처음 불러오는 중은 BaseViewModel.isLoading)
    val isLoading: Boolean = false,
    // null이면 화분을 불러오지 못했거나 화분이 없음
    val presets: List<String>? = null,
    // 완료된 화분은 보안 규칙이 변경을 거부하므로 보기만 한다 (보는 중에 다른 기기에서 완료한 경우)
    val isReadOnly: Boolean = false,
    val editor: GoalPresetEditor? = null,
    val isDiscardConfirmShown: Boolean = false
)

sealed class GoalPresetsEvent {
    data class ShowToast(val message: String) : GoalPresetsEvent()
}

internal const val GOAL_PRESET_LIMIT_MESSAGE = "자주 쓰는 목표는 ${GoalPresetRule.MAX_COUNT}개까지 저장할 수 있어요."
internal const val GOAL_PRESET_SAVED_MESSAGE = "목표를 저장했어요."
internal const val GOAL_PRESET_DELETED_MESSAGE = "목표를 삭제했어요."
internal const val GOAL_PRESET_EMPTY_MESSAGE = "목표를 입력해 주세요."
internal const val GOAL_PRESET_DUPLICATE_MESSAGE = "이미 저장한 목표예요."
internal const val GOAL_PRESET_READ_ONLY_MESSAGE = "완료한 화분의 목표는 바꿀 수 없어요."
internal const val GOAL_PRESET_POT_MISSING_MESSAGE = "화분 정보를 불러오지 못했어요."

/**
 * 화분별 자주 쓰는 목표 작성 (#895)
 * - 목록은 화분 구독 값으로만 그린다. 저장하면 기기 캐시에 먼저 반영돼 목록이 바로 바뀌고,
 *   서버가 거부하면 원래대로 돌아온다 (화면에서 따로 더하거나 되돌리지 않음)
 */
@HiltViewModel
class GoalPresetsViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val getPotListUseCase: GetPotListUseCase,
    private val updatePotGoalPresetsUseCase: UpdatePotGoalPresetsUseCase,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) : BaseViewModel() {

    // Routes.GoalPresets.potId
    private val potId: String = savedStateHandle["potId"] ?: ""

    private val _uiState = MutableStateFlow(GoalPresetsUiState(editor = restoreEditor()))
    val uiState = _uiState.asStateFlow()

    private val _event = Channel<GoalPresetsEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    init {
        observePresets()
    }

    private fun observePresets() {
        viewModelScope.launch {
            ensureCurrentUserUseCase { user ->
                getPotListUseCase(user.uid).collect { result ->
                    // 목록을 받지 못하고 실패하면 presets가 null로 남아 화면이 실패 문구를 보여 준다
                    val pots = result.getOrNull() ?: return@collect
                    val pot = pots.find { it.id == potId }
                    _uiState.update {
                        it.copy(presets = pot?.goalPresets, isReadOnly = pot?.isCompleted == true)
                    }
                    loaded()
                }
            }
            // 유저가 없거나 한 번도 받지 못하고 구독이 끝난 경우에도 로딩 해제
            loaded()
        }
    }

    fun onAddClick() {
        val presets = editablePresetsOrNotify() ?: return
        if (presets.size >= GoalPresetRule.MAX_COUNT) sendToast(GOAL_PRESET_LIMIT_MESSAGE)
        else setEditor(GoalPresetEditor(original = null, text = ""))
    }

    fun onPresetClick(preset: String) {
        if (_uiState.value.isReadOnly) return
        setEditor(GoalPresetEditor(original = preset, text = preset))
    }

    fun onTextChange(text: String) {
        val editor = _uiState.value.editor ?: return
        if (_uiState.value.isLoading || text.length > GoalPresetRule.MAX_LENGTH) return
        setEditor(editor.copy(text = text))
    }

    fun onSaveClick() {
        // 저장 중에는 목록이 먼저 바뀌어 있어, 다시 누르면 "이미 저장한 목표"로 잘못 안내할 수 있다
        if (_uiState.value.isLoading) return
        val editor = _uiState.value.editor ?: return
        val presets = editablePresetsOrNotify() ?: return
        val goal = GoalPresetRule.normalize(editor.text)
        // 수정 중이던 목표가 다른 기기에서 지워졌거나 바뀌었으면 -1 → 새 목표로 추가한다
        val index = editor.original?.let(presets::indexOf) ?: -1

        when {
            goal.isEmpty() -> sendToast(GOAL_PRESET_EMPTY_MESSAGE)
            index >= 0 && goal == editor.original -> closeEditor()
            goal in presets -> sendToast(GOAL_PRESET_DUPLICATE_MESSAGE)
            index >= 0 -> save(presets, presets.toMutableList().apply { this[index] = goal })
            presets.size >= GoalPresetRule.MAX_COUNT -> sendToast(GOAL_PRESET_LIMIT_MESSAGE)
            else -> save(presets, presets + goal)
        }
    }

    fun onDeleteClick() {
        if (_uiState.value.isLoading) return
        val original = _uiState.value.editor?.original ?: return
        val presets = editablePresetsOrNotify() ?: return
        save(presets, presets - original, GOAL_PRESET_DELETED_MESSAGE)
    }

    /** 바꿀 수 있는 목록. 보는 사이 다른 기기에서 화분을 삭제·완료했으면 이유를 안내하고 null */
    private fun editablePresetsOrNotify(): List<String>? {
        val state = _uiState.value
        when {
            state.presets == null -> sendToast(GOAL_PRESET_POT_MISSING_MESSAGE)
            state.isReadOnly -> sendToast(GOAL_PRESET_READ_ONLY_MESSAGE)
            else -> return state.presets
        }
        return null
    }

    /** 닫기 — 학습 목표 창(StudyingViewModel)과 같은 기준으로, 작성·수정한 내용이 있을 때만 버릴지 묻는다 */
    fun onCloseRequest() {
        val state = _uiState.value
        val editor = state.editor ?: return
        if (state.isLoading) return
        val hasChange = if (editor.isEditing) editor.text != editor.original else editor.text.isNotBlank()
        if (hasChange) _uiState.update { it.copy(isDiscardConfirmShown = true) }
        else closeEditor()
    }

    fun onDiscardCancel() = _uiState.update { it.copy(isDiscardConfirmShown = false) }

    fun onDiscardConfirm() = closeEditor()

    /** 저장되면 [savedMessage], 오프라인이면 [NETWORK_SLOW_MESSAGE]로 안내한다. 실패하면 안내만 하고 입력 창은 그대로 둔다 (다시 시도할 수 있게) */
    private fun save(current: List<String>, new: List<String>, savedMessage: String = GOAL_PRESET_SAVED_MESSAGE) {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            try {
                updatePotGoalPresetsUseCase(potId, current, new)
                    .onSuccess { result ->
                        closeEditor()
                        sendToast(if (result == SaveResult.Pending) NETWORK_SLOW_MESSAGE else savedMessage)
                    }
                    .onFailure { error ->
                        // 세션 만료는 UseCase에서 처리(세션 만료 안내)하므로 토스트를 띄우지 않는다
                        if (error !is AppError.UnknownUser) sendToast(error.message)
                    }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun closeEditor() {
        setEditor(null)
        _uiState.update { it.copy(isDiscardConfirmShown = false) }
    }

    /** 작성 중인 글은 시스템이 백그라운드에서 앱 프로세스를 정리한 뒤 돌아와도 남도록 SavedStateHandle에도 둔다 */
    private fun setEditor(editor: GoalPresetEditor?) {
        savedStateHandle[KEY_EDITOR_TEXT] = editor?.text
        savedStateHandle[KEY_EDITOR_ORIGINAL] = editor?.original
        _uiState.update { it.copy(editor = editor) }
    }

    private fun restoreEditor(): GoalPresetEditor? =
        savedStateHandle.get<String>(KEY_EDITOR_TEXT)?.let { text ->
            GoalPresetEditor(original = savedStateHandle[KEY_EDITOR_ORIGINAL], text = text)
        }

    private fun sendToast(message: String) {
        viewModelScope.launch { _event.send(GoalPresetsEvent.ShowToast(message)) }
    }

    private companion object {
        const val KEY_EDITOR_TEXT = "goalPresetEditorText"
        const val KEY_EDITOR_ORIGINAL = "goalPresetEditorOriginal"
    }
}
