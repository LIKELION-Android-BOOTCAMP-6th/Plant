package com.a32b.plant.presentation.mypage.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.a32b.plant.R
import com.a32b.plant.core.navigation.rememberPopBackStackSafely
import com.a32b.plant.presentation.core.component.BackTopBar
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import com.mikepenz.aboutlibraries.ui.compose.m3.libraryColors
import com.mikepenz.aboutlibraries.ui.compose.LibraryDefaults

/**
 * 오픈소스 라이선스 고지 화면 (#637)
 *
 * - 목록: 빌드할 때 AboutLibraries 플러그인이 의존성에서 만든 res/raw/aboutlibraries.json을 읽는다 (앱에 포함된 리소스라 읽을 때 네트워크를 쓰지 않음)
 * - 의존성으로 잡히지 않는 항목(폰트, Material Icons, IconaMoon, Public Suffix List)과, 전문이 없거나 저작권자가 빈칸인 라이선스는 app/aboutlibraries/ 폴더의 JSON으로 직접 추가한다 (#1047)
 * - 항목을 누르면 라이선스 전문이 다이얼로그로 열린다. 전문이 없는 항목(Google SDK 약관 등)은 라이선스 주소를 브라우저로 연다
 */
@Composable
fun OpenSourceLicenseScreen(navController: NavController) {
    val popBackStackSafely = rememberPopBackStackSafely(navController)
    val libraries by produceLibraries(R.raw.aboutlibraries)

    Scaffold(
        topBar = {
            BackTopBar(
                title = "오픈소스 라이선스",
                onBack = { popBackStackSafely() }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        // 라이브러리의 스타일 미지정 글자(전문 다이얼로그 본문·확인 버튼)는 LocalTextStyle을 따르는데,
        // 기본값인 bodyLarge는 앱에서 "스타일 미지정 걸러내기용" 기울임체라 기본 글씨(bodyMedium)로 바꾼다
        // ProvideTextStyle은 기존 스타일에 merge해서 기울임이 남으므로 LocalTextStyle 자체를 교체한다
        CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) {
            LibrariesContainer(
                libraries = libraries,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                colors = LibraryDefaults.libraryColors(
                    // 전문 다이얼로그 배경은 앱의 다른 다이얼로그(ConfirmDialog)와 같은 primaryContainer
                    dialogBackgroundColor = MaterialTheme.colorScheme.primaryContainer,
                    // 전문 글자는 메인 폰트 색 (#643부터 기본값 onPrimaryContainer도 같은 값이지만 의도를 드러내려고 명시)
                    dialogContentColor = MaterialTheme.colorScheme.onSurface
                ),
                textStyles = LibraryDefaults.libraryTextStyles(
                    nameTextStyle = MaterialTheme.typography.titleMedium,
                    versionTextStyle = MaterialTheme.typography.bodySmall,
                    authorTextStyle = MaterialTheme.typography.bodySmall,
                    licensesTextStyle = MaterialTheme.typography.bodySmall
                ),
                licenseDialogConfirmText = stringResource(R.string.common_confirm)
            )
        }
    }
}
