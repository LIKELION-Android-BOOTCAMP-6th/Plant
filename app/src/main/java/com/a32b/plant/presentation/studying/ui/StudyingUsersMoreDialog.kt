package com.a32b.plant.presentation.studying.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.a32b.plant.R
import com.a32b.plant.domain.model.StudyingUser
import com.a32b.plant.presentation.core.component.InlineLoadingIndicator
import com.a32b.plant.presentation.theme.PlantElevation
import com.a32b.plant.presentation.theme.textColorOnPrimary

// 목록이 길어도 창이 화면을 넘지 않게 목록 높이를 화면 높이의 이 비율까지로 두고 스크롤한다 (ConfirmDialog의 본문 비율 0.5보다 넉넉하게)
private const val MORE_LIST_MAX_HEIGHT_RATIO = 0.6f

/**
 * 공부 화면 "더 보기" 창 (#893): 같은 분류로 공부 중인 사람을 학습 시간 순으로 최대 20명
 * - 불러오는 동안: 덮개 없는 로딩 표시 (목록을 다시 불러오기만 하므로 InlineLoadingIndicator, #827)
 * - 실패: 실패 문구 + 다시 시도
 * - 불러왔는데 아무도 없음(그 사이 모두 일시정지 등): 빈 상태 문구
 * 공부 화면을 떠나지 않으므로 타이머·공부 중 표시 갱신은 그대로 이어진다
 */
@Composable
fun StudyingUsersMoreDialog(
    category: String,
    users: List<StudyingUser>,
    isLoading: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(30.dp),
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
            elevation = CardDefaults.cardElevation(PlantElevation.none)
        ) {
            Column(modifier = Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$category 함께 공부 중", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(12.dp))

                //noinspection ConfigurationScreenWidthHeight -- containerSize로 바꾸면 Android 14 이하에서 창 최대 높이가 달라질 수 있다 (#630)
                val maxListHeight = LocalConfiguration.current.screenHeightDp.dp * MORE_LIST_MAX_HEIGHT_RATIO
                when {
                    isLoading -> InlineLoadingIndicator(Modifier.fillMaxWidth().padding(vertical = 24.dp))
                    errorMessage != null -> {
                        Text(errorMessage, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                    users.isEmpty() -> {
                        Text("지금 공부 중인 사람이 없어요.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                    else -> Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxListHeight)
                            .verticalScroll(rememberScrollState())
                    ) {
                        users.forEach { user -> StudyingUserItem(user) }
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    if (errorMessage != null) {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.heightIn(min = 30.dp).weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.outline)
                        ) {
                            Text(stringResource(R.string.common_retry), style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 30.dp).weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primary)
                    ) {
                        Text(stringResource(R.string.common_close), style = MaterialTheme.typography.titleMedium, color = textColorOnPrimary())
                    }
                }
            }
        }
    }
}
