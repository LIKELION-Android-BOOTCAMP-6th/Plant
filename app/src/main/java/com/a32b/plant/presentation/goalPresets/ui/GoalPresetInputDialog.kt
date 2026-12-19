package com.a32b.plant.presentation.goalPresets.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.a32b.plant.R
import com.a32b.plant.domain.util.GoalPresetRule
import com.a32b.plant.presentation.core.component.GoalTextField
import com.a32b.plant.presentation.core.component.LoadingBox
import com.a32b.plant.presentation.theme.PlantTheme

private val DialogShape = RoundedCornerShape(21.dp)

/**
 * 자주 쓰는 목표 추가·수정 창 (#895) — 모양은 학습 목표 창(StudyingGoalInputDialog)과 맞춘다
 * 바깥 터치로는 닫히지 않고, 뒤로가기는 닫기 버튼과 같다
 */
@Composable
fun GoalPresetInputDialog(
    text: String,
    isEditing: Boolean,
    isSaving: Boolean,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(dismissOnClickOutside = false)
    ) {
        val focusManager = LocalFocusManager.current
        // 다이얼로그는 별도 창이라 화면의 LoadingBox가 위에 그려지지 않으므로 다이얼로그 안에 겹쳐 표시
        Box {
            Card(
                shape = DialogShape,
                colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures(onTap = { focusManager.clearFocus() }) }
            ) {
                Column(
                    modifier = Modifier.padding(start = 13.dp, end = 13.dp, top = 14.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isEditing) "자주 쓰는 목표 수정" else "자주 쓰는 목표 추가",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(12.dp))
                    // weight(fill = false): 키보드·큰 글꼴로 자리가 모자라면 버튼 대신 입력칸이 줄어든다
                    GoalTextField(
                        value = text,
                        onValueChange = onTextChange,
                        placeholder = "학습 목표를 미리 입력해두세요!",
                        maxLength = GoalPresetRule.MAX_LENGTH,
                        modifier = Modifier.weight(1f, fill = false).heightIn(max = 170.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    // 버튼 세 칸 중 왼쪽은 삭제(수정할 때만), 오른쪽은 저장·닫기
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isEditing) {
                            DialogButton(
                                stringResource(R.string.common_delete),
                                MaterialTheme.colorScheme.error.copy(0.3f),
                                onDelete
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        DialogButton(
                            stringResource(R.string.common_save),
                            MaterialTheme.colorScheme.primary.copy(0.7f),
                            onSave
                        )
                        DialogButton(
                            stringResource(R.string.common_close),
                            MaterialTheme.colorScheme.surfaceVariant,
                            onClose
                        )
                    }
                }
            }
            if (isSaving) LoadingBox(modifier = Modifier.matchParentSize().clip(DialogShape))
        }
    }
}

@Composable
private fun RowScope.DialogButton(text: String, containerColor: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) { Text(text, style = MaterialTheme.typography.titleSmall) }
}

@Preview(name = "추가")
@Composable
private fun GoalPresetInputDialogAddPreview() {
    PlantTheme(darkTheme = false) {
        GoalPresetInputDialog("", isEditing = false, isSaving = false, {}, {}, {}, {})
    }
}

@Preview(name = "수정 - 다크")
@Composable
private fun GoalPresetInputDialogEditDarkPreview() {
    PlantTheme(darkTheme = true) {
        GoalPresetInputDialog("RC 단어 50개 외우기", isEditing = true, isSaving = false, {}, {}, {}, {})
    }
}
