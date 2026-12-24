package com.a32b.plant.presentation.mypage.ui

import com.a32b.plant.domain.model.PotImage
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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.a32b.plant.presentation.theme.PlantElevation
import com.a32b.plant.presentation.theme.PlantTheme
import com.a32b.plant.presentation.theme.mypageMenuLabel
import com.a32b.plant.presentation.theme.textColorOnPrimary

@Composable
fun MyPageScreen(navController: NavController, viewModel: MyPageViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(uiState.isUpdateSuccess) {
        if (uiState.isUpdateSuccess) {
            context.showToast("업데이트 완료")
            viewModel.closeProfileDialog()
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
    if (uiState.isLogoutDialogShown || uiState.isLoggingOut) {
        ConfirmDialog(
            text = "로그아웃할까요?",
            onDismiss = viewModel::closeLogoutDialog,
            onConfirm = { viewModel.logout() },
            isLoading = uiState.isLoggingOut
        )
    }

    // 입력 중인 값은 화면이 회전해도 유지하고, 창을 새로 열면 현재 프로필에서 시작한다 (#613)
    // 창 안으로 옮기지 말 것: 창을 띄운 채 앱이 종료됐다가 복원되면 창은 닫혀 있고, 저장된 입력값이 다음에 여는 창에 나온다
    var newUserName by rememberSaveable(uiState.isProfileDialogShown) { mutableStateOf(uiState.nickname) }
    var selectedImageLevel by rememberSaveable(uiState.isProfileDialogShown) { mutableStateOf(uiState.profileImg) }

    if (uiState.isProfileDialogShown) {
        ProfileDialog(
            newUserName = newUserName,
            onUserNameChange = { newUserName = NicknameRule.limitInput(previous = newUserName, input = it) },
            selectedImageLevel = selectedImageLevel,
            onImageLevelChange = { selectedImageLevel = it },
            onDismiss = viewModel::closeProfileDialog,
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
                onProfileClick = viewModel::openProfileDialog,
                onDarkModeToggle = { isDarkMode ->
                    viewModel.updateDarkMode(isDarkMode)
                },
                onGuideClick = viewModel::onGuideClick,
                onFeedbackMenuClick = dropUnlessStarted { navController.navigate(Routes.FeedbackMenu) },
                onTermsAndPoliciesClick = dropUnlessStarted { navController.navigate(Routes.TermsAndPolicies) },
                onLogoutClick = viewModel::openLogoutDialog,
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
    onFeedbackMenuClick: () -> Unit,
    onTermsAndPoliciesClick: () -> Unit,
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
                ButtonTemplate(text = "앱 이용 가이드", onClick = onGuideClick)
                ButtonTemplate(text = "의견 보내기", onClick = onFeedbackMenuClick)
                ButtonTemplate(text = "약관 및 정책", onClick = onTermsAndPoliciesClick)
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
            onFeedbackMenuClick = {},
            onTermsAndPoliciesClick = {},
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
            defaultElevation = PlantElevation.card
        )
    ) {
        // 줄 전체가 스위치 — 글자를 눌러도 켜지고 꺼지고, TalkBack도 줄을 스위치 하나로 읽는다 (#880)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = isDarkMode,
                    enabled = isEnabled,
                    role = Role.Switch,
                    onValueChange = onToggle
                )
                // onCheckedChange가 null이면 Switch가 최소 터치 크기(48dp)를 차지하지 않아, 줄 높이를 직접 지킨다
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,

            ) {
            // 좌측
            Text(
                text = "다크 모드",
                // 아래 메뉴 버튼(ButtonTemplate)과 같은 글자 스타일 (#801)
                style = MaterialTheme.typography.mypageMenuLabel,
                modifier = Modifier.padding(start = 8.dp),
            )
            // 우측
            Switch(
                checked = isDarkMode,
                modifier = Modifier.scale(0.9f),
                enabled = isEnabled,
                // 누름은 줄이 받으므로 스위치는 상태 표시만 한다
                onCheckedChange = null,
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
            defaultElevation = PlantElevation.card,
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
    levelList: List<String>,
    selectedImageLevel: String,
    onImageClick: (String) -> Unit
) {
    // 종류별로 묶어 보여 준다 (#889). 기본 화분만 있으면 예전처럼 종류 이름 없이 그린다
    val groups = levelList.groupBy { PotImage.parse(it).type }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        groups.forEach { (type, levels) ->
            if (groups.size > 1) {
                Text(
                    text = type.displayName,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            SetImageRow(levels, selectedImageLevel, onImageClick)
        }
    }
}

@Composable
private fun SetImageRow(
    levelList: List<String>,
    selectedImageLevel: String,
    onImageClick: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        maxItemsInEachRow = 3
    ) {
        // level: 저장할 profileImg 값 ("3", "cactus1:2", #889)
        levelList.forEach { level ->
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .border(
                        // 예전 형식("lv.3")으로 저장된 값도 같은 그림으로 표시한다
                        width = if (selectedImageLevel == level || selectedImageLevel == "lv.$level") 5.dp else 0.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape
                    )
                    .clickable { onImageClick(level) }
            ) {
                ProfileImage(level = level, size = 60)
            }
        }
    }
}


@Composable
fun ProfileDialog(
    newUserName: String,
    onUserNameChange: (String) -> Unit,
    selectedImageLevel: String,
    onImageLevelChange: (String) -> Unit,
    onDismiss: () -> Unit,
    uiState: MyPageUiState,
    viewModel: MyPageViewModel
) {
    val maxLength = NicknameRule.MAX_LENGTH

    // 저장 중에는 바깥 터치·뒤로가기로 닫히지 않게 한다 (저장 대기는 최대 10초 제한으로 끝나 로딩이 풀림)
    Dialog(onDismissRequest = {
        if (!uiState.isLoading) onDismiss()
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
                            onUserNameChange(it)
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
                        onImageClick = onImageLevelChange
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
                            onClick = onDismiss,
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
                        ) { Text(stringResource(R.string.common_save), style = MaterialTheme.typography.titleMedium, color = textColorOnPrimary(isPrimary = !uiState.isLoading)) }
                    }
                }
            }
        }
    }
}
