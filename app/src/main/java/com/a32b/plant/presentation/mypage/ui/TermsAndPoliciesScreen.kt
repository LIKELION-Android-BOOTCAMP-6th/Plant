package com.a32b.plant.presentation.mypage.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.core.navigation.rememberPopBackStackSafely
import com.a32b.plant.presentation.core.component.BackTopBar
import com.a32b.plant.presentation.core.extension.openUrl
import com.a32b.plant.presentation.mypage.viewmodel.TermsAndPoliciesEvent
import com.a32b.plant.presentation.mypage.viewmodel.TermsAndPoliciesViewModel

@Composable
fun TermsAndPoliciesScreen(
    navController: NavController,
    viewModel: TermsAndPoliciesViewModel = hiltViewModel()
) {
    val popBackStackSafely = rememberPopBackStackSafely(navController)
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is TermsAndPoliciesEvent.OpenUrl -> context.openUrl(event.url)
            }
        }
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = "약관 및 정책",
                onBack = { popBackStackSafely() }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ButtonTemplate(
                text = "서비스 이용약관",
                onClick = viewModel::onTermsOfServiceClick
            )
            ButtonTemplate(
                text = "개인정보 처리방침",
                onClick = viewModel::onPrivacyPolicyClick
            )
            ButtonTemplate(
                text = "오픈소스 라이선스",
                onClick = dropUnlessStarted { navController.navigate(Routes.OpenSourceLicense) }
            )
        }
    }
}
