package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** 목표 창 하단 버튼 — 학습 목표 창(StudyingGoalInputDialog)과 자주 쓰는 목표 창(GoalPresetInputDialog) 공용 (#895) */
@Composable
fun RowScope.GoalDialogButton(
    text: String,
    containerColor: Color,
    textColor: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.weight(1f).heightIn(min = 38.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) { Text(text, style = MaterialTheme.typography.titleSmall, color = textColor) }
}
