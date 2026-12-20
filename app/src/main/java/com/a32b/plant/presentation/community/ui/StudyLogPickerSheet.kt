package com.a32b.plant.presentation.community.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.a32b.plant.R
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.presentation.community.viewmodel.StudyLogPicker
import com.a32b.plant.presentation.core.component.InlineLoadingIndicator
import com.a32b.plant.presentation.core.component.PotGrowthImage
import com.a32b.plant.presentation.core.component.plantCheckboxColors
import com.a32b.plant.presentation.theme.LocalIsDarkTheme

/** 공부 기록 불러오기 시트 (#894). 뒤로가기·바깥 터치·아래로 끌기는 모두 [onDismiss]로 시트만 닫는다 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyLogPickerSheet(
    picker: StudyLogPicker,
    onPotSelect: (Pot) -> Unit,
    onBackToPots: () -> Unit,
    onLogToggle: (String) -> Unit,
    onSelectAllChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background
    ) {
        StudyLogPickerContent(
            picker = picker,
            onPotSelect = onPotSelect,
            onBackToPots = onBackToPots,
            onLogToggle = onLogToggle,
            onSelectAllChange = onSelectAllChange,
            onConfirm = onConfirm,
            onDismiss = onDismiss
        )
    }
}

/** 시트 안 내용. 시트는 별도 창이라 테스트에서 글꼴 배율을 바꿀 수 없어 따로 뺐다 */
@Composable
internal fun StudyLogPickerContent(
    picker: StudyLogPicker,
    onPotSelect: (Pot) -> Unit,
    onBackToPots: () -> Unit,
    onLogToggle: (String) -> Unit,
    onSelectAllChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val pot = picker.pot
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (pot != null) {
                IconButton(onClick = onBackToPots) {
                    Icon(
                        painterResource(R.drawable.ic_backbtn),
                        contentDescription = "화분 다시 선택",
                        modifier = Modifier.size(19.dp) // BackTopBar와 같은 크기
                    )
                }
            }
            Text(
                text = pot?.name ?: "화분 선택",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = if (pot == null) 8.dp else 0.dp)
            )
            TextButton(onClick = onDismiss) {
                Text(
                    stringResource(R.string.common_close),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondary
                )
            }
        }

        // weight(fill = false): 목록이 길거나 글꼴이 커도 아래 버튼 자리를 남기고 목록이 줄어든다
        val listModifier = Modifier.weight(1f, fill = false)
        if (pot == null) PotStep(picker, onPotSelect, listModifier)
        else LogStep(picker, onLogToggle, onSelectAllChange, onConfirm, listModifier)
    }
}

@Composable
private fun PotStep(picker: StudyLogPicker, onPotSelect: (Pot) -> Unit, listModifier: Modifier) {
    val pots = picker.pots
    when {
        picker.isPotsFailed -> PickerMessage("화분 목록을 불러오지 못했어요.")
        pots == null -> PickerLoading()
        pots.isEmpty() -> PickerMessage("아직 화분이 없어요")
        else -> LazyColumn(
            modifier = listModifier,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(pots, key = { it.id }) { pot -> PotRow(pot, onClick = { onPotSelect(pot) }) }
        }
    }
}

@Composable
private fun LogStep(
    picker: StudyLogPicker,
    onLogToggle: (String) -> Unit,
    onSelectAllChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    listModifier: Modifier
) {
    val logs = picker.logs
    when {
        logs == null && picker.logsErrorMessage != null -> PickerMessage(picker.logsErrorMessage)
        logs == null -> PickerLoading()
        logs.isEmpty() -> PickerMessage("공유할 기록이 없어요")
        else -> {
            LazyColumn(
                modifier = listModifier,
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    CheckRow(checked = picker.isAllSelected, onCheckedChange = onSelectAllChange) {
                        Text("전체 선택", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                items(logs, key = { it.id }) { log ->
                    LogRow(log, checked = log.id in picker.selectedLogIds, onToggle = { onLogToggle(log.id) })
                }
            }
            val count = picker.selectedLogIds.size
            // 고른 기록이 없어도 누르면 안내 토스트를 띄우므로 enabled로 막지 않고 alpha로만 비활성처럼 표시
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .alpha(if (count == 0) EMPTY_SELECTION_ALPHA else 1f)
                    .semantics { if (count == 0) stateDescription = "선택한 기록 없음" }
            ) {
                Text(
                    if (count == 0) "불러오기" else "${count}개 불러오기",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}

@Composable
private fun PotRow(pot: Pot, onClick: () -> Unit) {
    PickerCard(Modifier.clickable(onClick = onClick)) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PotGrowthImage(potType = pot.potType, level = pot.potLevel, size = 40)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    pot.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (pot.isCompleted) "${pot.tagName} · 기른 화분" else pot.tagName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LogRow(log: StudyLog, checked: Boolean, onToggle: () -> Unit) {
    PickerCard {
        CheckRow(checked = checked, onCheckedChange = { onToggle() }) {
            Column {
                // 제목이 없으면 날짜를 제목으로 (화분 상세의 기록 카드와 같은 기준)
                Text(
                    log.title.ifEmpty { TimeFormatter.formatTimeToDate(log.createAt ?: 0) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "공부 시간 ${TimeFormatter.formatToDigitalClock(log.studyingTime)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                log.contents.firstOrNull()?.let { first ->
                    Row {
                        Text(
                            first,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (log.contents.size > 1) {
                            Text(
                                " 외 ${log.contents.size - 1}개",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 줄 전체를 눌러 고르는 체크박스 줄 */
@Composable
private fun CheckRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null, colors = plantCheckboxColors())
        Spacer(Modifier.width(12.dp))
        content()
    }
}

@Composable
private fun PickerCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        // 화분 상세의 기록 카드(StudyRecordCard)와 같은 색·그림자 (#682, #677)
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = if (LocalIsDarkTheme.current) 0.dp else 2.dp)
    ) { Box(modifier) { content() } }
}

@Composable
private fun PickerLoading() = InlineLoadingIndicator(Modifier.fillMaxWidth().padding(vertical = 48.dp))

@Composable
private fun PickerMessage(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSecondary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp)
    )
}

private const val EMPTY_SELECTION_ALPHA = 0.5f
