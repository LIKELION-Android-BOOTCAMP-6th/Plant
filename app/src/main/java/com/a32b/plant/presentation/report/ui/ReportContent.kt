package com.a32b.plant.presentation.report.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.a32b.plant.R
import com.a32b.plant.presentation.core.component.InlineLoadingIndicator
import com.a32b.plant.presentation.report.viewmodel.ReportTab
import com.a32b.plant.presentation.report.viewmodel.ReportUiState
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import com.a32b.plant.presentation.theme.PlantElevation
import java.time.LocalDate

@Composable
fun ReportContent(
    modifier: Modifier = Modifier,
    state: ReportUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDateSelected: (LocalDate) -> Unit,
    onTabSelected: (ReportTab) -> Unit,
    onRetry: () -> Unit
) {
    val scrollState = rememberScrollState()

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ReportCalendar(
                state = state,
                onPreviousMonth = onPreviousMonth,
                onNextMonth = onNextMonth,
                onDateSelected = onDateSelected
            )
            ReportTabs(state.tab, onTabSelected)

            if (!state.isLoading && !state.loadError && state.isFromCache) {
                Text(
                    text = "이 기기에 저장된 기록 기준이에요",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            when {
                // LoadingBox 때와 같은 내용 카드 자리(200dp)에 표시한다 (#827)
                state.isLoading -> InlineLoadingIndicator(Modifier.fillMaxWidth().height(200.dp))
                state.loadError -> ReportFailure("기록을 불러오지 못했어요", onRetry)
                state.tab == ReportTab.DAILY -> {
                    val report = state.dailyReport
                    if (report != null) DailyReportContent(report)
                }
                else -> {
                    val report = state.monthlyReport
                    if (report != null) MonthlyReportContent(report)
                }
            }
        }

        if (scrollState.canScrollForward) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .shadow(PlantElevation.card, CircleShape)
                    .background(MaterialTheme.colorScheme.background, CircleShape)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_down),
                    contentDescription = null,
                    modifier = Modifier.size(23.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun ReportCalendar(
    state: ReportUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDateSelected: (LocalDate) -> Unit
) {
    val month = state.month
    val firstWeekday = month.atDay(1).dayOfWeek.value % 7
    val weekCount = (firstWeekday + month.lengthOfMonth() + 6) / 7
    val weekdayNames = listOf("일", "월", "화", "수", "목", "금", "토")
    val canGoNext = state.canGoNext

    ReportCard(spacing = 0.dp, padding = 8.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onPreviousMonth, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_left),
                    contentDescription = "이전 달",
                    modifier = Modifier.size(23.dp),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text("${month.year}년 ${month.monthValue}월", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onNextMonth, enabled = canGoNext, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_right),
                    contentDescription = "다음 달",
                    modifier = Modifier.size(23.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (canGoNext) 1f else 0.38f)
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            weekdayNames.forEach { name ->
                Text(
                    name,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        repeat(weekCount) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { weekday ->
                    val day = week * 7 + weekday - firstWeekday + 1
                    Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                        if (day in 1..month.lengthOfMonth()) {
                            val date = month.atDay(day)
                            ReportCalendarDate(
                                date = date,
                                isToday = date == state.today,
                                isSelected = date == state.selectedDate,
                                hasRecord = state.monthlyReport?.recordDates?.contains(date) == true,
                                onClick = { onDateSelected(date) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportCalendarDate(
    date: LocalDate,
    isToday: Boolean,
    isSelected: Boolean,
    hasRecord: Boolean,
    onClick: () -> Unit
) {
    val todayCircleAlpha = if (LocalIsDarkTheme.current) 0.35f else 0.15f
    val circleColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isToday -> MaterialTheme.colorScheme.primary.copy(alpha = todayCircleAlpha)
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val description = buildString {
        append("${date.year}년 ${date.monthValue}월 ${date.dayOfMonth}일")
        if (isToday) append(", 오늘")
        if (isSelected) append(", 선택됨")
        append(if (hasRecord) ", 기록 있음" else ", 기록 없음")
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .background(circleColor)
    ) {
        Text(
            date.dayOfMonth.toString(),
            modifier = Modifier.align(Alignment.Center),
            style = MaterialTheme.typography.bodyMedium,
            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else Color.Unspecified
        )
        if (hasRecord) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.tertiary
                    )
            )
        }
    }
}

@Composable
private fun ReportTabs(selected: ReportTab, onTabSelected: (ReportTab) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReportTabButton("일간", selected == ReportTab.DAILY, Modifier.weight(1f)) { onTabSelected(ReportTab.DAILY) }
        ReportTabButton("월간", selected == ReportTab.MONTHLY, Modifier.weight(1f)) { onTabSelected(ReportTab.MONTHLY) }
    }
}

@Composable
private fun ReportTabButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val background = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer
    // 보이는 높이는 36dp(글자가 더 높으면 늘어남), 터치 영역은 48dp (#880)
    // 48dp보다 작은 clickable은 Compose가 터치 영역을 위아래로 넓혀 준다. 칩 위아래 간격(16dp)이 넓힌 6dp보다 커서 옆 요소와 겹치지 않는다
    Box(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.Unspecified)
    }
}

@Composable
private fun ReportFailure(message: String, onRetry: () -> Unit) {
    ReportCard {
        Text(message, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onRetry, modifier = Modifier.height(48.dp)) {
            Text(stringResource(R.string.common_retry), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

@Composable
fun ReportField(label: String, value: String, emphasized: Boolean = false, caption: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(value, style = if (emphasized) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium)
        if (caption != null) Text(caption, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun reportCardContainerColor(): Color {
    return if (LocalIsDarkTheme.current) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.secondary
}

@Composable
fun ReportCard(
    spacing: Dp = 8.dp,
    padding: Dp = 16.dp,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = PlantElevation.card)
    ) {
        Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}
