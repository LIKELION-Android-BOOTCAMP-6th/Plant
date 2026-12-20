package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance

// 이 시간 넘게 누르고 있으면 길게 누른 것으로 본다
internal const val STEP_BUTTON_HOLD_DELAY_MILLIS = 400L
// 누르고 있는 동안 onHoldStep을 부르는 간격
internal const val STEP_BUTTON_REPEAT_MILLIS = 60L

/**
 * 개수를 줄이고 늘리는 "-"·"+" 버튼 (#885)
 * - 짧게 누르면 [onClick] 한 번. TalkBack의 클릭도 여기로 온다
 * - 누르고 있으면 손을 떼거나 버튼이 비활성이 될 때까지 [onHoldStep]을 반복해서 부른다.
 *   길게 누른 뒤 손을 뗄 때 오는 클릭은 무시한다
 *
 * 누르는 동안 버튼 위치가 바뀌면 손가락이 버튼 밖으로 나간 것으로 처리돼 멈출 수 있으므로,
 * 옆에 두는 개수 글자는 폭을 고정할 것
 */
@Composable
fun StepButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    onHoldStep: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val currentOnHoldStep by rememberUpdatedState(onHoldStep)
    var isHeld by remember { mutableStateOf(false) }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.filterIsInstance<PressInteraction>().collectLatest { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    isHeld = false
                    delay(STEP_BUTTON_HOLD_DELAY_MILLIS)
                    isHeld = true
                    while (true) {
                        currentOnHoldStep()
                        delay(STEP_BUTTON_REPEAT_MILLIS)
                    }
                }
                // 클릭 없이 끝났으므로 여기서 푼다. 남겨 두면 누름 없이 오는 TalkBack 클릭이 한 번 무시된다
                is PressInteraction.Cancel -> isHeld = false
                // 반복만 멈춘다. isHeld는 손을 뗄 때 오는 클릭을 무시하는 데 쓰므로 여기서 풀지 않는다
                is PressInteraction.Release -> Unit
            }
        }
    }

    OutlinedButton(
        onClick = { if (isHeld) isHeld = false else onClick() },
        enabled = enabled,
        modifier = modifier.size(40.dp),
        contentPadding = PaddingValues(0.dp),
        interactionSource = interactionSource
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}
