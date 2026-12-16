package com.a32b.plant.presentation.mypage.viewmodel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TermsAndPoliciesViewModelTest {
    // 주소는 hosting/build-legal.mjs의 PAGES 출력 파일 이름과 같아야 한다 (#607)
    @Test
    fun `privacy policy and terms buttons open their web pages`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        try {
            Dispatchers.setMain(dispatcher)
            val viewModel = TermsAndPoliciesViewModel()
            val events = mutableListOf<TermsAndPoliciesEvent>()
            backgroundScope.launch(dispatcher) { viewModel.events.toList(events) }

            viewModel.onPrivacyPolicyClick()
            viewModel.onTermsOfServiceClick()
            runCurrent()

            assertEquals(
                listOf(
                    TermsAndPoliciesEvent.OpenUrl("https://plant-82b09.web.app/privacy-policy.html"),
                    TermsAndPoliciesEvent.OpenUrl("https://plant-82b09.web.app/terms.html")
                ),
                events
            )
        } finally {
            Dispatchers.resetMain()
        }
    }
}
