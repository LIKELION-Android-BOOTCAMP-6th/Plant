package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.a32b.plant.R

/**
 * 목록을 불러오지 못했을 때 빈 목록 문구 자리에 보여 주는 안내 + "다시 시도" (#873).
 * [modifier]가 차지하는 자리의 가운데에 그린다.
 *
 * @param onBack 넣으면 "돌아가기"도 보여 준다 (상단바 없이 이 안내만 그리는 화면용)
 */
@Composable
fun LoadFailedMessage(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row {
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.common_retry), style = MaterialTheme.typography.titleMedium)
            }
            if (onBack != null) {
                TextButton(onClick = onBack) {
                    Text("돌아가기", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
