package com.a32b.plant.presentation.goalPresets.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.a32b.plant.core.navigation.rememberPopBackStackSafely
import com.a32b.plant.domain.util.GoalPresetRule
import com.a32b.plant.presentation.core.component.BackTopBar
import com.a32b.plant.presentation.core.component.ConfirmDialog
import com.a32b.plant.presentation.core.component.LoadableScreen
import com.a32b.plant.presentation.core.extension.showToast
import com.a32b.plant.presentation.goalPresets.viewmodel.GOAL_PRESET_POT_MISSING_MESSAGE
import com.a32b.plant.presentation.goalPresets.viewmodel.GOAL_PRESET_READ_ONLY_MESSAGE
import com.a32b.plant.presentation.goalPresets.viewmodel.GoalPresetsEvent
import com.a32b.plant.presentation.goalPresets.viewmodel.GoalPresetsViewModel
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import com.a32b.plant.presentation.theme.PlantTheme

// 20개를 다 채웠을 때 "추가하기" 투명도. enabled = false면 눌러도 안내할 수 없어 alpha로만 흐리게 한다
private const val LIMIT_REACHED_ALPHA = 0.4f

/** 화분별 자주 쓰는 목표 (#895) — 화분 상세 상단바 아이콘으로 들어온다 */
@Composable
fun GoalPresetsScreen(
    navController: NavController,
    viewModel: GoalPresetsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val popBackStackSafely = rememberPopBackStackSafely(navController)

    LaunchedEffect(Unit) {
        viewModel.event.collect { event ->
            when (event) {
                is GoalPresetsEvent.ShowToast -> context.showToast(event.message)
            }
        }
    }

    LoadableScreen(viewModel) {
        GoalPresetsContent(
            presets = uiState.presets,
            isReadOnly = uiState.isReadOnly,
            onBack = popBackStackSafely,
            onAddClick = viewModel::onAddClick,
            onPresetClick = viewModel::onPresetClick
        )
        uiState.editor?.let { editor ->
            GoalPresetInputDialog(
                text = editor.text,
                isEditing = editor.isEditing,
                isSaving = uiState.isLoading,
                onTextChange = viewModel::onTextChange,
                onSave = viewModel::onSaveClick,
                onDelete = viewModel::onDeleteClick,
                onClose = viewModel::onCloseRequest
            )
        }
        // 입력 창 위에 겹쳐 띄우므로 입력 창보다 뒤에 둔다
        if (uiState.isDiscardConfirmShown) {
            ConfirmDialog(
                text = "작성한 내용을 버릴까요?",
                confirmBtnText = "버리기",
                onDismiss = viewModel::onDiscardCancel,
                onConfirm = viewModel::onDiscardConfirm
            )
        }
    }
}

/** [presets]가 null이면 화분을 불러오지 못한 상태 */
@Composable
internal fun GoalPresetsContent(
    presets: List<String>?,
    isReadOnly: Boolean,
    onBack: () -> Unit,
    onAddClick: () -> Unit,
    onPresetClick: (String) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            BackTopBar(title = "자주 쓰는 목표", onBack = onBack) {
                if (presets != null) {
                    Text(
                        text = "${presets.size} / ${GoalPresetRule.MAX_COUNT}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(end = 16.dp)
                    )
                }
            }
        },
        bottomBar = {
            if (presets != null && !isReadOnly) {
                Button(
                    onClick = onAddClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .alpha(if (presets.size >= GoalPresetRule.MAX_COUNT) LIMIT_REACHED_ALPHA else 1f)
                ) {
                    Text("추가하기", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    ) { innerPadding ->
        when {
            presets == null -> CenteredMessage(GOAL_PRESET_POT_MISSING_MESSAGE, Modifier.padding(innerPadding)) {
                TextButton(onClick = onBack) {
                    Text("돌아가기", style = MaterialTheme.typography.titleMedium)
                }
            }

            presets.isEmpty() -> CenteredMessage(
                "아직 저장한 목표가 없어요.\n자주 하는 목표를 미리 적어두세요!",
                Modifier.padding(innerPadding)
            )

            else -> LazyColumn(
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        text = if (isReadOnly) GOAL_PRESET_READ_ONLY_MESSAGE
                        else "저장한 목표는 공부할 때 불러올 수 있어요.\n목표를 누르면 수정하거나 삭제할 수 있어요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                items(presets) { preset ->
                    GoalPresetItem(preset, enabled = !isReadOnly, onClick = { onPresetClick(preset) })
                }
            }
        }
    }
}

@Composable
private fun GoalPresetItem(text: String, enabled: Boolean, onClick: () -> Unit) {
    // 다크의 surfaceVariant는 밝은 색이라 글자가 잘 안 보여 카드 색을 쓴다 (#643)
    val containerColor =
        if (LocalIsDarkTheme.current) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .clickable(enabled = enabled, onClickLabel = "수정", onClick = onClick)
            .padding(16.dp)
    )
}

@Composable
private fun CenteredMessage(text: String, modifier: Modifier, action: @Composable () -> Unit = {}) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            action()
        }
    }
}

@Preview(name = "목록")
@Composable
private fun GoalPresetsContentPreview() {
    PlantTheme(darkTheme = false) {
        GoalPresetsContent(listOf("LC Part 2 30문항 풀기", "RC 단어 50개 외우기"), false, {}, {}, {})
    }
}

@Preview(name = "빈 목록 - 다크")
@Composable
private fun GoalPresetsContentEmptyDarkPreview() {
    PlantTheme(darkTheme = true) { GoalPresetsContent(emptyList(), false, {}, {}, {}) }
}
