package com.a32b.plant.presentation.report.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.model.MonthlyReport
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import kotlinx.coroutines.flow.first

@Composable
fun MonthlyReportContent(report: MonthlyReport) {
    val containerColor = reportCardContainerColor()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ReportSummaryMetrics(
            totalMillis = report.totalMillis,
            studyCount = report.studyCount,
            streakDays = report.longestStreakDays,
            streakLabel = "최장 연속"
        )
        Text("${report.month.year}년 ${report.month.monthValue}월", style = MaterialTheme.typography.titleLarge)
        ReportCard(spacing = 12.dp, containerColor = containerColor) {
            ReportField("총 공부 시간", TimeFormatter.formatToHoursMinutes(report.totalMillis), emphasized = true, caption = "시작일 기준")
            ReportField(
                "하루 평균", TimeFormatter.formatToHoursMinutes(report.averageMillis), emphasized = true,
                caption = reportAverageCaption(report)
            )
        }
        ReportCard(containerColor = containerColor) {
            Text("날짜별 공부 시간", style = MaterialTheme.typography.titleMedium)
            if (report.recordDates.isEmpty()) Text("이 달에 시작한 기록 없음", style = MaterialTheme.typography.bodyMedium)
            MonthlyDailyGraph(report)
        }
        // 이 달에 시작한 기록이 없으면 최다·최소 날 카드는 숨긴다(일간과 같은 규칙, "기록 없음"은 그래프 카드에서 한 번만).
        report.highestDay?.let { highestDay ->
            ReportCard(spacing = 12.dp, containerColor = containerColor) {
                ReportField("가장 많이 공부한 날", reportDayTotal(highestDay))
                report.lowestDay?.let { lowestDay ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    ReportField("가장 적게 공부한 날", reportDayTotal(lowestDay))
                }
            }
        }
    }
}

@Composable
private fun MonthlyDailyGraph(report: MonthlyReport) {
    val upper = reportAxisUpperMillis(report.dailyTotals.maxOf { it.totalMillis })
    val gridColor = MaterialTheme.colorScheme.outline
    // 다크 tertiary는 강조 글자·아이콘용이라 막대에는 primary를 쓴다 (#676)
    val barColor = if (LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    // 눈금은 상한의 4등분이라 항상 분 단위다. 0 눈금도 다른 요약 시간처럼 "0분" (#649, 예전에는 "0초" 대신 "0")
    val tickLabels = (0..4).map { tick ->
        TimeFormatter.formatToHoursMinutes((upper * tick / 4).toLong())
    }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.bodySmall
    val density = LocalDensity.current
    val labelWidth = with(density) {
        tickLabels.maxOf { textMeasurer.measure(it, labelStyle).size.width }.toDp()
    }
    val axisWidth = labelWidth + 8.dp
    val labelHeight = with(density) { textMeasurer.measure("30", labelStyle).size.height.toDp() }
    val graphHeight = maxOf(200.dp, labelHeight * 6 + 16.dp)
    val plotTop = labelHeight / 2
    val plotBottom = graphHeight - labelHeight - 8.dp
    val plotHeight = plotBottom - plotTop
    val barWidth = 12.dp
    val barGap = 8.dp
    val horizontalScrollState = rememberScrollState()
    val voiceDescription = report.dailyTotals.joinToString(", ", prefix = "날짜별 공부 시간. ") {
        "${it.date.dayOfMonth}일 ${TimeFormatter.formatToHoursMinutes(it.totalMillis)}"
    }
    val labels = listOf(1, 5, 10, 15, 20, 25, report.month.lengthOfMonth())
    val dayLabelWidth = with(density) {
        labels.maxOf { textMeasurer.measure(it.toString(), labelStyle).size.width }.toDp()
    } + 2.dp
    val barSlotWidth = maxOf(barWidth + barGap, dayLabelWidth + 4.dp)

    LaunchedEffect(report.month) {
        val lastRecordDate = report.recordDates.maxOrNull()
        if (lastRecordDate == null) {
            horizontalScrollState.scrollTo(0)
            return@LaunchedEffect
        }
        val viewport = snapshotFlow { horizontalScrollState.viewportSize }.first { it > 0 }
        val slotWidthPx = with(density) { barSlotWidth.roundToPx() }
        horizontalScrollState.scrollTo((lastRecordDate.dayOfMonth * slotWidthPx - viewport).coerceAtLeast(0))
    }

    Box(Modifier.fillMaxWidth().height(graphHeight).clearAndSetSemantics { contentDescription = voiceDescription }) {
        Canvas(Modifier.matchParentSize()) {
            val left = axisWidth.toPx()
            val plotHeightPx = plotHeight.toPx()
            val bottom = plotBottom.toPx()
            for (tick in 0..4) {
                val y = bottom - tick * plotHeightPx / 4f
                drawLine(gridColor, Offset(left, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            Box(Modifier.width(axisWidth).fillMaxHeight()) {
                for (tick in 0..4) {
                    Text(
                        tickLabels[tick],
                        modifier = Modifier.offset(y = plotBottom - plotHeight * (tick / 4f) - labelHeight / 2).width(labelWidth),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                }
            }
            Row(
                modifier = Modifier.weight(1f).fillMaxHeight().horizontalScroll(horizontalScrollState)
            ) {
                report.dailyTotals.forEach { daily ->
                    Box(Modifier.width(barSlotWidth).fillMaxHeight()) {
                        Canvas(Modifier.matchParentSize()) {
                            if (daily.totalMillis > 0L) {
                                val barHeight = (daily.totalMillis.toDouble() / upper * plotHeight.toPx()).toFloat()
                                drawRect(
                                    color = barColor,
                                    topLeft = Offset((barSlotWidth - barWidth).toPx() / 2f, plotBottom.toPx() - barHeight),
                                    size = Size(barWidth.toPx(), barHeight)
                                )
                            }
                        }
                        if (daily.date.dayOfMonth in labels) {
                            Text(
                                daily.date.dayOfMonth.toString(),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .offset(y = plotBottom + 8.dp)
                                    .width(dayLabelWidth),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

// 1시간 아래는 20분·40분(눈금 4칸이 5분·10분으로 떨어짐), 1시간부터는 1·2·5 단위로 올림.
// 최소 상한 20분: 짧은 기록만 있는 달도 그래프가 비어 보이지 않게, 17초 같은 값이 꽉 차 보이지도 않게.
// 그래프는 표시용 Double을 쓰고 원본 합계는 Long으로 유지한다.
private fun reportAxisUpperMillis(maxDailyMillis: Long): Double {
    if (maxDailyMillis <= 1_200_000L) return 1_200_000.0
    if (maxDailyMillis <= 2_400_000L) return 2_400_000.0
    val minimum = 3_600_000.0
    val target = maxOf(minimum, maxDailyMillis.toDouble())
    var step = minimum
    while (step * 10.0 < target) step *= 10.0
    return listOf(step, step * 2.0, step * 5.0, step * 10.0).first { it >= target }
}
