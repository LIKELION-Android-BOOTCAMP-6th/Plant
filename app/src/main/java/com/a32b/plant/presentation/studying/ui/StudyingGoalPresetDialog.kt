package com.a32b.plant.presentation.studying.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.a32b.plant.R
import com.a32b.plant.presentation.core.component.InlineLoadingIndicator
import com.a32b.plant.presentation.studying.viewmodel.StudyingGoalPresetPicker
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import com.a32b.plant.presentation.theme.PlantTheme

/**
 * 자주 쓰는 목표 불러오기 창 (#895) — 학습 목표 창 위에 뜬다
 * 칸을 누르면 바로 [onSelect], 닫기·뒤로가기·바깥 터치는 [onDismiss]
 */
@Composable
fun StudyingGoalPresetDialog(
    picker: StudyingGoalPresetPicker,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(21.dp),
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
            // 아래 학습 목표 창보다 작게 보이도록 폭을 줄인다
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
                Text("불러오기", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                when {
                    picker.isLoading -> InlineLoadingIndicator(Modifier.fillMaxWidth().padding(vertical = 24.dp))
                    picker.errorMessage != null -> PickerMessage(picker.errorMessage)
                    picker.presets.isEmpty() -> PickerMessage("아직 저장한 목표가 없어요.\n화분 상세에서 미리 적어두세요!")
                    // weight(fill = false): 화면이 낮거나 글꼴이 커도 닫기 버튼 자리를 남기고 목록이 줄어든다
                    else -> LazyColumn(
                        modifier = Modifier.weight(1f, fill = false).heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(picker.presets) { preset -> PresetSlot(preset, onClick = { onSelect(preset) }) }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(
                        stringResource(R.string.common_close),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetSlot(text: String, onClick: () -> Unit) {
    // 다크의 secondary는 밝은 편이라 글자 대비가 낮아 화면 배경색을 쓴다 (홈 화분 변경 창의 칸과 같은 색)
    val containerColor =
        if (LocalIsDarkTheme.current) MaterialTheme.colorScheme.background
        else MaterialTheme.colorScheme.secondary
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .clickable(onClickLabel = "불러오기", onClick = onClick)
            .padding(14.dp)
    )
}

@Composable
private fun PickerMessage(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSecondary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
    )
}

@Preview(name = "목록")
@Composable
private fun StudyingGoalPresetDialogPreview() {
    PlantTheme(darkTheme = false) {
        StudyingGoalPresetDialog(
            StudyingGoalPresetPicker(0, isLoading = false, presets = listOf("LC Part 2 30문항 풀기", "RC 단어 50개 외우기")), {}, {}
        )
    }
}

@Preview(name = "빈 목록 - 다크")
@Composable
private fun StudyingGoalPresetDialogEmptyDarkPreview() {
    PlantTheme(darkTheme = true) {
        StudyingGoalPresetDialog(StudyingGoalPresetPicker(0, isLoading = false), {}, {})
    }
}
