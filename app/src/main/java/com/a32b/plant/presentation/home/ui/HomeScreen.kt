package com.a32b.plant.presentation.home.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.R
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.domain.model.AttendanceReward
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.Pot
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.StudySaveRejection
import com.a32b.plant.domain.type.StudyingSessionStatus
import com.a32b.plant.domain.usecase.item.OpenBonusBoxUseCase
import com.a32b.plant.presentation.core.component.ConfirmDialog
import com.a32b.plant.presentation.core.component.FitOneLineText
import com.a32b.plant.presentation.core.component.LoadableScreen
import com.a32b.plant.presentation.core.component.StepButton
import com.a32b.plant.presentation.core.component.LogoImage
import com.a32b.plant.presentation.core.extension.resId
import com.a32b.plant.presentation.core.extension.showToast
import com.a32b.plant.presentation.home.viewmodel.HomeEvent
import com.a32b.plant.presentation.home.viewmodel.HomeViewModel
import com.a32b.plant.presentation.home.viewmodel.OngoingStudyUiState
import com.a32b.plant.presentation.home.viewmodel.ZERO_STUDY_TIME
import com.a32b.plant.presentation.studying.session.toStudyingRoute
import com.a32b.plant.presentation.theme.PlantTheme

import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.model.StudyingSession
import com.a32b.plant.presentation.core.component.ConfettiOverlay
import com.a32b.plant.presentation.core.component.announceLoading
import com.a32b.plant.presentation.core.component.festiveConfettiParties
import com.a32b.plant.presentation.core.component.LoadingDialog
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import com.a32b.plant.presentation.theme.homeItemLabel
import androidx.compose.ui.graphics.Color
import com.a32b.plant.presentation.theme.textColorOnPrimary
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun HomeScreen(
    navController: NavController,
    isSplashFinished: Boolean,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val displayPot by viewModel.displayPot.collectAsState()
    val userName by viewModel.userName.collectAsState()
    val showPotChangeDialog by viewModel.showPotChangeDialog.collectAsState()
    val studyingPots by viewModel.studyingPots.collectAsState()
    val attendanceUiState by viewModel.attendanceUiState.collectAsState()
    val isOnline by viewModel.isOnline.collectAsState()
    val showAttendanceDialog by viewModel.showAttendanceDialog.collectAsState()
    val userItem by viewModel.userItem.collectAsState()
    val recoverySession by viewModel.recoverySession.collectAsState()
    val isRecoverySessionTooOld by viewModel.isRecoverySessionTooOld.collectAsState()
    val isRecovering by viewModel.isRecovering.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isBoxOpening by viewModel.isBoxOpening.collectAsState()
    // 큰 화면 회전 등으로 Activity가 다시 만들어져도 창이 닫히지 않게 저장한다 (#613). ArrayList: 저장할 수 있는(Serializable) 목록이어야 한다
    //noinspection MutableCollectionMutableState -- 목록 내용은 바꾸지 않고 통째로 새 목록으로 바꾼다 (#630)
    var bonusBoxResult by rememberSaveable { mutableStateOf<ArrayList<ItemType>?>(null) }
    var showOpenDialog by rememberSaveable { mutableStateOf(false) }
    var showLevelUpConfetti by remember { mutableStateOf(false) }

    val uiState by viewModel.uiState.collectAsState()
    val todayStudyTime by viewModel.todayStudyTime.collectAsState()
    val unseenStudyReward by viewModel.unseenStudyReward.collectAsState()
    val ongoingStudy by viewModel.ongoingStudy.collectAsState()

    val isPotLoadFailed by viewModel.isPotLoadFailed.collectAsState()

    val hasNoPot = displayPot.id.isEmpty() || displayPot == Pot.EMPTY
    val potCarouselState = rememberPotCarouselState(displayPot.id)

    // 홈이 보일 때마다 복구 세션 확인과 자동 출석 판단을 한 함수에서 순서대로 처리
    // LifecycleEventObserver는 등록 시점에 현재 상태까지 이벤트를 재생하므로 첫 진입에도 ON_RESUME이 발화됨
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onHomeResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    recoverySession?.let { session ->
        RecoveryDialog(
            session = session,
            isTooOldToSave = isRecoverySessionTooOld,
            isLoading = isRecovering,
            onRecover = { viewModel.recoverSession() },
            onDiscard = { viewModel.discardSession() }
        )
    }

    // 복구 창이 있으면 출석 창을 숨긴다 (복구 처리 후 showAttendanceDialog가 true로 남아 있으면 다시 나타난다)
    // 다이얼로그는 별도 창이라 스플래시 위에 뜰 수 있어, 스플래시가 끝난 뒤에만 표시한다
    if (showAttendanceDialog && isSplashFinished && recoverySession == null) {
        AttendanceCheckDialog(
            uiState = attendanceUiState,
            isOnline = isOnline,
            onCheckClick = { viewModel.checkAttendance() },
            onDismiss = viewModel::closeAttendanceDialog
        )
    }

    // 박스 창은 앱이 종료됐다가 복원될 때도 다시 나타나므로, 스플래시가 끝나고 복구·출석 창이 없을 때만 표시한다 (#613)
    // 조건이 안 맞는 동안 숨기기만 한다. 복구·출석이 끝나면 다시 나타난다
    val canShowBoxDialog = isSplashFinished && recoverySession == null && !showAttendanceDialog &&
        attendanceUiState.reward == null

    attendanceUiState.reward?.let { reward ->
        ConfirmDialog(
            text = reward.announceText(),
            isSingleBtn = true,
            onDismiss = viewModel::dismissAttendanceReward,
            onConfirm = viewModel::dismissAttendanceReward,
            confirmBtnText = stringResource(R.string.common_confirm),
            iconRes = reward.iconRes()
        )
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.ShowToast -> context.showToast(event.message)
                is HomeEvent.BonusBoxResult -> {
                    showOpenDialog = false
                    // 앱이 모르는 보상만 나오면 비어 있다 (지급은 서버에서 끝남) → 결과 창 없이 닫기만 한다
                    bonusBoxResult = event.items.takeIf { it.isNotEmpty() }?.let { ArrayList(it) }
                }
                is HomeEvent.OpenBonusBoxDialog -> showOpenDialog = true // 오픈 수량 선택 다이얼로그 호출
                is HomeEvent.LevelUpSuccess -> {
                    showLevelUpConfetti = true
                    context.showToast(event.message)
                }
            }
        }
    }

    LoadableScreen(viewModel) {
        Scaffold(
            topBar = {
                Column {
                    HomeTopBar(
                        userName = userName,
                        isAttendanceCompleted = attendanceUiState.isAttendanceCompleted,
                        // 상점 (#890): 화면 이동 버튼이라 연타·나가는 전환 중 클릭을 무시한다 (#672)
                        onShopClick = dropUnlessStarted { navController.navigate(Routes.Shop) },
                        onAttendanceClick = viewModel::openAttendanceDialog
                    )
                    ongoingStudy?.let { study ->
                        OngoingStudyBanner(
                            study = study,
                            onClick = dropUnlessStarted {
                                viewModel.findOngoingSession()?.let { navController.navigate(it.toStudyingRoute()) }
                            }
                        )
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { paddingValues ->
            // 홈 본문 배치 (#376) — 자세한 규칙은 HomeBodyLayout 참고
            // 화면 높이(maxHeight)를 본문 최소 높이로 넘겨, 남는 공간 계산의 기준으로 쓴다
            // 단, 최소 높이는 720dp까지만: 본문이 720dp 이하면 본문 전체를 기준으로 쓰고, 그보다 높으면(태블릿 등) 카드가 과하게 커지지 않게 720dp를 기준으로 계산한다
            // 본문은 위쪽 기준(TopCenter)으로 둬서 태블릿에서도 카드가 날짜 바로 아래에 오게 한다 (#566, 가운데 정렬이면 위쪽이 빔)
            // verticalScroll은 안전장치: 이미지를 최소로 줄여도 안 들어가는 극단적인 경우(큰 글꼴, 분할 화면 등 세로가 매우 짧을 때)에만 실제로 스크롤된다
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    // 상단(topBar) 여백만 적용: 하단바·내비바 여백은 바깥의 BottomBarAwareScreen과 BottomBarScaffold가 처리한다 (#356, #1022)
                    .padding(top = paddingValues.calculateTopPadding())
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.TopCenter
            ) {
                // 간격 모드(compact)는 HomeBodyLayout이 "일반 모드로 화분이 다 들어가는지" 재 보고 정해서 넘겨준다 (#579)
                HomeBodyLayout(
                    modifier = Modifier
                        // 태블릿처럼 넓은 화면에서 카드·아이템 박스가 과하게 늘어나지 않게 최대 너비 제한
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight.coerceAtMost(720.dp))
                        // 좌우 여백 16dp: 앱바 타이틀·다른 탭 본문(내 화분, 마이페이지)과 왼쪽 끝을 맞춤
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) { compact ->
                    MainPlantCard(
                        compact = compact,
                        displayPot = displayPot,
                        studyingPots = studyingPots,
                        potCarouselState = potCarouselState,
                        hasNoPot = hasNoPot,
                        isPotLoadFailed = isPotLoadFailed,
                        todayStudyTime = todayStudyTime,
                        levelUpProgress = uiState.levelUpProgress,
                        levelUpProgressText = uiState.levelUpProgressText,
                        levelUpReady = uiState.levelUpReady,
                        isLoading = uiState.isLoading,
                        onSelectPot = viewModel::confirmPotChange,
                        // 화면 이동은 이 화면이 STARTED 이상일 때만 — 이동하면 이 화면은 바로 CREATED가 되어, 연타·나가는 전환 중 클릭으로 화면이 두 번 쌓이지 않는다 (#672)
                        onStartClick = dropUnlessStarted {
                            val ongoing = viewModel.findOngoingSession()
                            if (ongoing != null) {
                                // 학습은 한 번에 하나만 — 다른 화분을 골라 두었어도 진행 중인 학습으로 보낸다 (#883)
                                if (ongoing.potId != displayPot.id) context.showToast("진행 중인 학습으로 이동해요.")
                                navController.navigate(ongoing.toStudyingRoute())
                            } else if (!hasNoPot) {
                                navController.navigate(
                                    Routes.Studying(
                                        potId = displayPot.id.ifEmpty { "default_pot" },
                                        tagId = displayPot.tagId,
                                        tagName = displayPot.tagName,
                                        title = displayPot.name.ifEmpty { "공부 목표" },
                                        level = "Lv.${displayPot.potLevel}",
                                        potType = displayPot.potType.id
                                    ))
                            }
                        },
                        // 화분 없음·처리 중 가드는 ViewModel에서 한다
                        onLevelUpClick = viewModel::onLevelUpClick,

                        //화분 생성 이동 or 화분 변경 다이얼로그 오픈
                        onChangeOrMakeClick = dropUnlessStarted {
                            if (isPotLoadFailed) {
                                viewModel.retryLoadPots()
                            } else if (hasNoPot) {
                                navController.navigate(Routes.NewBornTree)
                            } else {
                                viewModel.setShowPotChangeDialog(true)
                            }
                        },
                        onRecordClick = dropUnlessStarted {
                            if (!hasNoPot) {
                                navController.navigate(
                                    Routes.StudyPlanDetail(
                                        potId = displayPot.id.ifEmpty { "default_pot" }
                                    )
                                )
                            }
                        } // 상세 기록 이동
                    )
                    HomeItemBoxSection(
                        compact = compact,
                        item = userItem,
                        onItemClick = { clickedType ->
                            // 박스가 없으면 ViewModel이 토스트, 있으면 OpenBonusBoxDialog 이벤트로 다이얼로그를 연다
                            if (clickedType == ItemType.BOX) viewModel.onBonusBoxClick()
                        }
                    )
                }
                //수량 선택 다이얼로그 (별도 창이라 본문 배치와 무관해 HomeBodyLayout 밖에 둔다)
                if (showOpenDialog && canShowBoxDialog) {
                    BonusBoxOpenDialog(
                        ownedCount = userItem.box,
                        maxCount = userItem.box.coerceAtMost(OpenBonusBoxUseCase.MAX_OPEN_COUNT),
                        isOpening = isBoxOpening,
                        onDismiss = {if (!isBoxOpening) showOpenDialog = false },
                        // 서버 응답까지 다이얼로그를 열어 둔다 (isOpening으로 버튼·닫기를 막음, #454)
                        // 성공하면 BonusBoxResult 이벤트에서 닫고, 실패하면 그대로 두어 다시 시도할 수 있게 한다
                        onConfirm = { count -> viewModel.openBoxes(count) }
                    )
                }
            }

            // 화분 변경 다이얼로그
            if (showPotChangeDialog){
                PotChangeDialog(
                    pots = studyingPots,
                    currentPotId = displayPot.id,
                    onPotClick = { pot -> viewModel.confirmPotChange(pot) },
                    onDismiss = { viewModel.setShowPotChangeDialog(false) },
                    onCreateNewClick = dropUnlessStarted {
                        viewModel.setShowPotChangeDialog(false)
                        navController.navigate(Routes.NewBornTree)
                    }
                )
            }
        }

        // 레벨업 확인 다이얼로그 (#678) — 처리 중에는 아래 LoadingDialog도 함께 띄운다
        uiState.levelUpDialog?.let { dialog ->
            LevelUpDialog(
                state = dialog,
                isLoading = uiState.isLoading,
                onConfirm = viewModel::onLevelUpConfirm,
                onDismiss = viewModel::onLevelUpDialogDismiss
            )
        }
        if (uiState.isLoading){
            LoadingDialog()
        }
        bonusBoxResult?.takeIf { canShowBoxDialog }?.let { items ->
            BonusBoxResultDialog(
                items = items,
                onDismiss = { bonusBoxResult = null }
            )
        }
        // 쌓인 학습 보상 (오프라인에서 저장한 세션, 결과 화면을 못 본 세션) — 서버가 지급한 뒤 합쳐서 한 번에 표시 (#453)
        // 복구·출석·박스 창과 겹치지 않도록 다른 창이 없을 때만 띄운다
        val canShowStudyReward = canShowBoxDialog && !showOpenDialog && bonusBoxResult == null
        unseenStudyReward?.takeIf { canShowStudyReward }?.let { reward ->
            BonusBoxResultDialog(
                items = reward.toItemList(),
                title = "학습 보상이 도착했어요!",
                onDismiss = viewModel::confirmUnseenStudyRewards
            )
        }
        if (showLevelUpConfetti) {
            ConfettiOverlay(
                parties = remember { festiveConfettiParties() },
                onFinished = { showLevelUpConfetti = false}
            )
        }
    }
}

private fun AttendanceReward.announceText(): String = when (this) {
    is AttendanceReward.Coin -> "${amount}골드를 획득했어요!"
    is AttendanceReward.ItemReward -> "${type.kor} ${amount}개를 획득했어요!"
}

// 아이템은 학습 결과 보상(StudyRewardSection)과 같은 ItemType.resId, 골드는 출석판과 같은 ic_coin
private fun AttendanceReward.iconRes(): Int = when (this) {
    is AttendanceReward.Coin -> R.drawable.ic_coin
    is AttendanceReward.ItemReward -> type.resId
}

/** 진행 중인 학습 안내 — 누르면 학습 화면으로 돌아간다 (#883) */
@Composable
internal fun OngoingStudyBanner(study: OngoingStudyUiState, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondary,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (study.isPaused) "${study.title} 일시정지 중" else "${study.title} 공부 중",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(text = study.timeText, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                text = "돌아가기",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun PotChangeDialog(
    pots: List<Pot>,
    currentPotId: String,
    onPotClick: (Pot) -> Unit,
    onDismiss: () -> Unit,
    onCreateNewClick: () -> Unit
){
    AlertDialog(
        onDismissRequest = onDismiss,
        // 다이얼로그 배경은 ConfirmDialog와 같은 primaryContainer로 통일 (#643)
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        title = {
            Text(
                text = "화분 변경",
                style = MaterialTheme.typography.headlineMedium, //todo 지정된 스타일로 바꾸거나 스타일 새로 생성하기
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
            ) {
                Text(
                    text = "정원에 있는 다른 공부 화분으로\n변경할 수 있어요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (pots.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "생성된 다른 화분이 없어요.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    // 목록이 비어 있을 때(예: 아직 목록을 한 번도 불러오지 못했을 때)는 안내 문구 아래에 바로 표시
                    NewPotSlot(onClick = onCreateNewClick)
                } else {
                    // weight(fill = false): 목록이 짧으면 내용 높이만큼만, 길면 남은 공간까지만 차지해서
                    // 본문 영역 최대 높이(heightIn(max = 300.dp))를 넘지 않고 그 안에서 스크롤되게 한다
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(pots, key = { it.id }) { pot ->
                            val isSelected = pot.id == currentPotId
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onPotClick(pot) },
                                color = potSlotContainerColor(isSelected),
                                shape = RoundedCornerShape(12.dp),
                                // 다크는 고른 칸과 다른 칸의 배경 밝기가 비슷해(약 1.3:1) 테두리로 구분한다 (#676)
                                border = if (isSelected && LocalIsDarkTheme.current) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text(
                                            text = pot.name.ifEmpty { "이름 없는 화분" },
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "태그: ${pot.tagName.ifEmpty { "없음" }}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Text(
                                        text = "Lv.${pot.potLevel}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if(isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSecondary
                                    )
                                }
                            }
                        }
                        // 목록 마지막 칸: 목록이 길면 끝까지 스크롤해야 보이는 새 화분 생성 칸
                        item {
                            NewPotSlot(onClick = onCreateNewClick)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) {
                Text(stringResource(R.string.common_cancel), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondary)
            }
        },
        shape = RoundedCornerShape(24.dp)
    )
}

// 화분 변경 다이얼로그의 칸 배경색 (화분 칸, 새 화분 만들기 칸 공용)
// 라이트는 surfaceVariant(sub2)·secondary(sub_green1)로 기존과 같고,
// 다크의 surfaceVariant는 다이얼로그 배경(primaryContainer)과 거의 같아 칸이 보이지 않으므로 화면 배경색(background)을 쓴다 (#643, #676)
@Composable
private fun potSlotContainerColor(isSelected: Boolean): Color = when {
    isSelected -> MaterialTheme.colorScheme.secondary
    LocalIsDarkTheme.current -> MaterialTheme.colorScheme.background
    else -> MaterialTheme.colorScheme.surfaceVariant
}

// 화분 변경 다이얼로그의 '+ 새로운 화분 만들기' 칸 (화분 칸과 같은 모양)
@Composable
private fun NewPotSlot(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = potSlotContainerColor(isSelected = false),
        shape = RoundedCornerShape(12.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "+ 새로운 화분 만들기",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}


@Composable
fun HomeTopBar(
    userName: String,
    isAttendanceCompleted: Boolean,
    onShopClick: () -> Unit,
    onAttendanceClick: () -> Unit
) {
    val displayName = if (userName.isBlank()) "사용자" else userName

    //오늘 날짜 표출
    val currentDate = LocalDate.now()
    val year = currentDate.year
    val month = currentDate.monthValue
    val day = currentDate.dayOfMonth
    val dayOfWeek = currentDate.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)
    val dateString = "${year}년 ${month}월 ${day}일 ${dayOfWeek}"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 왼쪽 16dp: 다른 탭 앱바(TabTopBar)와 같은 여백
                // 오른쪽 8dp: IconButton 안쪽 여백(48dp 중 그림 32dp → 8dp)과 합쳐
                // 아이콘 그림 끝 여백이 왼쪽과 같은 16dp가 되도록 함
                // (offset으로 밀면 레이아웃 자리는 그대로라 타이틀 쪽에 빈 공간이 생김)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 크기는 다른 탭 앱바(TabTopBar)와 같은 displayLarge 기본값(22sp). 닉네임이 넘칠 때만 닉네임을 줄인다 (#876)
            // 닉네임과 " 정원"을 나눠 닉네임만 줄이고 말줄임 처리 → 좁은 기기·긴 닉네임에서도 " 정원"은 항상 보임
            Row(
                modifier = Modifier
                    .weight(1f)
                    // Text가 두 개라 TalkBack이 끊어 읽지 않도록 하나로 묶음
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 닉네임이 넘칠 때만 NICKNAME_MIN_FONT_SIZE까지 줄이고, 그래도 넘치면 말줄임한다 (#876)
                // 들어가면 다른 탭 앱바와 같은 크기 그대로다. " 정원"은 줄이지 않는다
                FitOneLineText(
                    text = displayName,
                    // fill = false: 짧은 닉네임일 때 " 정원"이 오른쪽 끝으로 밀려나지 않게 함
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.displayLarge,
                    minFontSize = NICKNAME_MIN_FONT_SIZE,
                    color = MaterialTheme.colorScheme.primary,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = " 정원",
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
            }
            IconButton(onClick = onShopClick) {
                // 투톤 색상은 drawable에 직접 지정 (출석체크 아이콘과 같은 방식)
                // 그림이 차지하는 비율이 출석체크보다 작아 35dp로 시각적 크기를 맞춤
                Image(
                    painter = painterResource(id = R.drawable.ic_shop),
                    contentDescription = "상점",
                    modifier = Modifier.size(35.dp)
                )
            }
            IconButton(onClick = onAttendanceClick) {
                Image(
                    painter = painterResource(
                        id = if (isAttendanceCompleted) {
                            R.drawable.plant_attendance_checked
                        } else {
                            R.drawable.plant_attendance_before
                        }
                    ),
                    contentDescription = "출석 체크",
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(15.dp))
        Text(
            text = dateString,
            // 날짜가 길어져도(글꼴 크게 설정 등) 화면 끝에 붙지 않도록 좌우 16dp (앱바 타이틀 여백과 동일)
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 홈 앱바 닉네임을 줄일 수 있는 가장 작은 글자 크기 (#876)
 * 앱바 타이틀(displayLarge 22sp)보다 너무 작아지지 않게 16sp까지만 줄이고, 그래도 넘치면 말줄임한다
 * (sp라 시스템 글꼴 크기를 키우면 이 최소 크기도 함께 커진다)
 */
private val NICKNAME_MIN_FONT_SIZE = 16.sp

/**
 * 반 폭 버튼("화분 변경"·"공부 기록")의 안쪽 여백 (#876)
 * M3 기본(좌우 24dp, 위아래 8dp)에서 좌우만 12dp로 줄여 글자 자리를 넓힌다
 * → 반 폭에 한 줄로 들어가는 글꼴 크기가 커져, 위아래로 쌓는 경우([SideBySideOrStacked])가 줄어든다
 * 글자는 버튼 가운데에 있고 버튼 크기는 반 폭·최소 높이로 정해져, 기본 글꼴에서는 보이는 모양이 같다
 */
private val HALF_WIDTH_BUTTON_PADDING = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

/**
 * 자식 둘을 반 폭씩 가로로 놓되, 어느 하나라도 반 폭에 다 들어가지 않으면 전체 폭으로 위아래로 쌓는다 (#876)
 * "들어간다" = 자식의 maxIntrinsicWidth(버튼이면 글자 한 줄 폭 + 안쪽 여백) ≤ 반 폭
 * → 큰 글꼴·좁은 화면에서 버튼 글자가 두 줄로 넘어가지 않고, 기본 글꼴에서는 예전 Row(weight 1f씩)와 같은 가로 배치
 *
 * MainPlantCard 안에서 쓰므로 SubcomposeLayout 없이 intrinsic 크기도 같은 기준으로 계산한다
 * (HomeBodyLayout이 카드 최소 높이를 minIntrinsicHeight로 재기 때문, #376)
 */
@Composable
private fun SideBySideOrStacked(
    horizontalGap: Dp,
    verticalGap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val measurePolicy = remember(horizontalGap, verticalGap) { SideBySideOrStackedMeasurePolicy(horizontalGap, verticalGap) }
    Layout(content = content, modifier = modifier, measurePolicy = measurePolicy)
}

private class SideBySideOrStackedMeasurePolicy(
    private val horizontalGap: Dp,
    private val verticalGap: Dp
) : MeasurePolicy {

    /** 가로 배치일 때 한 칸 폭. 폭이 정해지지 않았으면(Infinity) null */
    private fun Density.halfWidth(width: Int): Int? =
        if (width == Constraints.Infinity) null else ((width - horizontalGap.roundToPx()) / 2).coerceAtLeast(0)

    private fun Density.sideBySide(measurables: List<IntrinsicMeasurable>, width: Int): Boolean {
        val half = halfWidth(width) ?: return true
        return measurables.all { it.maxIntrinsicWidth(Constraints.Infinity) <= half }
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val width = constraints.maxWidth
        if (sideBySide(measurables, width)) {
            // 폭이 정해지지 않은 경우(실제 화면에는 없음)는 자식 원래 폭으로 놓는다
            val half = halfWidth(width)
            val placeables = measurables.map {
                it.measure(if (half == null) Constraints() else Constraints.fixedWidth(half))
            }
            val layoutWidth = if (half == null) {
                placeables.sumOf { it.width } + horizontalGap.roundToPx() * (placeables.size - 1).coerceAtLeast(0)
            } else {
                width
            }
            val height = placeables.maxOfOrNull { it.height } ?: 0
            return layout(layoutWidth, height) {
                var x = 0
                placeables.forEachIndexed { index, placeable ->
                    // 마지막 칸은 오른쪽 끝에 붙인다 (반 폭을 내림한 1px이 칸 사이 간격으로 가게)
                    val left = if (index == placeables.lastIndex && half != null) layoutWidth - placeable.width else x
                    placeable.placeRelative(left, 0)
                    x += placeable.width + horizontalGap.roundToPx()
                }
            }
        }
        val gap = verticalGap.roundToPx()
        val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }
        val height = placeables.sumOf { it.height } + gap * (placeables.size - 1).coerceAtLeast(0)
        return layout(width, height) {
            var y = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(0, y)
                y += placeable.height + gap
            }
        }
    }

    private fun IntrinsicMeasureScope.intrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
        childHeight: (IntrinsicMeasurable, Int) -> Int
    ): Int {
        if (sideBySide(measurables, width)) {
            val half = halfWidth(width) ?: Constraints.Infinity
            return measurables.maxOfOrNull { childHeight(it, half) } ?: 0
        }
        return measurables.sumOf { childHeight(it, width) } + verticalGap.roundToPx() * (measurables.size - 1).coerceAtLeast(0)
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width) { m, w -> m.minIntrinsicHeight(w) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width) { m, w -> m.maxIntrinsicHeight(w) }

    // 가장 좁게 놓는 방법은 위아래로 쌓기 → 자식 중 가장 넓은 최소 폭
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0

    // 모든 칸이 같은 반 폭에 한 줄로 들어가는 가장 좁은 폭 (measure가 칸을 똑같이 나누므로 가장 넓은 자식 기준)
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        (measurables.maxOfOrNull { it.maxIntrinsicWidth(height) } ?: 0) * measurables.size +
            horizontalGap.roundToPx() * (measurables.size - 1).coerceAtLeast(0)
}

/**
 * 홈 메인카드
 * 주의: HomeBodyLayout이 카드 최소 높이를 intrinsic(minIntrinsicHeight)으로 계산한다 (#376).
 * 카드 안에 LazyRow/LazyColumn, BoxWithConstraints 같은 SubcomposeLayout 기반 컴포넌트를 넣으면
 * 컴파일은 되지만 홈 화면을 열 때 런타임 크래시가 나므로 넣지 말 것.
 */
@Composable
internal fun MainPlantCard(
    displayPot: Pot,
    studyingPots: List<Pot> = emptyList(),
    hasNoPot: Boolean,
    // null: 조회 중
    todayStudyTime: String?,
    levelUpProgress: Float,
    levelUpProgressText: String,
    levelUpReady: Boolean,
    isLoading: Boolean,
    onSelectPot: (Pot) -> Unit = {},
    onStartClick: () -> Unit,
    onLevelUpClick: () -> Unit,
    onChangeOrMakeClick: () -> Unit,
    onRecordClick: () -> Unit,
    // 화면 높이가 모자랄 때 여백·간격을 줄이는 모드 (#376)
    compact: Boolean = false,
    // 화분 목록을 불러오지 못함 (#873). hasNoPot과 같은 배치에 문구만 바꾸고, "화분 생성" 자리에 "다시 시도"를 둔다
    // → 화분이 있는 사용자가 화분이 사라진 것으로 오해하지 않게 한다. true면 hasNoPot도 true여야 한다
    isPotLoadFailed: Boolean = false,
    potCarouselState: PotCarouselState = rememberPotCarouselState(displayPot.id)
) {
    // 카드 높이는 HomeBodyLayout이 정해 준다 (남는 세로 공간만큼 카드가 늘어남, #566)
    // 그래서 wrapContentHeight를 쓰지 않는다: 쓰면 받은 높이를 무시하고 내용 크기로 줄어든다
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondary
        ),
        //border = BorderStroke(1.dp, primary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 카드가 늘어난 만큼 채운다 (#566)
                .fillMaxHeight()
                .padding(horizontal = 20.dp, vertical = 14.dp.compactIf(compact)),
            // 위: 태그·이름 / 가운데: 이미지 영역(남는 높이를 모두 차지) / 아래: 학습 시간·진행 바·버튼 묶음 (#680)
            // → 카드가 늘어나면 이미지 영역만 넓어지고, 버튼 묶음은 카드 바닥에 붙는다
            // → 요소 사이 간격은 예전 값 그대로라 카드 최소 높이(minIntrinsicHeight)는 바뀌지 않는다
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            //상단 태그
            if(!hasNoPot && displayPot.tagName.isNotEmpty()){
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = displayPot.tagName,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp.compactIf(compact)))
            }
            // 화분 이름은 한 줄 + 말줄임 (#876)
            // 화분 없음 문구는 잘리면 안내가 끊기므로 예전처럼 줄바꿈한다
            // 카드가 intrinsic으로 재지므로 FitOneLineText(BoxWithConstraints)는 쓰지 않는다
            Text(
                text = when {
                    isPotLoadFailed -> "화분을 불러오지 못했어요"
                    hasNoPot -> "공부 화분이 없어요"
                    else -> displayPot.name.ifEmpty { "실험용" }
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = if (hasNoPot) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp.compactIf(compact)))

            // 이미지 칸은 간격 모드에서만 줄어든다 (최대 크기 → 최소 크기, #376)
            // 일반 모드는 최소 = 최대라 항상 최대 크기: HomeBodyLayout이 최대 크기로 다 들어갈 때만 일반 모드를 고르기 때문 (#579)
            // 이미지 영역: weight(1f)로 카드 안 다른 요소를 다 놓고 남은 높이를 모두 차지하고, 이미지는 그 안 가운데에 둔다 (#680)
            // → 이미지 칸 자체는 영역 높이 안에서 최소~최대 크기 사이로 정해진다 (shrinkableImageHeight)
            // → 영역의 최소 높이(minIntrinsicHeight)는 Box가 이미지 칸 최소 높이를 그대로 돌려줘 예전과 같다
            if (hasNoPot) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        // 로고는 원형 배경이 칸을 꽉 채워 100dp로도 화분 칸 170dp와 보이는 크기가 비슷하므로 100dp 유지 (#476)
                        // 원형 배경이라 높이에 맞춰 정사각형 유지
                        modifier = Modifier
                            .shrinkableImageHeight(min = if (compact) 40.dp else 100.dp, max = 100.dp)
                            .aspectRatio(1f, matchHeightConstraintsFirst = true),
                        contentAlignment = Alignment.Center
                    ){
                        LogoImage()
                    }
                }
            } else {
                PotCarousel(
                    displayPot = displayPot,
                    pots = studyingPots,
                    state = potCarouselState,
                    onSelectPot = onSelectPot,
                    compact = compact,
                    bottomSpace = 8.dp.compactIf(compact),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(8.dp.compactIf(compact)))

            // 여기부터 아래 묶음 (학습 시간·진행 바·버튼): 이미지 영역이 남는 높이를 가져가 카드 바닥에 붙는다 (#680)

            // 화분 하나의 오늘 총 학습 시간
            Text(
                text = "오늘 학습 시간",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondary,
            )
            Spacer(modifier = Modifier.height(2.dp.compactIf(compact)))
            // 조회 중(null)에는 같은 스타일의 0으로 자리만 차지하고 글자를 숨긴다 (#584)
            // → 첫 화면에서 0이 먼저 보였다가 실제 값으로 바뀌지 않고, 카드 높이도 그대로 유지됨
            // 화분 없음은 조회가 없으므로 바로 0
            // alpha는 화면에서만 숨기므로, 숨긴 동안 TalkBack이 자리용 0을 읽지 않게 접근성 정보도 비운다
            // 화분 목록 조회 실패면 학습 시간을 알 수 없으므로 0 대신 숨긴다 (#873)
            val studyTimeText = when {
                isPotLoadFailed -> null
                hasNoPot -> ZERO_STUDY_TIME
                else -> todayStudyTime
            }
            Text(
                text = studyTimeText ?: ZERO_STUDY_TIME,
                modifier = Modifier
                    .alpha(if (studyTimeText == null) 0f else 1f)
                    .then(if (studyTimeText == null) Modifier.clearAndSetSemantics { } else Modifier),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
            Spacer(modifier = Modifier.height(5.dp.compactIf(compact)))

            if (!hasNoPot) {
                Spacer(modifier = Modifier.height(8.dp.compactIf(compact)))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 한 줄에 안 들어가면 진행 값을 통째로 다음 줄로 내린다 (#843)
                    LevelUpProgressHeader(
                        progressText = levelUpProgressText,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(4.dp.compactIf(compact)))
                    LinearProgressIndicator(
                        progress = { levelUpProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        drawStopIndicator = {}
                    )
                }

                Spacer(modifier = Modifier.height(8.dp.compactIf(compact)))

                // 학습 시간 부족·최고 레벨이면 비활성처럼만 표시 — enabled=false면 클릭이 막혀 확인 다이얼로그·안내를 띄울 수 없으므로
                // 누르면 ViewModel이 확인 다이얼로그를 열거나(최고 레벨·완료 화분은 토스트) 한다 (#678). 실제로 막는 것은 처리 중일 때뿐
                Button(
                    onClick = onLevelUpClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (levelUpReady) 1f else 0.38f)
                        // alpha는 시각 표시뿐이라 TalkBack에 상태를 따로 알림
                        .semantics { if (!levelUpReady) stateDescription = LEVEL_UP_NOT_READY_STATE_DESCRIPTION },
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text("화분 레벨업", style = MaterialTheme.typography.titleMedium, color = textColorOnPrimary(isPrimary = !isLoading))
                }
            }

            Spacer(modifier = Modifier.height(5.dp.compactIf(compact)))


            //공부 시작 버튼
            Button(
                onClick = onStartClick,
                modifier = Modifier.fillMaxWidth(),
                enabled = !hasNoPot
            ) {
                Text("공부 시작", style = MaterialTheme.typography.titleMedium, color = textColorOnPrimary(isPrimary = !hasNoPot))
            }

            Spacer(modifier = Modifier.height(5.dp.compactIf(compact)))

            //화분변경 / 기록 버튼: 반 폭에 한 줄로 들어가면 가로 배치, 아니면 위아래로 쌓는다 (#876)
            SideBySideOrStacked(
                horizontalGap = 8.dp,
                verticalGap = 5.dp.compactIf(compact),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onChangeOrMakeClick,
                    contentPadding = HALF_WIDTH_BUTTON_PADDING
                ) {
                    Text(
                        when {
                            isPotLoadFailed -> stringResource(R.string.common_retry)
                            hasNoPot -> "화분 생성"
                            else -> "화분 변경"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                OutlinedButton(
                    onClick = onRecordClick,
                    enabled = !hasNoPot,
                    contentPadding = HALF_WIDTH_BUTTON_PADDING
                ) {
                    Text("공부 기록", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
fun HomeItemBoxSection(
    item: Item,
    onItemClick: (ItemType) -> Unit,
    // 화면 높이가 모자랄 때 여백·아이콘을 줄이는 모드 (#376)
    compact: Boolean = false
) {
    val displayItems = listOf(
        ItemType.HEART to item.heart,
        ItemType.SUN to item.sun,
        ItemType.WATER to item.water,
        ItemType.FERTILIZER to item.fertilizer,
        ItemType.NUTRIENT to item.nutrient,
        ItemType.BOX to item.box
    )

    // 왼쪽 위 아이템 총 개수 문구("아이템 : N개")는 없앴다: 개수는 각 칸 배지로 보인다 (#680)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        // 상단 MainPlantCard와 같은 배경색으로 통일
        color = MaterialTheme.colorScheme.secondary
    ) {
        // 6개를 한 줄에 놓는다 (#387)
        // 칸 폭은 화면 폭을 6등분하되, ITEM_MIN_WIDTH보다 좁아지는 화면에서는 최소 폭을 지키고 가로 스크롤로 넘긴다
        // (BoxWithConstraints는 SubcomposeLayout이지만, HomeBodyLayout은 아이템박스를 intrinsic 없이 바로 measure하므로 괜찮다)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                // "?" 줄이 위쪽 여백을 겸해 위는 아래보다 좁게 둔다 (#845)
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp.compactIf(compact),
                    bottom = 10.dp.compactIf(compact)
                )
        ) {
            // 재료 얻는 방법 안내 (#845) — 박스 칸 누름과 섞이지 않게 아이템 줄과 겹치지 않는 자리에 둔다
            MaterialGuideButton(modifier = Modifier.align(Alignment.TopEnd))

            val density = LocalDensity.current
            val gapPx = with(density) { ITEM_GAP.roundToPx() }
            // px 단위로 내림해서 6칸 + 간격 합이 폭을 넘지 않게 한다 (반올림 오차로 1px짜리 스크롤이 생기는 것 방지)
            val fitWidthPx = (constraints.maxWidth - gapPx * (displayItems.size - 1)) / displayItems.size
            // 칸은 가장 긴 이름 줄("영양제"·"보너스" 등)이 한 줄에 다 들어가는 폭보다 좁아지지 않는다 (#876)
            // 시스템 글꼴을 키워 이름이 6등분 폭보다 길어지면 칸이 넓어지고, 위 6칸 합이 폭을 넘어 가로 스크롤로 넘긴다
            // 기본 글꼴에서는 이름(10sp)이 ITEM_MIN_WIDTH 안에 들어가 지금과 같다
            val labelWidth = rememberItemLabelWidth(displayItems.map { it.first })
            val itemWidth = maxOf(with(density) { fitWidthPx.toDp() }, ITEM_MIN_WIDTH, labelWidth)
            val scrollState = rememberScrollState()

            Column(
                modifier = Modifier.padding(top = MATERIAL_GUIDE_BUTTON_SIZE),
                verticalArrangement = Arrangement.spacedBy(6.dp.compactIf(compact))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState),
                    horizontalArrangement = Arrangement.spacedBy(ITEM_GAP)
                ) {
                    displayItems.forEach { (type, count) ->
                        HomeItemTile(
                            type = type,
                            count = count,
                            compact = compact,
                            // 박스만 클릭해서 개봉, 나머지 아이템은 클릭 동작 없음
                            onClick = if (type == ItemType.BOX) {
                                { onItemClick(type) }
                            } else {
                                null
                            },
                            modifier = Modifier.width(itemWidth)
                        )
                    }
                }
                // 좁은 화면에서 스크롤이 생길 때만, 옆으로 더 있다는 걸 알려주는 스크롤바를 보여준다
                if (scrollState.maxValue > 0) {
                    HorizontalScrollIndicator(scrollState = scrollState)
                }
            }
        }
    }
}

/** 아이템 칸 사이 간격 (#387) */
private val ITEM_GAP = 4.dp

/**
 * [types]의 이름 줄([homeItemLabelLines]) 가운데 가장 긴 줄을 한 줄로 그린 폭 + 좌우 여유 (#876)
 * 지금 글꼴 크기(LocalDensity의 fontScale)로 잰다
 */
@Composable
private fun rememberItemLabelWidth(types: List<ItemType>): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = homeItemLabelLineStyle()
    return remember(types, style, density, textMeasurer) {
        val maxLinePx = types.flatMap(::homeItemLabelLines).maxOfOrNull { line ->
            textMeasurer.measure(text = line, style = style, maxLines = 1, softWrap = false).size.width
        } ?: 0
        with(density) { maxLinePx.toDp() } + ITEM_LABEL_SIDE_SPACE * 2
    }
}

/** 칸 폭을 이름 폭에 맞출 때 이름 좌우에 두는 여유 (#876). ITEM_MIN_WIDTH의 좌우 여유 1dp와 같다 */
private val ITEM_LABEL_SIDE_SPACE = 1.dp

/**
 * 아이템 한 칸의 최소 폭 (#387)
 * 타일(최대 40dp) + 좌우 여유 1dp씩. 기본 글꼴에서는 10sp 이름("영양제")도 이 폭 안에 들어간다.
 * 글꼴을 키워 이름이 더 길어지면 칸 폭은 이름 폭을 따른다 ([rememberItemLabelWidth], #876)
 * (배지는 타일 안 오른쪽 아래에 두므로 이 여유를 쓰지 않는다)
 * 6칸이 이보다 좁아지는 화면(기기 폭 약 328dp 미만 = 6×42 + 간격 20 + 좌우 여백 56)에서는 가로 스크롤로 바뀐다.
 */
private val ITEM_MIN_WIDTH = 42.dp

/** 박스 타일 위 "열기" 문구가 들어갈 자리. 모든 칸에 똑같이 둬서 아이콘 줄을 맞춘다 (#387) */
private val BOX_CTA_SPACE = 8.dp

/**
 * 아이템 타일 한 칸: 정사각형 배경 + 아이콘 + 우측 하단 개수 배지, 아래에 이름 (#387)
 * 박스(클릭 가능)는 상단 "열기" 문구로 다른 아이템과 구분한다
 */
@Composable
private fun HomeItemTile(
    type: ItemType,
    count: Int,
    compact: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val tileMaxSize = if (compact) 36.dp else 40.dp
    val showOpenCta = onClick != null && count > 0
    // 화면 읽기용 설명: 칸 하나를 "정성 3개"처럼 한 번에 읽게 한다
    // 배지는 99개를 넘으면 "99+"로 보이지만, 읽을 때는 실제 개수를 읽어준다
    val accessibilityLabel = "${type.kor} ${count.coerceAtLeast(0)}개"

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            // 칸 안의 아이콘·배지·이름·"열기"를 하나로 묶고 위 설명만 읽게 한다 (안쪽 요소는 clearAndSetSemantics로 비움)
            // 박스 칸은 아래 clickable의 클릭 동작·onClickLabel이 같은 노드에 함께 남는다
            .semantics(mergeDescendants = true) { contentDescription = accessibilityLabel }
            .let { baseModifier ->
                if (onClick != null) {
                    baseModifier.clickable(
                        onClickLabel = "${type.kor} 열기",
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    baseModifier
                }
            }
            .padding(top = BOX_CTA_SPACE, bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp.compactIf(compact))
    ) {
        Box(
            // widthIn을 fillMaxWidth보다 먼저 둬야 최대 크기가 적용된다
            // (반대 순서면 fillMaxWidth가 최소 폭을 칸 폭으로 고정해 widthIn(max)가 무시됨)
            modifier = Modifier
                .widthIn(max = tileMaxSize)
                .fillMaxWidth()
                .aspectRatio(1f)
                // 칸 전체 설명(accessibilityLabel)과 겹치지 않게 타일 안 글자·아이콘은 따로 읽지 않는다
                .clearAndSetSemantics { }
        ) {
            // 배경만 둥글게 자른다: 배지·"열기" 문구는 이 Box 밖(형제)에 두어 clip에 잘리지 않게 한다
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = type.resId),
                    // 칸 전체 설명(accessibilityLabel)에 이름이 들어가므로 아이콘은 따로 설명하지 않는다
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(0.7f)
                )
            }
            if (showOpenCta) {
                BoxOpenCta(modifier = Modifier.align(Alignment.TopCenter))
            }
            // 배지는 타일 안 오른쪽 아래에 둔다
            // 바깥으로 빼면 칸이 최소 폭(42dp)일 때 칸의 clip(가운데 정렬이라 오른쪽 여유 1dp)에 잘린다 (#573 리뷰)
            ItemCountBadge(
                count = count,
                modifier = Modifier.align(Alignment.BottomEnd)
            )
        }
        // 이름 자리는 모든 칸을 2줄 높이로 맞추고 글자를 세로 가운데에 둔다
        // → 1줄 이름(정성·햇빛…)이 "보너스" / "박스" 두 줄 사이 가운데 선에 맞춰 일자로 놓인다
        // 높이는 한 줄 높이를 dp로 바꾼 뒤 줄 수를 곱한다.
        // Android 14+는 글꼴을 키울 때 큰 sp일수록 덜 커져서(비선형), 28sp를 한 번에 바꾸면 실제 두 줄 높이보다 작아져
        // 글꼴 2배에서 1줄 이름이 약 5dp 위로 어긋났다 (#573 리뷰)
        Box(
            modifier = Modifier.heightIn(
                min = with(LocalDensity.current) { ITEM_LABEL_LINE_HEIGHT.toDp() * ITEM_LABEL_LINE_SLOTS }
            ),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // 줄마다 따로 그리고 각 줄은 1줄 + 말줄임으로 둔다
                // 한 Text에 maxLines = 2를 주면, 좁은 화면 + 큰 글꼴에서 "보너 / 스…"처럼 글자 중간에서 줄이 넘어가
                // "박스"가 사라졌다 (#573 리뷰)
                homeItemLabelLines(type).forEach { line ->
                    Text(
                        text = line,
                        // 칸 전체 설명(accessibilityLabel)과 겹치지 않게 이름은 따로 읽지 않는다
                        modifier = Modifier.clearAndSetSemantics { },
                        style = homeItemLabelLineStyle(),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        // 칸 폭은 가장 긴 이름 줄이 들어가게 정하므로(HomeItemBoxSection, #876) 보통은 말줄임되지 않는다
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** 아이템 이름 한 줄 높이 (#387) */
private val ITEM_LABEL_LINE_HEIGHT = 14.sp

/**
 * 아이템 이름 한 줄의 글자 스타일 (#387)
 * 칸 폭을 정할 때 이름 폭을 재는 데도 같은 스타일을 쓴다 (#876)
 */
@Composable
// 이 파일은 java.time의 TextStyle도 import하고 있어 Compose TextStyle은 전체 경로로 쓴다
private fun homeItemLabelLineStyle(): androidx.compose.ui.text.TextStyle =
    MaterialTheme.typography.homeItemLabel.copy(
        lineHeight = ITEM_LABEL_LINE_HEIGHT,
        // 1줄짜리 Text는 기본으로 줄 높이의 위아래 여백을 잘라내서 "보너스" / "박스" 사이가 좁아진다.
        // 잘라내지 않아 줄마다 ITEM_LABEL_LINE_HEIGHT 높이를 그대로 쓴다
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None
        )
    )

/** 아이템 이름 자리 높이에 쓰는 줄 수. "보너스" / "박스"가 2줄이라 모든 칸의 이름 자리를 2줄 높이로 맞춘다 (#387) */
private const val ITEM_LABEL_LINE_SLOTS = 2

// 레벨업 버튼이 비활성처럼 보일 때(학습 시간 부족·최고 레벨, 다이얼로그에서는 재료 부족 포함) TalkBack이 읽는 상태
// 홈 버튼과 레벨업 다이얼로그(LevelUpDialog) 버튼이 함께 쓴다
internal const val LEVEL_UP_NOT_READY_STATE_DESCRIPTION = "조건 미충족"

/**
 * 홈 타일에 쓰는 이름을 줄 단위로 나눈 목록 (#387)
 * 보너스 박스 이름(ItemType.kor, "보너스 박스" 10sp 기준 약 52dp)은 한 칸(최소 42dp)에 한 줄로 들어가지 않아
 * 띄어쓰기 자리에서 나눠 2줄로 쓴다. 이름에 띄어쓰기가 없으면 1줄이 되고, 넘치면 말줄임된다.
 * 줄마다 1줄 + 말줄임으로 그리므로, 한 줄이 넘치면 그 줄만 "보…"처럼 줄어들고 다음 줄("박스")은 남는다.
 */
private fun homeItemLabelLines(type: ItemType): List<String> =
    if (type == ItemType.BOX) type.kor.split(" ") else listOf(type.kor)

/** "열기" 문구가 위아래로 움직이는 횟수 (#573 리뷰: 홈에 있는 내내 움직이지 않게 제한) */
private const val BOX_CTA_BOUNCE_COUNT = 3

/**
 * 보너스 박스 타일 위 "열기" 문구 (#387)
 * 처음 나타날 때 위로 2dp 올라갔다 내려오기를 BOX_CTA_BOUNCE_COUNT번 반복해 눌러서 열 수 있다는 걸 알려주고 멈춘다.
 * 홈에 다시 들어오거나 박스가 0개 → 1개 이상이 되어 다시 나타나면 처음부터 다시 움직인다.
 */
@Composable
private fun BoxOpenCta(modifier: Modifier = Modifier) {
    val bounce = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        repeat(BOX_CTA_BOUNCE_COUNT) {
            bounce.animateTo(-2f, animationSpec = tween(durationMillis = 600))
            bounce.animateTo(0f, animationSpec = tween(durationMillis = 600))
        }
    }
    Box(
        modifier = modifier
            // 타일 위쪽 가장자리에 걸치게 6dp 올린다
            // 위아래로 움직이는 2dp까지 더해도 BOX_CTA_SPACE(8dp) 안이라 칸의 clip에 잘리지 않는다
            .offset(y = -6.dp)
            // 위치는 그대로 두고 그리기만 움직여 레이아웃을 다시 계산하지 않게 한다
            .graphicsLayer { translationY = bounce.value.dp.toPx() }
            .clip(RoundedCornerShape(percent = 50))
            // 색은 배지와 같은 이유로 tertiary 바탕 + primaryContainer 글자 (ItemCountBadge 주석 참고)
            .background(MaterialTheme.colorScheme.tertiary)
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = "열기",
            style = fixedSizeTileTextStyle(),
            color = MaterialTheme.colorScheme.primaryContainer,
            maxLines = 1
        )
    }
}

/**
 * 가로 스크롤 위치를 보여주는 얇은 스크롤바 (#387)
 * 막대 길이 = 보이는 폭 / 전체 폭, 위치 = 현재 스크롤 비율. 스크롤 값은 그리기 단계에서만 읽어 스크롤 중 재구성을 피한다
 */
@Composable
private fun HorizontalScrollIndicator(
    scrollState: ScrollState,
    modifier: Modifier = Modifier
) {
    // primary는 라이트 모드에서 아이템 박스 배경(secondary)과 대비가 약 2.0:1이라 막대가 잘 안 보여 tertiary 사용
    // (대비 계산값: 라이트 약 3.3:1, 다크 약 10.3:1)
    val trackColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
    val thumbColor = MaterialTheme.colorScheme.tertiary
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .drawBehind {
                val total = scrollState.maxValue + scrollState.viewportSize
                if (total <= 0 || scrollState.maxValue <= 0) return@drawBehind
                val radius = CornerRadius(size.height / 2)
                drawRoundRect(color = trackColor, cornerRadius = radius)
                val thumbWidth = size.width * scrollState.viewportSize / total
                val thumbX = (size.width - thumbWidth) * scrollState.value / scrollState.maxValue
                drawRoundRect(
                    color = thumbColor,
                    topLeft = Offset(thumbX, 0f),
                    size = Size(thumbWidth, size.height),
                    cornerRadius = radius
                )
            }
    )
}

/** 아이템 개수 배지: 0개도 표시하고, 99개를 넘으면 "99+"로 줄인다 (#387) */
@Composable
private fun ItemCountBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            // 한 자리일 때는 원, 두 자리 이상이면 가로로 늘어나는 알약 모양
            .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
            .clip(RoundedCornerShape(percent = 50))
            // primary + onPrimary는 라이트 글자 대비가 약 2.2:1로 10dp 글자에는 낮다 (#573 리뷰)
            // tertiary 바탕 + primaryContainer(타일 배경색) 글자로 바꿔 라이트 약 3.7:1, 다크 약 8.3:1 (대비 계산값)
            // primaryContainer는 원래 배경용 색이지만, 배지 글자가 타일 배경과 같은 색으로 뚫려 보이게 하려고 글자색으로 쓴다
            .background(MaterialTheme.colorScheme.tertiary)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = formatItemBadgeCount(count),
            style = fixedSizeTileTextStyle(),
            color = MaterialTheme.colorScheme.primaryContainer,
            maxLines = 1
        )
    }
}

/**
 * 타일 위에 겹쳐 그리는 배지·"열기" 문구용 글자 스타일 (#387)
 * 크기를 dp로 고정해 시스템 글꼴 크기를 키워도 커지지 않게 한다.
 * 타일(최대 40dp)이 고정 크기라 글꼴 2배에서는 "99+"·"열기"가 칸 밖으로 넘쳐 잘렸기 때문 (아이템 이름은 글꼴 크기를 따른다)
 */
@Composable
// 이 파일은 java.time의 TextStyle도 import하고 있어 Compose TextStyle은 전체 경로로 쓴다
private fun fixedSizeTileTextStyle(): androidx.compose.ui.text.TextStyle = with(LocalDensity.current) {
    MaterialTheme.typography.titleSmall.copy(fontSize = 10.dp.toSp(), lineHeight = 12.dp.toSp())
}

/** 배지에 표시할 개수 문자열. 음수(비정상 데이터)는 0으로 표시 */
private fun formatItemBadgeCount(count: Int): String = when {
    count > 99 -> "99+"
    count < 0 -> "0"
    else -> count.toString()
}

@Preview(showBackground = true, name = "아이템 박스 - 일반 360dp", widthDp = 360)
@Preview(showBackground = true, name = "아이템 박스 - 작은 기기 320dp (가로 스크롤)", widthDp = 320)
@Preview(showBackground = true, name = "아이템 박스 - 태블릿 800dp", widthDp = 800)
@Composable
private fun HomeItemBoxSectionPreview() {
    PlantTheme {
        // 홈 본문과 같은 좌우 여백 16dp
        // 태블릿 미리보기는 홈 본문의 최대 너비(480dp) 제한 없이 그려, 타일 최대 크기 제한만 확인한다
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            HomeItemBoxSection(
                // 0개, 한 자리, 두 자리, 99, 100 이상(99+) 배지를 한 번에 확인
                item = Item(heart = 0, sun = 3, water = 12, fertilizer = 99, nutrient = 100, box = 1500),
                onItemClick = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "아이템 박스 - 간격 모드 360dp, 박스 0개", widthDp = 360)
@Composable
private fun HomeItemBoxSectionCompactPreview() {
    PlantTheme {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            HomeItemBoxSection(
                // 박스 0개: "열기" 문구가 없어야 한다
                item = Item(heart = 1, sun = 0, water = 5, fertilizer = 0, nutrient = 2, box = 0),
                onItemClick = {},
                compact = true
            )
        }
    }
}

@Composable
fun BonusBoxResultDialog(
    items: List<ItemType>,
    onDismiss: () -> Unit,
    title: String = "보너스 박스 개봉 결과!"
) {
    // 화면이 회전해도 이미 끝난 효과를 다시 보여주지 않는다 (#613)
    var showConfetti by rememberSaveable { mutableStateOf(true) }

    val itemCounts = remember(items) {
        items.groupingBy { it }.eachCount().toSortedMap()
    }
    Box(modifier = Modifier.fillMaxSize()){
        AlertDialog(
            onDismissRequest = onDismiss,
            // 기본값 surfaceContainerHigh는 입력창 배경색이라 ConfirmDialog와 같은 primaryContainer로 지정 (#643)
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            title = {
                Text(
                    text = title,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemCounts.forEach { (type, count) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = type.resId),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp)
                                )
                                Text(
                                    text = "${type.kor} x${count} 획득!",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.common_confirm), style = MaterialTheme.typography.titleMedium)
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
        if (showConfetti) {
            ConfettiOverlay(onFinished = { showConfetti = false })
        }
    }
}
@Composable
internal fun RecoveryDialog(
    session: StudyingSession,
    isTooOldToSave: Boolean,
    isLoading: Boolean,
    onRecover: () -> Unit,
    onDiscard: () -> Unit
) {
    // 24시간을 넘긴 백업도 저장되는 시간(24시간)으로 보여준다 (#623)
    val studyTimeText = TimeFormatter.formatToDigitalClock(StudyLog.capStudyingTime(session.time))
    // 시작 시각이 없으면(0) 1970년으로 보이지 않게 이전처럼 "-" 표시
    val startedAtText = if (session.startedAt == 0L) "-" else TimeFormatter.formatTimeWithClock(session.startedAt)

    AlertDialog(
        onDismissRequest = {},
        // 기본값 surfaceContainerHigh는 입력창 배경색이라 ConfirmDialog와 같은 primaryContainer로 지정 (#643)
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        title = {
            Text(
                text = "이전 학습 기록 발견",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = when (session.status) {
                        StudyingSessionStatus.STUDYING -> "앱이 비정상 종료되어 저장되지 않은 학습 기록이 있어요."
                        StudyingSessionStatus.FINISHED -> "학습을 종료했지만 저장이 완료되지 않은 학습 기록이 있어요."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "화분: ${session.title}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "시작 시각: $startedAtText",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "학습 시간: $studyTimeText",
                    style = MaterialTheme.typography.bodyMedium
                )
                // 저장해도 사전 검사에서 거부되는 백업이면 저장 버튼 대신 미리 안내한다 (#697)
                if (isTooOldToSave) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        // 시작 시각이 없으면(0) "시작 시각: -"와 맞지 않으므로 기간 대신 시작 시각이 없다고 안내
                        text = if (session.startedAt == 0L) {
                            "시작 시각이 남아 있지 않아 기록을 저장할 수 없어요."
                        } else {
                            StudySaveRejection.TOO_OLD.message
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (isLoading) {
                    Spacer(modifier = Modifier.height(8.dp))
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .announceLoading(stringResource(R.string.loading_in_progress))
                    )
                }
            }
        },
        confirmButton = {
            if (isTooOldToSave) {
                // 확인은 폐기와 같다 — 백업을 지워 다음 홈 복귀에 창이 다시 뜨지 않게 함
                Button(
                    onClick = onDiscard,
                    enabled = !isLoading
                ) {
                    Text(stringResource(R.string.common_confirm), style = MaterialTheme.typography.titleMedium, color = textColorOnPrimary(isPrimary = !isLoading))
                }
            } else {
                Button(
                    onClick = onRecover,
                    enabled = !isLoading
                ) {
                    Text(stringResource(R.string.common_save), style = MaterialTheme.typography.titleMedium, color = textColorOnPrimary(isPrimary = !isLoading))
                }
            }
        },
        dismissButton = if (isTooOldToSave) null else {
            {
                TextButton(
                    onClick = onDiscard,
                    enabled = !isLoading
                ) {
                    Text("폐기", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    )
}

// 재확인 창이 뜬 뒤 "예"를 무시하는 시간 (연타의 두 번째 터치를 거른다)
internal const val BONUS_BOX_CONFIRM_GUARD_MILLIS = 300L

@Composable
fun BonusBoxOpenDialog(
    ownedCount: Int,
    maxCount: Int, // 한 번에 열 수 있는 개수 (보유량과 서버 상한 중 작은 값)
    isOpening: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var count by rememberSaveable { mutableIntStateOf(1) }
    var showConfirm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(maxCount) {
        if (count > maxCount) {
            count = maxCount.coerceAtLeast(1)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isOpening) onDismiss() },
        // 기본값 surfaceContainerHigh는 입력창 배경색이라 ConfirmDialog와 같은 primaryContainer로 지정 (#643)
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        title = { Text("보너스 박스 개봉", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "보유한 박스: ${ownedCount}개",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondary
                )
                if (ownedCount > maxCount) {
                    Text(
                        text = "한 번에 최대 ${maxCount}개까지 열 수 있어요",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1에서 한 번 누르면 최대 개수로 간다. 누르고 있을 때는 1에서 멈춘다 (#885)
                    StepButton(
                        text = "-",
                        enabled = maxCount > 1 && !isOpening,
                        onClick = { count = if (count > 1) count - 1 else maxCount },
                        onHoldStep = { if (count > 1 && !showConfirm) count-- }
                    )

                    Spacer(modifier = Modifier.width(20.dp))

                    Box(contentAlignment = Alignment.Center) {
                        // 최대 개수의 자릿수만큼 폭을 잡아 두는 보이지 않는 글자.
                        // 누르고 있는 동안 자릿수가 바뀌어도 버튼이 손가락 밑에서 움직이지 않게 한다 (#885)
                        Text(
                            text = "0".repeat(maxCount.toString().length) + "개",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.alpha(0f).clearAndSetSemantics {}
                        )
                        // 강조 글자는 진한 초록(tertiary) (#643)
                        Text(
                            text = "${count}개",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Spacer(modifier = Modifier.width(20.dp))

                    StepButton(
                        text = "+",
                        enabled = count < maxCount && !isOpening,
                        onClick = { if (count < maxCount) count++ },
                        onHoldStep = { if (count < maxCount && !showConfirm) count++ }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { showConfirm = true },
                enabled = !isOpening,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(
                    if (isOpening) "개봉 중..." else "개봉하기",
                    style = MaterialTheme.typography.titleMedium,
                    color = textColorOnPrimary(isPrimary = !isOpening)
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isOpening) {
                Text(stringResource(R.string.common_cancel), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondary)
            }
        },
        shape = RoundedCornerShape(24.dp)
    )

    if (showConfirm) {
        // 이 창의 "예"는 "개봉하기"와 자리가 겹칠 수 있다. 연타의 두 번째 터치가
        // 재확인을 지나쳐 바로 개봉하지 않도록 창이 뜬 직후의 "예"는 무시한다 (#885)
        var canConfirm by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(BONUS_BOX_CONFIRM_GUARD_MILLIS)
            canConfirm = true
        }
        ConfirmDialog(
            text = "보너스 박스 ${count}개를 개봉할까요?",
            onDismiss = { showConfirm = false },
            onConfirm = {
                // 창이 사라지기 전에 한 번 더 눌려도 개봉은 한 번만 요청한다
                if (canConfirm && showConfirm) {
                    showConfirm = false
                    onConfirm(count)
                }
            },
            // "개봉하기"를 연타하면 두 번째 터치가 이 창의 바깥에 닿아 바로 닫힐 수 있어 바깥 터치는 무시한다
            dismissOnClickOutside = false
        )
    }
}

/**
 * 홈 본문(메인카드 + 아이템박스) 배치 (#376)
 * internal: 모드가 바뀌는 상황을 UI 테스트에서 직접 만들려고 열어 둠 (HomeBodyLayoutModeSwitchTest, #867)
 * content(compact)에는 [메인카드, 아이템박스] 순서로 정확히 두 개를 넣고, 받은 compact를 두 컴포넌트에 그대로 넘긴다.
 * 기준 높이 = 화면 높이(최대 720dp)에서 위아래 여백(8dp씩)을 뺀 값 (constraints.minHeight)
 *
 * 1. 간격 모드 판단 (#579): 먼저 일반 모드로 그려서 재 본다
 *    → 일반 모드 카드는 이미지 칸이 최대 크기로 고정이라(화분 170dp, 로고 100dp), 카드 최소 높이(minIntrinsicHeight)가
 *      "기준 높이 - 아이템박스 - 간격(18dp)" 이하면 이미지가 최대 크기로 다 들어가므로 일반 모드로 배치한다
 *    → 모자라면 간격 모드(여백·간격 절반, 아이템 타일 36dp)로 다시 그려서 배치한다
 *    → 화분 유무·태그 유무·글꼴 크기(큰 글꼴에서 버튼을 위아래로 쌓는 경우 포함, #876)로 내용이 길어지면 그만큼 더 높은 화면에서 간격 모드가 된다
 *    → 일반 모드는 이미지가 다 들어갈 때만 쓰므로 일반 모드에서는 바깥 스크롤이 생기지 않고,
 *      이미지 칸이 줄어드는 건 간격 모드뿐이라 본문이 낮아진다고 화분이 커지는 구간이 없다
 *    → SubcomposeLayout이라 간격 모드일 때 일반 모드 내용은 재기만 하고 배치하지 않는다 (화면·접근성 트리에 안 나옴)
 *      단 Compose 테스트 API(onAllNodes…)에는 배치되지 않은 내용도 잡히므로 홈 UI 테스트는 layoutInfo.isPlaced로 거를 것
 *    → 쓰지 않는 모드의 카드도 최소 높이만 물어보고 끝내지 않고 measure까지 한다 (#867)
 *      최소 높이(minIntrinsicHeight)만 물어보면, 일반 모드로 배치된 뒤 기준 높이가 줄어 간격 모드로 바뀔 때
 *      이 레이아웃이 같은 값으로 끝없이 다시 재져 화면이 멈춘다 (HomeBodyLayoutModeSwitchTest)
 *    → 간격 모드 내용은 간격 모드가 될 때 새로 만들어지고 일반 모드로 돌아오면 없어진다. 일반 모드 내용은 재야 해서 계속 남아 있다
 *      두 모드가 다른 slot이라 "열기" 문구 애니메이션·아이템 줄 가로 스크롤 위치는 모드가 바뀌면 이어지지 않는다
 *      기준 높이·카드·아이템박스 높이가 바뀔 때만 생겨 허용한다 (#579)
 *      - 대표 화분이나 그 정보가 바뀌어 화분 유무·태그 유무가 달라질 때
 *      - 진행률 문구(예: "40%", "최고 레벨")가 바뀌어 진행 값이 제목과 한 줄에 들어가는지가 달라질 때
 *        (안 들어가면 다음 줄로 내려감. 혼자서도 한 줄보다 길어 줄여 그릴 때는 문구 폭에 따라 높이가 조금씩 달라짐 — LevelUpProgressHeader, #843)
 *      - 글꼴·화면 크기가 바뀔 때
 *      막으려고 두 상태를 slot 밖으로 올리면 간격 모드에서 두 slot이 같은 상태를 함께 쓰게 되므로 올리지 않는다
 *      (같은 Animatable을 두 LaunchedEffect가 animateTo하면 나중 호출이 앞의 애니메이션을 취소하고, ScrollState 하나가 두 horizontalScroll에 붙는다)
 *      PotCarouselState는 예외: 움직임을 카드가 아니라 상태 안에서 한 번만 실행해, 두 slot이 함께 써도 겹치지 않는다 (#956)
 * 2. 아이템박스는 원래 크기 그대로 둔다
 * 3. 카드는 "기준 높이 - 아이템박스 - 간격(18dp, 간격 모드 9dp)"만큼 높이를 받는다
 *    → 간격 모드에서 모자라면 카드 안 이미지가 줄어들어(shrinkableImageHeight) 한 화면에 다 담긴다
 * 4. 간격 모드에서 이미지를 최소로 줄여도 안 들어가면 카드 최소 높이(minIntrinsicHeight)를 그대로 주고,
 *    본문이 화면보다 길어져 바깥 verticalScroll로 내려 볼 수 있게 한다 (버튼이 잘리지 않게)
 *    → intrinsic 계산을 쓰므로 카드 안에 SubcomposeLayout 기반 컴포넌트(Lazy 목록, BoxWithConstraints 등)를
 *      넣으면 런타임 크래시가 난다 (MainPlantCard 주석 참고). 이 레이아웃 자체는 카드 바깥이라 괜찮다
 * 5. 카드는 맨 위(날짜 바로 아래)에 붙이고, 남는 세로 공간만큼 카드 자체를 늘린다 (#566)
 *    → 카드는 날짜 바로 아래, 아이템박스는 본문 아래쪽에 와서 두 박스가 본문을 고르게 채운다
 *    → 화분 유무로 카드 내용 높이가 달라도 빈 띠가 생기지 않고, 늘어난 공간은 카드 안 이미지 영역이 된다 (버튼 묶음은 카드 바닥, #680)
 *    → 간격(18dp)은 그대로라 두 박스 사이가 벌어지지 않는다 (#376)
 *    → 단, 기준 높이는 최대 720dp라서 본문이 720dp보다 높으면(태블릿 등) 넘는 만큼은 아이템박스 아래 빈 공간으로 남는다
 */
@Composable
internal fun HomeBodyLayout(
    modifier: Modifier = Modifier,
    content: @Composable (compact: Boolean) -> Unit
) {
    SubcomposeLayout(modifier = modifier) { constraints ->
        // 세로는 제한 없이 재고, 가로는 본문 너비에 맞춘다
        val childConstraints = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        // 스크롤 안이라 maxHeight는 무한대이고, 기준 높이는 minHeight로 받는다
        val targetHeight = constraints.minHeight

        // compact 값을 slot id로 써서 일반 모드·간격 모드 내용을 따로 만든다
        fun measureBody(compact: Boolean): HomeBodyMeasure {
            val measurables = subcompose(compact) { content(compact) }
            require(measurables.size == 2) { "HomeBodyLayout에는 메인카드와 아이템박스 두 개만 넣어야 합니다" }
            val (cardMeasurable, itemBoxMeasurable) = measurables
            val gap = 18.dp.compactIf(compact).roundToPx()
            val itemBox = itemBoxMeasurable.measure(childConstraints)
            // 카드가 받을 수 있는 높이 = 기준 높이 - 아이템박스 - 간격
            val cardAvailable = targetHeight - itemBox.height - gap
            // 카드 최소 높이 (이미지 칸을 그 모드의 최소로 줄였을 때. 일반 모드는 최소 = 최대라 이미지 최대 크기 기준)
            val cardMinHeight = cardMeasurable.minIntrinsicHeight(constraints.maxWidth)
            // 3·4. 카드 높이를 고정해서 준다: 공간이 남으면 카드가 늘어나고, 조금 모자라면(간격 모드) 그 높이 안에서 이미지가 줄어들고,
            // 최소 높이보다도 모자라면 최소 높이 그대로 둔다(바깥 스크롤)
            val cardHeight = maxOf(cardAvailable, cardMinHeight)
            // 최소 높이를 물어본 카드는 쓰지 않게 되더라도 여기서 반드시 measure한다 (#867, 위 주석 1번)
            // → 간격 모드로 정해지면 일반 모드 카드는 최소 높이로 한 번 재기만 하고 배치하지 않는다
            val card = cardMeasurable.measure(
                childConstraints.copy(minHeight = cardHeight, maxHeight = cardHeight)
            )
            return HomeBodyMeasure(
                card = card,
                itemBox = itemBox,
                gap = gap,
                fits = cardMinHeight <= cardAvailable
            )
        }

        // 1. 일반 모드로 이미지가 최대 크기로 다 들어가면 일반 모드, 아니면 간격 모드
        val normal = measureBody(compact = false)
        val body = if (normal.fits) normal else measureBody(compact = true)

        val card = body.card
        val itemBox = body.itemBox

        val contentHeight = card.height + body.gap + itemBox.height
        val layoutHeight = maxOf(targetHeight, contentHeight)

        layout(constraints.maxWidth, layoutHeight) {
            card.place((constraints.maxWidth - card.width) / 2, 0)
            itemBox.place((constraints.maxWidth - itemBox.width) / 2, card.height + body.gap)
        }
    }
}

/** HomeBodyLayout에서 한 모드로 잰 결과 (#579) */
private class HomeBodyMeasure(
    val card: Placeable,
    val itemBox: Placeable,
    val gap: Int,
    // 카드 최소 높이가 카드가 받을 수 있는 높이 안에 들어가는지 (일반 모드에서 true면 일반 모드로 배치)
    val fits: Boolean
)

/**
 * 받은 높이 안에서 [min]~[max] 사이로 높이를 정한다 (#376)
 * 공간이 넉넉하면 [max], 모자라면 받은 높이만큼 줄어들고, [min]보다 작아지지는 않는다.
 * "최소 몇 dp가 필요한지" 물어보면(minIntrinsicHeight) [min]으로 답해,
 * 바깥에서 카드의 최소 높이를 "이미지를 최소로 줄였을 때" 기준으로 계산할 수 있게 한다.
 */
internal fun Modifier.shrinkableImageHeight(min: Dp, max: Dp): Modifier =
    this.then(ShrinkableHeightModifier(min, max))

// data class: min·max가 같으면 같은 modifier로 취급해, 다시 그릴 때마다 크기를 다시 재지 않게 한다
private data class ShrinkableHeightModifier(
    private val min: Dp,
    private val max: Dp
) : LayoutModifier {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val height = constraints.maxHeight
            .coerceAtMost(max.roundToPx())
            .coerceAtLeast(min.roundToPx())
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int
    ): Int = min.roundToPx()

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int
    ): Int = max.roundToPx()
}

/** 간격 모드일 때 여백·간격을 절반으로 줄인다 (#376) */
private fun Dp.compactIf(compact: Boolean): Dp = if (compact) this / 2 else this
