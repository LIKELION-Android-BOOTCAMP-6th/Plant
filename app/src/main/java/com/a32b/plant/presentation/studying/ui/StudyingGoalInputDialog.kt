package com.a32b.plant.presentation.studying.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.a32b.plant.R
import com.a32b.plant.presentation.core.component.GoalDialogButton
import com.a32b.plant.presentation.core.component.GoalTextField
import com.a32b.plant.presentation.studying.StudyingConstants.MAX_STUDY_LOG_SIZE
import com.a32b.plant.presentation.theme.neutralButtonColor
import com.a32b.plant.presentation.theme.textColorOnPrimary

// 오른쪽 위 불러오기 버튼 크기
private val LOAD_BUTTON_SIZE = 34.dp

@Composable
fun StudyingGoalInputDialog(
    isEditing: Boolean = false,
    initialIndex: Int = 0,
    tag: String,
    title: String,
    // 작성 중인 글은 ViewModel이 들고 있음 (화면 재생성·강제 종료 후에도 유지되도록) — 변경은 onLogsChange로 전달
    logs: List<String>,
    onLogsChange: (List<String>) -> Unit,
    // 자주 쓰는 목표 불러오기 — 지금 보고 있는 칸 번호를 넘긴다 (#895)
    onLoadPreset: (Int) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    onConfirmEdit: (String) -> Unit = {}
) {
    val maxLength = 100
    val maxLogSize = MAX_STUDY_LOG_SIZE

    val localLogs = logs.ifEmpty { listOf("") }
    // 보고 있던 칸은 화면 재생성 후에도 유지, 목록이 줄어든 경우를 대비해 읽을 때 범위 안으로 맞춤 (범위 밖 index로 쓰기 시 크래시 방지)
    var savedIndex by rememberSaveable(isEditing, initialIndex) { mutableIntStateOf(initialIndex) }
    val index = savedIndex.coerceIn(0, localLogs.lastIndex)
    val currentText = localLogs[index]
    val canGoPrev = index > 0
    val canGoNext = index < localLogs.lastIndex
    // 마지막 칸에서는 오른쪽 화살표 자리에 '+'를 보여준다. 최대 개수면 아무것도 보이지 않는다 (#895)
    val canAdd = !canGoNext && localLogs.size < maxLogSize

    fun updateLog(at: Int, value: String) = onLogsChange(localLogs.toMutableList().apply { this[at] = value })

    val focusManager = LocalFocusManager.current

    Dialog(onDismissRequest = {}) {
        Card(
            shape = RoundedCornerShape(21.dp),
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isEditing) Modifier else Modifier.fillMaxHeight(0.5f))
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        focusManager.clearFocus()
                    })
                }
        ) {
            Column(
                modifier = Modifier.padding(top = 10.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {

                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                    Text(
                        "[$tag] $title",
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center,
                        // 아이콘 너비 + 여백(8)을 양쪽에 똑같이 줘서 가운데 정렬 유지 + 긴 제목·큰 글꼴에서 아이콘과 겹침 방지
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = LOAD_BUTTON_SIZE + 8.dp)
                    )
                    // 자리만 34dp로 두고, 터치 영역은 Compose가 48dp로 넓혀 판정한다 (DialogSmallButton과 같은 방식)
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                        OutlinedIconButton(
                            onClick = {
                                focusManager.clearFocus()
                                onLoadPreset(index)
                            },
                            modifier = Modifier.align(Alignment.TopEnd).size(LOAD_BUTTON_SIZE),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_content_paste),
                                contentDescription = "자주 쓰는 목표 불러오기",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(Modifier.height(7.dp))

                if (!isEditing){
                    Text(
                        "${index + 1} / ${localLogs.size}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 7.dp)
                    )
                }

                Row(
                    // 수정 창은 자주 쓰는 목표 창처럼 입력칸 높이에 맞추고, 자리가 모자라면 버튼 대신 입력칸이 줄어든다 (#895)
                    modifier = if (isEditing) Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 170.dp)
                    else Modifier.fillMaxWidth().weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center

                ) {
                    if (!isEditing){
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                if (canGoPrev) savedIndex = index - 1
                            },
                            enabled = canGoPrev,
                            // 자리는 유지해야 입력창 너비가 변하지 않으므로 숨김은 alpha로 처리
                            // 숨김 상태에서는 TalkBack 포커스도 가지 않도록 semantics 제거
                            modifier = Modifier
                                .alpha(if (canGoPrev) 1f else 0f)
                                .then(if (canGoPrev) Modifier else Modifier.clearAndSetSemantics {})
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_left),
                                contentDescription = "왼쪽",
                                modifier = Modifier.size(23.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (isEditing) Spacer(Modifier.width(10.dp))
                    GoalTextField(
                        value = currentText,
                        onValueChange = { updateLog(index, it) },
                        placeholder = "오늘의 학습 목표를 기록해보세요!",
                        maxLength = maxLength,
                        modifier = Modifier.weight(1f)
                    )
                    if (isEditing) Spacer(Modifier.width(10.dp))


                    if (!isEditing){
                        val hasRightButton = canGoNext || canAdd
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                if (canGoNext) {
                                    savedIndex = index + 1
                                } else if (canAdd) {
                                    onLogsChange(localLogs + "")
                                    savedIndex = localLogs.size // 추가된 마지막 칸
                                }
                            },
                            enabled = hasRightButton,
                            modifier = Modifier
                                .alpha(if (hasRightButton) 1f else 0f)
                                .then(if (hasRightButton) Modifier else Modifier.clearAndSetSemantics {})
                        ) {
                            Icon(
                                painter = painterResource(if (canAdd) R.drawable.ic_add else R.drawable.ic_right),
                                contentDescription = if (canAdd) "목표 칸 추가" else "오른쪽",
                                modifier = Modifier.size(23.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.padding(horizontal = 13.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GoalDialogButton(stringResource(R.string.common_delete), MaterialTheme.colorScheme.error.copy(0.3f)) {
                        if (!isEditing && localLogs.size > 1) {
                            onLogsChange(localLogs.filterIndexed { i, _ -> i != index })
                            if (index >= localLogs.size - 1) savedIndex = localLogs.size - 2
                        } else {
                            updateLog(index, "")
                        }
                    }
                    // 삭제는 왼쪽 끝, 완료·닫기는 오른쪽 끝 — 가운데 한 칸을 비운다 (#895)
                    Spacer(Modifier.weight(1f))
                    GoalDialogButton("완료", MaterialTheme.colorScheme.primary.copy(0.7f), textColor = textColorOnPrimary()) {
                        if (isEditing) onConfirmEdit(localLogs[index]) else onConfirm(localLogs)
                    }
                    GoalDialogButton(stringResource(R.string.common_close), neutralButtonColor(light = MaterialTheme.colorScheme.surfaceVariant), onClick = onDismiss)
                }
            }
        }
    }
}
