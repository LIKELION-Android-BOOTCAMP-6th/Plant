package com.a32b.plant.presentation.core.component

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.presentation.theme.PlantElevation
import com.a32b.plant.presentation.theme.textColorOnPrimary

/** 칩 하나가 차지하는 최소 크기. M3 기본값(48dp)은 칩(글꼴 1.0에서 약 18dp)보다 훨씬 커서 위아래 간격이 넓어진다 (#1021) */
private val TAG_MIN_SIZE = 32.dp

/**
 * 태그 선택 시트. [tags]를 받은 순서대로 칩으로 보여 준다 (대분류 10개, TagCategory.ALL 순서, #893)
 * 예전에는 상위 분류 제목 아래 세부 태그를 가로 스크롤로 보여 줬다
 */
@Composable
fun TagSheet(tags: List<Tag>, init : List<Tag> = emptyList(),
             isMultiSelected: Boolean = false,
             enable: Boolean = true,
             onSelectedChange: (List<Tag>) -> Unit) {
    val selectedTags = remember { mutableStateListOf<Tag>() }
    LaunchedEffect(init) {
        selectedTags.clear()
        selectedTags.addAll(init)
    }

    Card(modifier = Modifier.padding(horizontal = 10.dp).fillMaxWidth(),
        shape = RoundedCornerShape(5.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides TAG_MIN_SIZE) {
            // 칩이 한 줄에 다 안 들어가면 다음 줄로 넘긴다 (글자를 키워도 가로로 잘리지 않게)
            FlowRow(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                tags.forEach { tag ->
                    val isLocked = !enable && init.contains(tag)
                    Card(shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selectedTags.contains(tag)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                            disabledContainerColor = if(selectedTags.contains(tag)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
                        ),
                        elevation = CardDefaults.cardElevation(
                            defaultElevation = PlantElevation.card,
                            disabledElevation = PlantElevation.card
                        ),
                        modifier = Modifier.padding(2.dp),
                        enabled = !isLocked,
                        onClick = {
                            if (isMultiSelected){
                                selectedTags.toggle(tag)
                            } else{
                                selectedTags.clear()
                                selectedTags.add(tag)
                            }
                            onSelectedChange(selectedTags)
                        }) {
                        Text(tag.name, modifier = Modifier.padding(top = 3.dp, bottom = 3.dp, start = 10.dp, end = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = textColorOnPrimary(isPrimary = selectedTags.contains(tag))
                        )
                    }
                }
            }
        }
    }
}

fun SnapshotStateList<Tag>.toggle(tag: Tag) {
    if (contains(tag)) remove(tag) else add(tag)
}
