package com.a32b.plant.presentation.pot.ui

import com.a32b.plant.domain.type.PotType
import com.a32b.plant.presentation.core.component.PotGrowthImage
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.R
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.core.util.TimeFormatter
import com.a32b.plant.domain.type.PotSortType
import com.a32b.plant.presentation.core.component.LoadFailedMessage
import com.a32b.plant.presentation.core.component.LoadableScreen
import com.a32b.plant.presentation.core.component.TabTopBar
import com.a32b.plant.presentation.pot.viewmodel.PotListViewModel
import com.a32b.plant.presentation.theme.PlantElevation
import com.a32b.plant.presentation.theme.potCardName
import com.a32b.plant.presentation.theme.subtleTextColor
import kotlinx.coroutines.launch

@Composable
fun PotListScreen(
    navController: NavController,
    viewModel: PotListViewModel = hiltViewModel()
) {
    val studyingPots by viewModel.studyingPots.collectAsState()
    val completedPots by viewModel.completedPots.collectAsState()
    val currentSort by viewModel.sortType.collectAsState()
    val isLoadFailed by viewModel.isLoadFailed.collectAsState()

    // 탭 상태 관리: 0 = 공부 중 (진행 중인 화분), 1 = 기른 화분 (완료된 화분)
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("공부 중", "기른 화분")

    val currentPots = if (selectedTab == 0) studyingPots else completedPots

    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    // 화분 목록 첫 방출 전에는 로딩 표시 — 전환 중 빈 그리드 노출 방지 (#384)
    LoadableScreen(viewModel) {
        Scaffold(
            topBar = {
                TabTopBar(title = "내 화분") {
                    // 공부 중 탭(selectedTab == 0)일 때만 플러스 버튼 노출
                    if (selectedTab == 0) {
                        IconButton(
                            onClick = dropUnlessStarted { navController.navigate(Routes.NewBornTree) }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = "화분 추가"
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            // 하단바·내비바 여백은 바깥의 BottomBarAwareScreen과 BottomBarScaffold가 이미 처리하므로 상단(topBar) 여백만 적용 (#355, #1022)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .padding(horizontal = 16.dp)
            ) {
                // 탭 레이아웃 ("공부 중 | 기른 화분")
                // TextButton은 최소 터치 영역(48dp)만큼 자리를 차지해 글자 위아래에 이미 여백이 있으므로 Row 세로 여백은 두지 않음 (#826)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { index, title ->
                        TextButton(onClick = { selectedTab = index }) {
                            Text(
                                text = title,
                                color = if (selectedTab == index) MaterialTheme.colorScheme.primary else subtleTextColor(),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        if (index < tabs.size - 1) {
                            Text(text = " | ", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // 정렬 칩도 터치 영역(48dp)만큼 자리를 차지해, 보이는 버튼이 최소 높이(32dp)일 때 아래에 8dp가 비어 있음 (#826)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PotSortDropdown(
                        currentSort = currentSort,
                        onSortSelected = {
                            viewModel.setSortType(it)
                            scope.launch { gridState.scrollToItem(0) }
                        }
                    )
                }

                // 칩 아래 빈 8dp + 8dp = 16dp로 그리드 줄 간격(16dp)과 맞춤 (#826)
                Spacer(modifier = Modifier.height(8.dp))

                if (isLoadFailed) {
                    LoadFailedMessage(
                        message = "화분 목록을 불러오지 못했어요.",
                        onRetry = { viewModel.retry() },
                        modifier = Modifier.fillMaxSize()
                    )
                    return@Column
                }

                // 3열 그리드 (LazyVerticalGrid) 적용
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    state = gridState,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(currentPots) { pot ->
                        PotGridItem(
                            potName = pot.name,
                            tagName = pot.tagName,
                            potLevel = pot.potLevel,
                            potType = pot.potType,
                            totalStudyingTime = pot.potTotalStudyingTime,
                            onClick = dropUnlessStarted {
                                navController.navigate(Routes.StudyPlanDetail(potId = pot.id))
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PotGridItem(
    potName: String,
    tagName: String,
    potLevel: Int,
    potType: PotType,
    totalStudyingTime: Long,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        // 카드 폭은 그리드 칸 폭에 맞추고, 높이는 이미지 + 레벨 글자만큼 늘어나게 둔다 (#477, #497)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center
        ) {
            // 새 화분 이미지는 그림이 작게 들어 있어 칸 폭만큼 이미지 영역으로 사용
            // 큰 화면(폴드 펼침, 태블릿)에서 카드가 끝없이 커지지 않도록 최대 140dp로 제한
            val imageSize = minOf(maxWidth, 140.dp).value.toInt()
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                // Lv6은 그림이 이미지 위아래 끝까지 차 있어 카드 윗변·레벨 글자와 붙지 않도록 여백을 둔다
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
            ) {
                PotGrowthImage(
                    potType = potType,
                    level = potLevel,
                    size = imageSize
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Lv.$potLevel",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = potName,
            // 3열 그리드에서 더 많은 글자가 보이도록 13sp (#826)
            style = MaterialTheme.typography.potCardName,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = TimeFormatter.formatToHoursMinutes(totalStudyingTime),
            style = MaterialTheme.typography.bodySmall,
            // outline(LightGray)은 테두리용이라 화면 배경 위 글자 대비가 약 1.5:1 → 서브 폰트 색 (#643)
            color = MaterialTheme.colorScheme.onSecondary
        )
        // 태그 이름 (#826). 화분 생성 시 태그 선택이 필수라 보통 비지 않지만, 빈 값이면 줄을 숨김
        if (tagName.isNotBlank()) {
            Text(
                text = tagName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun PotSortDropdown(
    currentSort: PotSortType,
    onSortSelected: (PotSortType) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier.wrapContentSize(Alignment.TopEnd)
    ) {
        // 버튼 형태의 드롭다운 앵커
        // 위 "공부 중 | 기른 화분" 탭(titleSmall)에 맞춰 글자·높이를 줄임 (#800)
        // 버튼 기본 최소 높이(40dp)를 32dp로 낮춤. 높이를 고정하지 않고 최소값만 둬서 글자가 더 커지면 버튼도 늘어남
        // 보이는 크기만 줄이고 터치 영역은 48dp 유지
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.heightIn(min = 32.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = currentSort.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                painter = painterResource(R.drawable.ic_arrow_drop_down),
                contentDescription = "정렬 기준 변경",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        }

        // 메뉴 항목 기본 최소 높이(48dp)를 bodySmall 줄 높이(lineHeight) + 16dp로 낮춤 (#800)
        // 최대 높이를 sp 기준 줄 높이로 잡아 큰 글꼴에서는 함께 늘어남
        val menuTextStyle = MaterialTheme.typography.bodySmall
        val menuItemMaxHeight = with(LocalDensity.current) { menuTextStyle.lineHeight.toDp() } + 16.dp

        // 드롭다운 메뉴 리스트
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shadowElevation = PlantElevation.card,
            border = PlantElevation.menuBorder
        ) {
            PotSortType.entries.forEach { sortType ->
                val isSelected = sortType == currentSort
                DropdownMenuItem(
                    modifier = Modifier.heightIn(max = menuItemMaxHeight),
                    text = {
                        Text(
                            text = sortType.displayName,
                            // 칩 글자(titleSmall 12sp)와 같은 크기로 줄임 (#800)
                            style = menuTextStyle,
                            // 강조 글자는 진한 초록(tertiary) (#643)
                            color = if (isSelected) MaterialTheme.colorScheme.tertiary else Color.Unspecified
                        )
                    },
                    // 다크 tertiary(BEE3A1)는 다른 항목 글자(F1F1F1)와 밝기가 비슷해(약 1.3:1) 색만으로 구분하지 않도록 체크 표시를 함께 둔다 (#643)
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.ic_check),
                                contentDescription = "선택됨",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    } else null,
                    onClick = {
                        onSortSelected(sortType) // 뷰모델에 선택된 정렬 타입 전달
                        expanded = false         // 메뉴 닫기
                    }
                )
            }
        }
    }
}
