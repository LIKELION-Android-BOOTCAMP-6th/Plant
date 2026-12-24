package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.a32b.plant.presentation.theme.subtleTextColor

/**
 * 목표 입력칸 — 학습 목표 창(StudyingGoalInputDialog)과 자주 쓰는 목표 창(GoalPresetInputDialog) 공용 (#895)
 * [maxLength]를 넘는 입력은 통째로 무시한다. 높이는 주어진 최대 높이의 90%다 ([modifier]로 최대 높이를 정한다.
 * 높이를 고정하면 글자 수가 입력칸 밖에 놓이므로 heightIn(max)이나 Column의 weight(fill = false)를 쓴다)
 */
@Composable
fun GoalTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    maxLength: Int,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        OutlinedTextField(
            value = value,
            shape = RoundedCornerShape(10.dp),
            onValueChange = { newValue -> if (newValue.length <= maxLength) onValueChange(newValue) },
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f),
            placeholder = {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = subtleTextColor()
                )
            },
            maxLines = 11,
            textStyle = MaterialTheme.typography.bodyMedium
        )

        Text(
            "${value.length}/$maxLength",
            style = MaterialTheme.typography.bodySmall,
            color = if (value.length >= maxLength) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSecondary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 8.dp)
        )
    }
}
