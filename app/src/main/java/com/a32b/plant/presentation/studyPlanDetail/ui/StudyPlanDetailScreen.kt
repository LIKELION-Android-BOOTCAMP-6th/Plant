package com.a32b.plant.presentation.studyPlanDetail.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.presentation.studyPlanDetail.viewmodel.StudyPlanDetailEvent
import com.a32b.plant.presentation.studyPlanDetail.viewmodel.StudyPlanDetailViewModel
import com.a32b.plant.R
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.core.navigation.rememberPopBackStackSafely
import com.a32b.plant.domain.model.StudyLog
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.a32b.plant.presentation.core.component.BackTopBar
import com.a32b.plant.presentation.core.component.ConfirmDialog
import com.a32b.plant.presentation.core.component.LoadableScreen
import com.a32b.plant.presentation.core.component.LoadingBox
import com.a32b.plant.presentation.core.component.plantCheckboxColors
import com.a32b.plant.presentation.core.component.StudyGoalItem
import com.a32b.plant.core.extension.isCompletedAt
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.util.PotNameRule
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.a32b.plant.presentation.core.extension.showToast
import com.a32b.plant.presentation.theme.LocalIsDarkTheme

@Composable
fun StudyPlanDetailScreen(
    navController: NavController,
    viewModel: StudyPlanDetailViewModel = hiltViewModel()
) {
    val popBackStackSafely = rememberPopBackStackSafely(navController)
    val potInfo by viewModel.potDetail.collectAsState()
    val logs by viewModel.studyLogs.collectAsState()

    // 제목 변경 다이얼로그 상태
    val isEditDialogShown by viewModel.isEditDialogShown.collectAsState()
    // 이름 저장 중 여부 (다이얼로그 로딩 표시)
    val isRenaming by viewModel.isRenaming.collectAsState()

    // 상세 기록 삭제 다이얼로그 상태
    val isDeleteDialogShown by viewModel.isDeleteDialogShown.collectAsState()

    //화분 전체 삭제 상태
    val isPotDeleteDialogShown by viewModel.isPotDeleteDialogShown.collectAsState()

    val isCompleteDialogShown by viewModel.isCompleteDialogShown.collectAsState()

    // 완료한 화분 다시 키우기 확인 다이얼로그 (#887)
    val isRestoreDialogShown by viewModel.isRestoreDialogShown.collectAsState()

    // 기록 삭제·화분 삭제·완료·다시 키우기 처리 중 — 다이얼로그에 로딩 표시 (#455, #887)
    val isWriting by viewModel.isWriting.collectAsState()

    //임시 텍스트
    var editNameText by remember(isEditDialogShown) {
        mutableStateOf(potInfo?.name?: "")
    }

    // 선택한 로그 상태
    val selectedStudyLog by viewModel.selectedStudyLog.collectAsState()

    //전체 선택 상태
    val isAllSelected by remember(logs) {
        derivedStateOf {
            logs.isNotEmpty() && logs.all { it.isSelected }
        }
    }

    //공유 모든 상태
    val isShareMode by viewModel.isShareMode.collectAsState()

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.event.collect { event ->
            when (event) {
                is StudyPlanDetailEvent.ShowToast -> context.showToast(event.message)
            }
        }
    }

    // 공유 모드면 시스템 뒤로가기도 상단바 X처럼 공유 모드만 해제한다 (선택 초기화 포함) (#748)
    BackHandler(enabled = isShareMode) {
        viewModel.setShareMode(false)
    }

    LoadableScreen(viewModel) {
        // potInfo는 위임 프로퍼티라 null 체크 후에도 스마트 캐스트가 안 되므로 로컬 변수로 받음
        val pot = potInfo
        // 로딩 완료 후에도 null이면 조회 실패 또는 화분 없음 — 수정/삭제 버튼이 눌리지 않도록 안내 화면만 표시
        // (다시 시도는 학습 기록 구독이 중복 생성되므로 제공하지 않음)
        if (pot == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "화분 정보를 불러오지 못했어요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextButton(onClick = { popBackStackSafely() }) {
                        Text("돌아가기", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            return@LoadableScreen
        }

        Scaffold(
            topBar = {
                BackTopBar(
                    title = "[${pot.tagName}] ${pot.name}",
                    // 화분 이름이 덜 잘리도록 이 화면만 기본(displayLarge 22sp)보다 작은 글자 (#808)
                    titleStyle = MaterialTheme.typography.titleMedium,
                    // 공유 모드에서는 뒤로가기 자리가 X(공유 취소)로 바뀐다
                    onBack = {
                        if(isShareMode) viewModel.setShareMode(false)
                        else popBackStackSafely()
                    },
                    backIcon = painterResource(
                        id = if(isShareMode) R.drawable.ic_study_result_close
                            else R.drawable.ic_backbtn
                    ),
                    backContentDescription = if (isShareMode) "공유 취소" else "뒤로가기",
                    actions = {
                        if (isShareMode) {
                            // 공유 모드: 확인(✓)만. 누르면 선택한 기록으로 글쓰기 화면 이동
                            // 글쓰기 화면으로 이동해 이 화면이 나가는 중에 누른 확인 클릭은 무시한다 (#672)
                            IconButton(onClick = dropUnlessStarted { viewModel.navigateToCommunityShare(navController) }) {
                                Icon(painterResource(id = R.drawable.ic_check), contentDescription = stringResource(R.string.common_confirm), modifier = Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurface)
                            }
                        } else {
                            // 자주 쓰는 목표 (#895). 완료한 화분은 목표를 바꿀 수 없어 숨긴다
                            if (!pot.isCompleted) {
                                IconButton(onClick = dropUnlessStarted { navController.navigate(Routes.GoalPresets(pot.id)) }) {
                                    Icon(painterResource(R.drawable.ic_content_paste), contentDescription = "자주 쓰는 목표", modifier = Modifier.size(21.dp))
                                }
                            }
                            // 수정·공유·삭제 아이콘 3개를 더보기 메뉴 하나로 합쳐 제목 칸을 넓힌다 (#808)
                            StudyPlanDetailMoreMenu(
                                onEdit = { viewModel.setEditDialogShown(true) },
                                onShare = { viewModel.setShareMode(true) },
                                onDelete = { viewModel.setPotDeleteDialogShown(true) }
                            )
                        }
                    }
                )
            },
            bottomBar = {
                // 학습 완료 버튼 — 완료한 화분이면 "다시 키우기" (다시 공부 중으로 옮기기, #887)
                if(!isShareMode) {
                    Button(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        onClick = {
                            if (pot.isCompleted) viewModel.setRestoreDialogShown(true)
                            else viewModel.setCompleteDialogShown(true)
                        },
                    ) {
                        Text(if (pot.isCompleted) "다시 키우기" else "학습 완료하기", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        ) { innerPadding ->
            Column(modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
            ) {
                //전체 선택 체크 박스 + 삭제 버튼
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isShareMode) {
                        if (logs.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { viewModel.toggleAllSelection(!isAllSelected) }
                            ) {
                                //전체 선택
                                Checkbox(
                                    checked = isAllSelected,
                                    onCheckedChange = { viewModel.toggleAllSelection(it) },
                                    colors = plantCheckboxColors()
                                )
                                Text("전체 선택", style = MaterialTheme.typography.bodyMedium)
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "${logs.count { it.isSelected }}개 선택됨",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                // 학습 기록 리스트 영역
                Box(modifier = Modifier.weight(1f)) {
                    //학습 기록 없을 시
                    if (logs.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "아직 학습 기록이 없어요.",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    } else {
                        //학습 기록 리스트
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(logs) { record ->
                                StudyRecordCard(
                                    log = record,
                                    isShareMode = isShareMode,
                                    onSelectionChange = { isSelected ->
                                        viewModel.onLogSelectionChanged(record.id, isSelected)
                                    },
                                    onCardClick = {
                                        if (isShareMode) viewModel.onLogSelectionChanged(record.id, !record.isSelected)
                                        else viewModel.onStudyLogClicked(record)
                                    },
                                    onDeleteClick = {
                                        viewModel.showDeleteDialog(record.id)
                                    }
                                )
                            }
                        }
                    }
                    // 선택 로그 존재 -> 다이얼로그 표출
                    selectedStudyLog?.let { log ->
                        StudyLogDetailDialog(
                            log = log,
                            ondismiss = { viewModel.onDismissLogDialog() }
                        )
                    }
                    // 삭제 확인 다이얼로그
                    if (isDeleteDialogShown) {
                        ConfirmDialog(
                            text = "기록 삭제",
                            semiText = "정말로 이 학습 기록을 삭제하시겠습니까?\n삭제된 데이터는 복구할 수 없습니다.",
                            onDismiss = { viewModel.dismissDeleteDialog() },
                            onConfirm = { viewModel.confirmDelete() },
                            isLoading = isWriting,
                            confirmBtnText = stringResource(R.string.common_delete),
                            isDestructive = true
                        )
                    }
                    // 제목 변경 다이얼로그
                    if (isEditDialogShown) {
                        Dialog(onDismissRequest = { viewModel.setEditDialogShown(false) }) {
                            // 다이얼로그는 별도 창이라 화면의 LoadingBox가 위에 그려지지 않으므로 다이얼로그 안에 겹쳐 표시
                            Box {
                                // 공용 다이얼로그와 동일한 모양의 Card 생성
                                Card(
                                    shape = RoundedCornerShape(30.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer),
                                    elevation = CardDefaults.cardElevation(3.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(22.dp)
                                    ) {
                                        Spacer(modifier = Modifier.height(10.dp))

                                        // 제목
                                        // ConfirmDialog와 같은 모양이라 제목도 ConfirmDialog와 같은 titleMedium
                                        Text("제목 변경", style = MaterialTheme.typography.titleMedium)

                                        Spacer(modifier = Modifier.height(16.dp))

                                        // 화분 생성(NewBornTreeScreen)과 동일한 글자 수 제한
                                        val maxLength = PotNameRule.MAX_LENGTH

                                        // 입력창
                                        OutlinedTextField(
                                            value = editNameText,
                                            onValueChange = { input ->
                                                when {
                                                    // 붙여넣기로 줄바꿈이 새로 들어오면 반영하지 않음 (생성 화면과 같은 방식)
                                                    // singleLine은 키보드 엔터만 막고 붙여넣은 줄바꿈은 막지 않음.
                                                    // 개수가 늘어날 때만 막아, 이미 줄바꿈이 들어간 채 저장된 이름도 입력창에서 고칠 수 있게 함
                                                    // (보안 규칙은 줄바꿈이 남은 이름의 저장을 거부한다(#532). 데이터 초기화 후에는 그런 이름이 없어
                                                    //  생성 화면의 contains 검사와 결과가 같다. 이 검사를 지우면 붙여넣은 줄바꿈이 다시 들어간다)
                                                    input.count { it == '\n' } > editNameText.count { it == '\n' } -> Unit

                                                    input.length <= maxLength -> editNameText = input

                                                    else -> context.showToast("${maxLength}글자 이하로 입력해주세요.")
                                                }
                                            },
                                            textStyle = MaterialTheme.typography.titleMedium,
                                            placeholder = { Text("화분 이름을 입력하세요", style = MaterialTheme.typography.bodyMedium,) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            // 우측 하단 실시간 글자 수 표시 (15자 도달 시 붉은색)
                                            supportingText = {
                                                Text(
                                                    text = "${editNameText.length} / $maxLength",
                                                    modifier = Modifier.fillMaxWidth(),
                                                    textAlign = TextAlign.End,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (editNameText.length >= maxLength) MaterialTheme.colorScheme.error
                                                            else MaterialTheme.colorScheme.outline
                                                )
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                            )
                                        )

                                        Spacer(modifier = Modifier.height(22.dp))

                                        // 버튼 영역
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = { viewModel.setEditDialogShown(false) },
                                                modifier = Modifier.height(36.dp).weight(1f),
                                                shape = RoundedCornerShape(8.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.outline,
                                                )
                                            ) {
                                                Text(stringResource(R.string.common_cancel), style = MaterialTheme.typography.titleMedium,
                                                    color = MaterialTheme.colorScheme.onSecondary)
                                            }
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Button(
                                                onClick = {
                                                    if (editNameText.isNotBlank()) {
                                                        viewModel.updatePotName(editNameText)
                                                    }
                                                },
                                                modifier = Modifier.height(36.dp).weight(1f),
                                                shape = RoundedCornerShape(8.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary
                                                )
                                            ) {
                                                Text(stringResource(R.string.common_confirm), style = MaterialTheme.typography.titleMedium)
                                            }
                                        }
                                    }
                                }
                                // 저장 중: 입력·버튼 클릭을 막고 로딩 표시 (연타로 다시 보내지 않도록)
                                if (isRenaming) {
                                    LoadingBox(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .clip(RoundedCornerShape(30.dp))
                                    )
                                }
                            }
                        }
                    }
                    // 화분 전체 삭제 다이얼로그
                    if (isPotDeleteDialogShown) {
                        ConfirmDialog(
                            text = "화분 삭제",
                            semiText = "이 화분과 모든 학습 기록이 영구 삭제됩니다.\n정말 삭제하시겠습니까?",
                            onDismiss = { viewModel.setPotDeleteDialogShown(false) },
                            onConfirm = {
                                viewModel.confirmDeleteEntirePot { notice ->
                                    notice?.let { context.showToast(it) }
                                    navController.popBackStack()
                                }
                            },
                            isLoading = isWriting,
                            confirmBtnText = stringResource(R.string.common_delete),
                            isDestructive = true
                        )
                    }

                    // 학습 완료 확인 다이얼로그
                    if (isCompleteDialogShown) {
                        ConfirmDialog(
                            text = "학습 완료",
                            semiText = "이 화분의 학습을 최종 완료할까요?\n완료 후에는 '기른 나무'에서 확인할 수 있어요.\n※ '기른 화분'에서 다시 공부 중으로 옮길 수 있어요.",
                            onDismiss = { viewModel.setCompleteDialogShown(false) },
                            onConfirm = {
                                viewModel.completeStudyPlan { notice ->
                                    context.showToast("\"${pot.name}\"화분의 학습을 완료했어요!")
                                    notice?.let { context.showToast(it) }
                                    navController.popBackStack()
                                }
                            },
                            isLoading = isWriting
                        )
                    }

                    // 다시 키우기 확인 다이얼로그 (#887) — 성공하면 완료처럼 목록으로 돌아간다
                    if (isRestoreDialogShown) {
                        ConfirmDialog(
                            text = "다시 키우기",
                            semiText = "이 화분을 다시 '공부 중'으로 옮길까요?",
                            onDismiss = { viewModel.setRestoreDialogShown(false) },
                            onConfirm = {
                                viewModel.restoreCompletedPot { notice ->
                                    context.showToast("\"${pot.name}\" 화분을 다시 공부 중으로 옮겼어요.")
                                    notice?.let { context.showToast(it) }
                                    popBackStackSafely()
                                }
                            },
                            isLoading = isWriting
                        )
                    }
                }
            }
        }
    }
}

/**
 * 화분 상세 상단바의 더보기(세로 점 3개) 버튼과 메뉴 (#808)
 *
 * - 항목 순서: 수정·공유·삭제 — 수정과 삭제를 떨어뜨려 잘못 누르기를 줄인다 (#645)
 * - 항목을 누르면 메뉴를 먼저 닫고 동작을 부른다. 닫힘 애니메이션 동안 남아 있는 메뉴에서
 *   들어온 클릭은 버려서, 다른 항목을 이어서 눌러도 동작은 처음 누른 항목 하나만 불린다
 * - 열림 상태는 remember: Activity가 다시 만들어지면(큰 화면 회전 등) 메뉴는 닫힌 채로 돌아온다
 */
@Composable
fun StudyPlanDetailMoreMenu(
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                painter = painterResource(id = R.drawable.ic_more_vert),
                contentDescription = "더보기"
            )
        }

        // 정렬 메뉴(PotSortDropdown, #800)와 같은 글자·항목 높이:
        // 메뉴 항목 기본 최소 높이(48dp)를 bodySmall 줄 높이(lineHeight) + 16dp로 낮추고,
        // 최대 높이를 sp 기준 줄 높이로 잡아 큰 글꼴에서는 함께 늘어남
        val menuTextStyle = MaterialTheme.typography.bodySmall
        val density = LocalDensity.current
        val menuItemMaxHeight = with(density) { menuTextStyle.lineHeight.toDp() } + 16.dp

        val items = listOf(
            "수정" to onEdit,
            "공유" to onShare,
            "삭제" to onDelete
        )
        // 항목이 두 글자뿐이라 기본 최소 폭(112dp, material3 1.4.0 Menu.kt)이면 메뉴가 너무 넓다 (#808).
        // 가장 긴 항목 글자 폭 + 왼쪽 기본 안쪽 여백(12dp) + 오른쪽 여백(MenuItemEndSpace)으로 폭을 정한다.
        // 글자는 정렬 메뉴처럼 왼쪽 12dp에 붙고, 남는 공간은 오른쪽에 둔다.
        // 글자 폭을 직접 재므로 큰 글꼴에서는 메뉴도 함께 넓어진다
        val textMeasurer = rememberTextMeasurer()
        val menuItemWidth = remember(menuTextStyle, density) {
            with(density) {
                items.maxOf { (label, _) -> textMeasurer.measure(label, menuTextStyle).size.width }.toDp()
            } + MenuItemStartPadding + MenuItemEndSpace
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            items.forEach { (label, action) ->
                DropdownMenuItem(
                    modifier = Modifier
                        .width(menuItemWidth)
                        .heightIn(max = menuItemMaxHeight),
                    // 왼쪽은 정렬 메뉴와 같은 12dp, 오른쪽 안쪽 여백은 0 (오른쪽 공간은 폭에 이미 들어 있음)
                    contentPadding = PaddingValues(start = MenuItemStartPadding, end = 0.dp),
                    text = { Text(text = label, style = menuTextStyle) },
                    onClick = {
                        // 닫히는 중(expanded = false)에 들어온 클릭은 무시 (#808 리뷰)
                        if (expanded) {
                            expanded = false
                            action()
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun StudyRecordCard(
    log : StudyLog,
    isShareMode: Boolean,
    onSelectionChange: (Boolean) -> Unit,
    onCardClick: () -> Unit,
    onDeleteClick: () -> Unit){

    Card(
        onClick = onCardClick,
        modifier = Modifier.fillMaxWidth(),
        // 사각형 버튼 색(secondaryContainer)은 다크에서 757575라 보조 글씨(B8B8B8)·휴지통이 잘 안 보여 카드 배경 역할 색으로 변경 (#682)
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(12.dp),
        // #677 기준: 다크는 그림자 없이 색으로 구분, 라이트는 카드(FFFFFF)와 배경(FFFFFD)이 거의 같아 2dp 유지
        elevation = CardDefaults.cardElevation(defaultElevation = if (LocalIsDarkTheme.current) 0.dp else 2.dp)
    ) {
        Row(
            modifier = Modifier.padding(
                // 공유 모드: 카드 체크박스를 위 "전체 선택" 체크박스와 같은 가로 위치에 맞춤 (둘 다 화면 끝에서 16dp)
                start = if (isShareMode) 0.dp else 16.dp,
                end = if (isShareMode) 16.dp else 8.dp,
                top = 12.dp,
                bottom = 12.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if(isShareMode) {
                Checkbox(
                    checked = log.isSelected,
                    onCheckedChange = onSelectionChange,
                    colors = plantCheckboxColors()
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        // 1줄: 제목 (없으면 날짜를 제목으로. createAt이 없으면 formatTimeToDate가 "-")
                        Text(
                            text = log.title.ifEmpty { TimeFormatter.formatTimeToDate(log.createAt ?: 0) },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        // 2줄: 공부 시간 — 제목이 이미 "날짜 시작 ~ 종료"(StudyingViewModel)라 날짜는 다시 쓰지 않음 (#682)
                        Text(
                            text = "공부 시간 ${TimeFormatter.formatToDigitalClock(log.studyingTime)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if(!isShareMode) {
                        //삭제 버튼 (오른쪽 위)
                        IconButton(
                            onClick = onDeleteClick,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_trash),
                                contentDescription = "상세 공부 기록 삭제",
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSecondary
                            )
                        }
                    }
                }

                // 학습 내용: 2개까지, 넘치면 "외 N개"
                val previewContents = log.contents.take(MAX_PREVIEW_CONTENTS)
                if (previewContents.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        previewContents.forEachIndexed { index, content ->
                            StudyGoalItem(
                                text = content,
                                isCompleted = log.completedContents.isCompletedAt(index),
                                style = MaterialTheme.typography.bodySmall,
                                iconSize = 7.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val restCount = log.contents.size - MAX_PREVIEW_CONTENTS
                        if (restCount > 0) {
                            Text(
                                text = "외 ${restCount}개",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

// 카드에 미리 보여줄 학습 내용 개수
private const val MAX_PREVIEW_CONTENTS = 2

// 더보기 메뉴 항목 여백 (#808). 메뉴 폭 = 가장 긴 글자 폭 + 왼쪽 + 오른쪽
// 왼쪽: material3 1.4.0 기본 안쪽 여백(DropdownMenuItemHorizontalPadding)과 같은 12dp라 정렬 메뉴와 글자 시작 위치가 같다
private val MenuItemStartPadding = 12.dp
// 오른쪽: 글자 뒤에 남기는 여백
private val MenuItemEndSpace = 36.dp
