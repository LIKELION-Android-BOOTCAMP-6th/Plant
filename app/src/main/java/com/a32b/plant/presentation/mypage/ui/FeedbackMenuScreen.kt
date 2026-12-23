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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.core.navigation.rememberPopBackStackSafely
import com.a32b.plant.presentation.core.component.BackTopBar

@Composable
fun FeedbackMenuScreen(navController: NavController) {
    val popBackStackSafely = rememberPopBackStackSafely(navController)

    Scaffold(
        topBar = {
            BackTopBar(
                title = "의견 보내기",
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
                text = "버그 제보",
                onClick = dropUnlessStarted { navController.navigate(Routes.BugReport) }
            )
            ButtonTemplate(
                text = "개선 사항 제안",
                onClick = dropUnlessStarted { navController.navigate(Routes.ImprovementSuggestion) }
            )
        }
    }
}
