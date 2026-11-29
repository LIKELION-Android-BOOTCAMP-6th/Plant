package com.a32b.plant.presentation.report.viewmodel

import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.usecase.report.GetDailyReportUseCase
import com.a32b.plant.domain.usecase.report.GetMonthlyReportUseCase
import com.a32b.plant.domain.usecase.report.GetReportRecordsUseCase
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.fake.FakeReportRepository
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 리포트를 느린 응답으로 불러올 때의 상태를 확인한다 (#827).
 * 로딩 표시에 덮개가 없으므로, 응답 전까지 이전 날짜의 리포트가 상태에 남지 않고 로딩이 이어져야 한다.
 * 느린 응답은 [FakeReportRepository]의 조회 지연(테스트 시계 기준)으로 재현한다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModelSlowLoadTest {

    @Test
    fun `느린 응답이면 날짜를 고른 뒤 응답 전까지 로딩이고 이전 리포트는 비어 있다`() = runSlowReportTest { viewModel ->
        val date = viewModel.uiState.value.today.withDayOfMonth(1)

        viewModel.selectDate(date)
        advanceTimeBy(SLOW_RESPONSE_MS - 1)
        runCurrent()

        assertTrue(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.dailyReport)

        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(date, viewModel.uiState.value.dailyReport?.date)
    }

    @Test
    fun `느린 응답 중 다른 날짜를 고르면 마지막 날짜의 리포트만 남는다`() = runSlowReportTest { viewModel ->
        val today = viewModel.uiState.value.today
        val first = today.withDayOfMonth(1)
        val states = mutableListOf<ReportUiState>()
        val statesJob = launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { states += it } }

        viewModel.selectDate(first)
        advanceTimeBy(SLOW_RESPONSE_MS / 2)   // 첫 날짜 응답 전에
        viewModel.selectDate(today)
        advanceUntilIdle()
        statesJob.cancel()

        // 첫 날짜 조회는 취소되어 그 리포트가 한 번도 상태에 들어오지 않는다 (오늘이 1일이면 두 날짜가 같아 확인하지 않는다)
        if (first != today) assertTrue(states.none { it.dailyReport?.date == first })
        assertEquals(today, viewModel.uiState.value.selectedDate)
        assertEquals(today, viewModel.uiState.value.dailyReport?.date)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `느린 응답이면 달을 옮긴 뒤 응답 전까지 로딩이고 두 리포트 모두 비어 있다`() = runSlowReportTest { viewModel ->
        viewModel.previousMonth()
        advanceTimeBy(SLOW_RESPONSE_MS - 1)
        runCurrent()

        assertTrue(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.dailyReport)
        assertNull(viewModel.uiState.value.monthlyReport)

        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(viewModel.uiState.value.month, viewModel.uiState.value.monthlyReport?.month)
    }

    @Test
    fun `일간·월간 탭 전환만으로는 로딩을 시작하지 않는다`() = runSlowReportTest { viewModel ->
        viewModel.selectTab(ReportTab.MONTHLY)
        runCurrent()
        assertFalse(viewModel.uiState.value.isLoading)

        viewModel.selectTab(ReportTab.DAILY)
        runCurrent()
        assertFalse(viewModel.uiState.value.isLoading)
    }

    // ---------- 도우미 ----------

    /** 첫 조회(화면 진입)까지 끝낸 뒤 [block]을 실행한다. 이후 모든 조회는 [SLOW_RESPONSE_MS]만큼 늦게 응답한다 */
    private fun runSlowReportTest(block: suspend TestScope.(ReportViewModel) -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val users = FakeUserRepository(User.create().copy(uid = "uid"))
            val ensureCurrentUser = EnsureCurrentUserUseCase(
                userRepository = users,
                notifier = object : SessionExpiredNotifier {
                    override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
                }
            )
            val records = GetReportRecordsUseCase(FakeReportRepository(delayMillis = SLOW_RESPONSE_MS))
            val viewModel = ReportViewModel(
                ensureCurrentUserUseCase = ensureCurrentUser,
                getDailyReportUseCase = GetDailyReportUseCase(records),
                getMonthlyReportUseCase = GetMonthlyReportUseCase(records)
            )
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isLoading)
            block(viewModel)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private companion object {
        // 느린 응답으로 볼 지연 — 화면 로딩 표시가 보이기 시작하는 300ms(INLINE_LOADING_SHOW_DELAY_MS)보다 충분히 길게
        const val SLOW_RESPONSE_MS = 3_000L
    }
}
