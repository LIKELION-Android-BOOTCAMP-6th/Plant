package com.a32b.plant.presentation.mypage.ui

import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.R
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.domain.util.NicknameRule
import com.a32b.plant.presentation.core.component.ConfirmDialog
import com.a32b.plant.presentation.core.component.LoadableScreen
import com.a32b.plant.presentation.core.component.ProfileImage
import com.a32b.plant.presentation.core.component.TabTopBar
import com.a32b.plant.presentation.core.extension.openUrl
import com.a32b.plant.presentation.core.extension.showToast
import com.a32b.plant.presentation.mypage.viewmodel.MyPageEvent
import com.a32b.plant.presentation.mypage.viewmodel.MyPageUiState
import com.a32b.plant.presentation.mypage.viewmodel.MyPageViewModel
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import com.a32b.plant.presentation.theme.PlantTheme
import com.a32b.plant.presentation.theme.mypageMenuLabel

@Composable
fun MyPageScreen(navController: NavController, viewModel: MyPageViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    // 로그아웃 확인 다이얼로그 상태
    var showLogoutDialog by remember { mutableStateOf(false) }
    // 프로필 수정 다이얼로그 상태
    var showProfileDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(uiState.isUpdateSuccess) {
        if (uiState.isUpdateSuccess) {
            context.showToast("업데이트 완료")
            showProfileDialog = false
            viewModel.clearProfileState()
        }
    }

    // 로그아웃
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is MyPageEvent.NavigateToSignIn ->
                    navController.navigate(Routes.SignIn) {
                        popUpTo(0) { inclusive = true }
                    }
                is MyPageEvent.ShowToast ->
                    context.showToast(
                        event.message,
                        if (event.isLong) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                    )
                is MyPageEvent.OpenUrl -> context.openUrl(event.url)
            }
        }
    }

    // 로그아웃 확인 다이얼로그
    // 확인 후에는 닫지 않고 로딩 상태로 둔다. 토큰 쓰기 대기(최대 1.5초) 중 하단 탭·뒤로가기로 마이페이지를 나가면
    // ViewModel이 정리되어 로그아웃이 취소될 수 있으므로, 다이얼로그 창이 바깥 터치와 뒤로가기를 받아 막는다 (#791).
    // 로그아웃이 끝나면 로그인 화면으로 이동하며 이 화면째 사라진다
    if (showLogoutDialog || uiState.isLoggingOut) {
        ConfirmDialog(
            text = "로그아웃할까요?",
            onDismiss = {
                showLogoutDialog = false
                viewModel.clearProfileState()
            },
            onConfirm = { viewModel.logout() },
            isLoading = uiState.isLoggingOut
        )
    }

    if (showProfileDialog) {
        ProfileDialog(
            onDismiss = {
                viewModel.clearProfileState()
                showProfileDialog = false
            },
            uiState = uiState,
            viewModel = viewModel
        )
    }
    LoadableScreen(viewModel) {
        Scaffold(
            topBar = { TabTopBar(title = "마이페이지") },
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            MyPageContent(
                modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
                uiState = uiState,
                onProfileClick = {
                    viewModel.resetNicknameError()
                    viewModel.getImageLevelList()
                    showProfileDialog = true
                },
                onDarkModeToggle = { isDarkMode ->
                    viewModel.updateDarkMode(isDarkMode)
                },
                onGuideClick = {
                    context.showToast("준비 중이에요.")
                },
                onTermsClick = { viewModel.onTermsOfServiceClick() },
                onPrivacyClick = { viewModel.onPrivacyPolicyClick() },
                onOpenSourceLicenseClick = dropUnlessStarted { navController.navigate(Routes.OpenSourceLicense) },
                onBugReportClick = dropUnlessStarted { navController.navigate(Routes.BugReport) },
                onImprovementSuggestionClick = dropUnlessStarted { navController.navigate(Routes.ImprovementSuggestion) },
                onBlockedUsersClick = dropUnlessStarted { navController.navigate(Routes.BlockedUsers) },
                onLogoutClick = {
                    showLogoutDialog = true
                },
                onAccountManageClick = dropUnlessStarted { navController.navigate(Routes.AccountManage) }
            )
        }
    }

}


@Composable
private fun MyPageContent(
    modifier: Modifier = Modifier,
    uiState: MyPageUiState,
    onProfileClick: () -> Unit,
    onDarkModeToggle: (Boolean) -> Unit,
    onGuideClick: () -> Unit,
    onTermsClick: () -> Unit,
    onPrivacyClick: () -> Unit,
    onOpenSourceLicenseClick: () -> Unit,
    onBugReportClick: () -> Unit,
    onImprovementSuggestionClick: () -> Unit,
    onBlockedUsersClick: () -> Unit,
    onAccountManageClick: () -> Unit,
    onLogoutClick: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            ProfileRow(
                uiState = uiState,
                onProfileClick = onProfileClick
            )
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 클릭 없는 Card는 처음 그림자 값을 기억하므로, 테마가 바뀌면 새로 그려야 그림자가 갱신된다
                key(LocalIsDarkTheme.current) {
                    DarkModeToggleButton(
                        isDarkMode = uiState.isDarkMode,
                        isEnabled = !uiState.isDarkModeUpdating,
                        onToggle = onDarkModeToggle
                    )
                }
                ButtonTemplate(text = "사용 가이드", onClick = onGuideClick)
                ButtonTemplate(text = "서비스 이용약관", onClick = onTermsClick)
                ButtonTemplate(text = "개인정보처리방침", onClick = onPrivacyClick)
                ButtonTemplate(text = "오픈소스 라이선스", onClick = onOpenSourceLicenseClick)
                ButtonTemplate(text = "버그 제보", onClick = onBugReportClick)
                ButtonTemplate(text = "개선사항 제안", onClick = onImprovementSuggestionClick)
                ButtonTemplate(text = "차단 목록", onClick = onBlockedUsersClick)
                ButtonTemplate(text = "계정 관리", onClick = onAccountManageClick)
                ButtonTemplate(text = "로그아웃", onClick = onLogoutClick)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MyPageContentPreview() {
    PlantTheme {
        MyPageContent(
            uiState = MyPageUiState(
                nickname = "USER",
                profileImg = "1",
                isDarkMode = false,
                totalStudyTime = "4시간 10분"
            ),
            onProfileClick = {},
            onDarkModeToggle = {},
            onGuideClick = {},
            onTermsClick = {},
            onPrivacyClick = {},
            onOpenSourceLicenseClick = {},
            onBugReportClick = {},
            onImprovementSuggestionClick = {},
            onBlockedUsersClick = {},
            onAccountManageClick = {},
            onLogoutClick = {}
        )
    }
}

@Composable
fun DarkModeToggleButton(
    isDarkMode: Boolean,
    isEnabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (LocalIsDarkTheme.current) 0.dp else 2.dp
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,

            ) {
            // 좌측
            Text(
                text = "다크모드",
                // 아래 메뉴 버튼(ButtonTemplate)과 같은 글자 스타일 (#801)
                style = MaterialTheme.typography.mypageMenuLabel,
                modifier = Modifier.padding(start = 8.dp),
            )
            // 우측
            Switch(
                checked = isDarkMode,
                modifier = Modifier.scale(0.9f),
                enabled = isEnabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                ),
            )
        }
    }
}

@Composable
fun ButtonTemplate(
    text: String,
    enabled: Boolean = true,
    textColor: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        // 최소 50dp — 글자가 더 높아지면 늘어남 (#673)
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = if (LocalIsDarkTheme.current) 0.dp else 2.dp,
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start
        ) {
            Text(
                text = text,
                // 위 다크모드 줄과 같은 글자 스타일 (#801)
                style = MaterialTheme.typography.mypageMenuLabel,
                color = textColor
            )
        }
    }
}

@Composable
fun ProfileRow(
    uiState: MyPageUiState,
    onProfileClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clickable { onProfileClick() }
        ) {

            ProfileImage(
                level = uiState.profileImg.replace("lv.", ""),
                size = 60
            )
            Icon(
                painter = painterResource(id = R.drawable.ic_edit),
                contentDescription = "프로필 수정",

                modifier = Modifier
                    .size(15.dp)
                    .align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 3.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1F)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = uiState.nickname,
                    style = MaterialTheme.typography.displayLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "총 공부 시간",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = uiState.totalStudyTime,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}

// 프로필 편집 다이얼로그 화분 이미지 배치
@Composable
fun SetImages(
    levelList: List<Int>,
    selectedImageLevel: String,
    onImageClick: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        maxItemsInEachRow = 3
    ) {
        levelList.forEach { level ->
            val removeTextResult = level.toString()
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (selectedImageLevel == removeTextResult || selectedImageLevel == "lv.$removeTextResult") 5.dp else 0.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape
                    )
                    .clickable { onImageClick(removeTextResult) }
            ) {
                ProfileImage(level = removeTextResult, size = 60)
            }
        }
    }
}


@Composable
fun ProfileDialog(
    onDismiss: () -> Unit,
    uiState: MyPageUiState,
    viewModel: MyPageViewModel
) {
    val maxLength = NicknameRule.MAX_LENGTH

    // 다이얼로그 안에서만 임시로 쓸 상태들 (입력 중인 값)
    var newUserName by remember { mutableStateOf(uiState.nickname) }
    var selectedImageLevel by remember { mutableStateOf(uiState.profileImg) }

    // 저장 중에는 바깥 터치·뒤로가기로 닫히지 않게 한다 (저장 대기는 최대 10초 제한으로 끝나 로딩이 풀림)
    Dialog(onDismissRequest = {
        if (!uiState.isLoading) {
            viewModel.clearProfileState()
            onDismiss()
        }
    }) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            ),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "닉네임",
                        style = MaterialTheme.typography.titleSmall
                    )

                    TextField(
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        value = newUserName,
                        onValueChange = {
                            newUserName = NicknameRule.limitInput(previous = newUserName, input = it)
                            viewModel.resetNicknameError()
                        },
                        placeholder = {
                            Text(
                                text = "${NicknameRule.MIN_LENGTH}~${NicknameRule.MAX_LENGTH}자 닉네임을 입력해주세요",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedIndicatorColor = MaterialTheme.colorScheme.outline
                        ),
                        isError = uiState.nicknameError != null
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = uiState.nicknameError ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "글자 수 ${newUserName.length}/$maxLength",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondary,
                            maxLines = 1
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "프로필 이미지",
                        style = MaterialTheme.typography.titleSmall
                    )
                    SetImages(
                        levelList = uiState.levelList,
                        selectedImageLevel = selectedImageLevel,
                        onImageClick = { selectedImageLevel = it }
                    )
                }

                // 버튼 높이는 최소 45dp — 글자가 더 높아지면 늘어남 (#673)
                // Material3 Button은 높이가 고정되지 않으면 차지하는 자리를 48dp로 넓혀 글꼴 1.0에서도 다이얼로그가 길어지므로 자리 넓히기만 끔
                // (터치 영역은 Compose가 48dp보다 작은 터치 대상을 넓혀 판정함 — ui NodeCoordinator)
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.clearProfileState()
                                onDismiss()
                            },
                            enabled = !uiState.isLoading,
                            modifier = Modifier
                                .heightIn(min = 45.dp)
                                .weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.outline,
                            )
                        ) {
                            Text(
                                stringResource(R.string.common_cancel),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        Button(
                            onClick = {
                                viewModel.updateProfile(newUserName, selectedImageLevel)
                            },
                            enabled = !uiState.isLoading, // 작업중이면 버튼 클릭 비활성화 하려고 추가
                            modifier = Modifier
                                .heightIn(min = 45.dp)
                                .weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            )
                        ) { Text(stringResource(R.string.common_save), style = MaterialTheme.typography.titleMedium) }
                    }
                }
            }
        }
    }
}
