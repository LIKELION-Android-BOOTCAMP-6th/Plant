package com.a32b.plant.presentation.shop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.a32b.plant.R
import com.a32b.plant.core.navigation.rememberPopBackStackSafely
import com.a32b.plant.domain.model.DAILY_GOLD_AMOUNT
import com.a32b.plant.domain.model.ShopProduct
import com.a32b.plant.presentation.core.component.BackTopBar
import com.a32b.plant.presentation.core.component.ConfirmDialog
import com.a32b.plant.presentation.core.component.LimitedEditionRibbon
import com.a32b.plant.presentation.core.component.FitOneLineText
import com.a32b.plant.presentation.core.component.LimitedSaleEndText
import com.a32b.plant.presentation.core.component.LoadingBox
import com.a32b.plant.presentation.core.component.hideFromAccessibilityWhileLoading
import com.a32b.plant.presentation.core.component.rememberOneLineTextHeight
import com.a32b.plant.presentation.core.component.PotGrowthImage
import com.a32b.plant.presentation.core.extension.resId
import com.a32b.plant.presentation.core.extension.showToast
import com.a32b.plant.presentation.shop.viewmodel.ShopEvent
import com.a32b.plant.presentation.shop.viewmodel.ShopMaterialUiState
import com.a32b.plant.presentation.shop.viewmodel.ShopPotUiState
import com.a32b.plant.presentation.shop.viewmodel.ShopPurchaseDialogUiState
import com.a32b.plant.presentation.shop.viewmodel.ShopViewModel
import com.a32b.plant.presentation.shop.viewmodel.formatGold
import com.a32b.plant.presentation.theme.LocalIsDarkTheme
import com.a32b.plant.presentation.theme.subtleTextColor

// 한 줄 칸 수 (시안: 아이템·화분 모두 3칸)
private const val SHOP_GRID_COLUMNS = 3
// 살 수 없는 가격 버튼의 투명도. enabled=false면 눌러도 안내할 수 없어 alpha로만 흐리게 한다 (비활성 버튼 + Toast 패턴)
private const val UNAVAILABLE_ALPHA = 0.4f
// 화분 그림 레벨: 다 자란 모습으로 보여 준다
private const val SHOP_POT_PREVIEW_LEVEL = 6
// 판매 칸 안쪽 위아래 여백
private val TILE_VERTICAL_PADDING = 10.dp
// 가격 버튼·"보유 중" 표시의 최소 높이 (글자를 키우면 그만큼 커진다)
private val PRICE_BUTTON_HEIGHT = 30.dp
// 글자를 키워 가격이 칸에 안 들어갈 때 줄일 수 있는 가장 작은 크기 (sp라 글자 배율만큼 커지므로 작게 둔다, 출석 창 금액과 같은 값)
private val PRICE_MIN_FONT_SIZE = 6.sp
// 글자를 키워 화분 이름이 칸에 안 들어갈 때 줄일 수 있는 가장 작은 크기 ("크리스마스 트리"가 화면 폭 320dp·글꼴 2.0에서 들어가는 크기, #985)
private val POT_NAME_MIN_FONT_SIZE = 6.sp
// 글자를 키워 무료 골드 버튼 문구가 한 줄에 안 들어갈 때 줄일 수 있는 가장 작은 크기 (들어가는 가장 큰 크기를 고르므로 여유 있게 작게 둔다)
private val DAILY_GOLD_MIN_FONT_SIZE = 10.sp
// 가격 버튼·"보유 중" 표시의 칸 안쪽 좌우 여백
private val PRICE_BUTTON_SIDE_INSET = 6.dp

/**
 * 상점 (#890) — 홈 상단 상점 아이콘으로 들어온다
 * 골드·보유 수는 유저 문서 구독 값이라 구매·매일 골드가 서버에 반영되면 바로 바뀐다
 */
@Composable
fun ShopScreen(navController: NavController, viewModel: ShopViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val popBackStackSafely = rememberPopBackStackSafely(navController)

    LaunchedEffect(Unit) {
        viewModel.event.collect { event ->
            when (event) {
                is ShopEvent.ShowToast -> context.showToast(event.message)
            }
        }
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = "상점",
                onBack = { popBackStackSafely() },
                actions = { GoldChip(gold = uiState.gold, modifier = Modifier.padding(end = 16.dp)) }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    // 태블릿처럼 넓은 화면에서 칸이 과하게 늘어나지 않게 (홈과 같은 480dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .hideFromAccessibilityWhileLoading(uiState.isClaimingGold)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                DailyGoldCard(
                    isClaimedToday = uiState.isDailyGoldClaimedToday,
                    onClaimClick = viewModel::claimDailyGold
                )

                Spacer(modifier = Modifier.height(28.dp))
                SectionTitle("아이템")
                Spacer(modifier = Modifier.height(12.dp))
                ShopSection {
                    ShopGrid(uiState.materials) { material ->
                        MaterialCell(material = material, onClick = { viewModel.onMaterialClick(material.type) })
                    }
                }

                if (uiState.pots.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(28.dp))
                    SectionTitle("화분")
                    Spacer(modifier = Modifier.height(12.dp))
                    // 한정판이 하나라도 있으면 모든 칸에 날짜 줄 자리를 두어 가격 버튼 높이를 맞춘다
                    val reserveSaleEndLine = uiState.pots.any { it.type.isLimited }
                    ShopSection {
                        ShopGrid(uiState.pots) { pot ->
                            PotCell(
                                pot = pot,
                                reserveSaleEndLine = reserveSaleEndLine,
                                onClick = { viewModel.onPotClick(pot.type) }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
            // 매일 골드 받는 중: 함수가 처음 깨어나느라 몇 초 걸릴 수 있어 로딩을 보이고 본문 터치를 막는다
            // 상단바는 덮지 않는다: 응답이 늦어도 뒤로 나갈 수 있게
            if (uiState.isClaimingGold) LoadingBox()
        }
    }

    // 고른 수량은 화면이 회전해도 유지하고, 창을 새로 열면 1부터 시작한다 (#613)
    // 창 안으로 옮기지 말 것: 창을 띄운 채 앱이 종료됐다가 복원되면 창은 닫혀 있고, 저장된 수량이 다음에 여는 창에 나온다
    var quantity by rememberSaveable(uiState.purchaseDialog?.product) { mutableIntStateOf(1) }

    uiState.purchaseDialog?.let { dialog ->
        when (val product = dialog.product) {
            is ShopProduct.Material -> MaterialPurchaseDialog(
                dialog = dialog,
                product = product,
                quantity = quantity,
                onQuantityChange = { quantity = it },
                owned = uiState.materials.firstOrNull { it.type == product.type }?.owned ?: 0,
                isPurchasing = uiState.isLoading,
                onDismiss = viewModel::dismissPurchaseDialog,
                onConfirm = { viewModel.purchase(quantity) }
            )
            is ShopProduct.Pot -> ConfirmDialog(
                text = "${product.type.displayName} 화분을 살까요?",
                semiText = "${formatGold(product.price)}골드가 빠져요.",
                onDismiss = viewModel::dismissPurchaseDialog,
                onConfirm = { viewModel.purchase(1) },
                confirmBtnText = "구매",
                isLoading = uiState.isLoading
            )
        }
    }
}

@Composable
private fun GoldChip(gold: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.secondary)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            // 그림과 숫자를 한 번에 읽도록
            .semantics(mergeDescendants = true) { contentDescription = "보유 골드 ${formatGold(gold)}" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.ic_coin),
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = formatGold(gold),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1
        )
    }
}

/**
 * 오늘의 무료 골드 카드
 * @param onButtonTextLayout 버튼 글자를 실제로 그린 배치 결과(줄인 크기 포함). 테스트에서만 넘긴다 (#981)
 */
@Composable
internal fun DailyGoldCard(
    isClaimedToday: Boolean,
    onClaimClick: () -> Unit,
    onButtonTextLayout: ((TextLayoutResult) -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "오늘의 무료 골드", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "하루에 한 번 ${DAILY_GOLD_AMOUNT}골드를 받을 수 있어요!",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            // 오늘 받았으면 회색으로 막는다. 받는 중(응답 대기)에는 본문에 로딩 덮개를 띄운다 (ShopScreen, 상단바 뒤로가기는 막지 않음)
            // 최소 높이만 두면 M3 최소 터치 크기(48dp)만큼 자리를 차지해 모양이 바뀌므로 끈다 (버튼 폭이 넓어 누르기 쉬움)
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Button(
                    onClick = onClaimClick,
                    enabled = !isClaimedToday,
                    modifier = Modifier
                        .fillMaxWidth()
                        // 글자를 키우면 버튼도 커지도록 최소 높이만 둔다
                        .heightIn(min = 42.dp),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        disabledContainerColor = MaterialTheme.colorScheme.outline
                    )
                ) {
                    // 글자를 키워 폭이 모자라면 두 줄로 나누지 않고 줄여서 한 줄로 보인다 (#981)
                    // titleMedium에 글자색이 들어 있어 버튼 contentColor가 적용되지 않으므로 직접 준다 (#825)
                    FitOneLineText(
                        text = if (isClaimedToday) "오늘은 이미 받았어요" else "눌러서 ${DAILY_GOLD_AMOUNT}골드 받기",
                        style = MaterialTheme.typography.titleMedium,
                        minFontSize = DAILY_GOLD_MIN_FONT_SIZE,
                        color = if (isClaimedToday) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary,
                        onTextLayout = onButtonTextLayout
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleLarge)
}

/** 섹션 상자: 홈 아이템 박스와 같은 연두색(secondary) 둥근 상자. 안의 칸은 [ShopTile] */
@Composable
private fun ShopSection(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondary,
        tonalElevation = 2.dp
    ) {
        Box(modifier = Modifier.padding(10.dp)) { content() }
    }
}

/** 판매 항목 한 칸: 홈 아이템 칸과 같은 흰(다크: 짙은 초록) 둥근 칸. 한정판 띠는 이 칸 모서리에 걸린다 */
@Composable
private fun ShopTile(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        content = content
    )
}

/** 칸 수만큼 끊어 줄로 그린다. 마지막 줄의 빈 칸은 자리만 차지한다 (세로 스크롤 안이라 Lazy 격자를 쓰지 않음) */
@Composable
private fun <T> ShopGrid(items: List<T>, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(SHOP_GRID_COLUMNS).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { item ->
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { cell(item) }
                }
                repeat(SHOP_GRID_COLUMNS - row.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun MaterialCell(material: ShopMaterialUiState, onClick: () -> Unit) = ShopTile {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = TILE_VERTICAL_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(material.type.resId),
            contentDescription = null,
            modifier = Modifier.size(40.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        // 보유 개수는 가격 버튼을 눌러 여는 수량 창에서 보여 준다
        Text(text = material.type.kor, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Spacer(modifier = Modifier.height(8.dp))
        PriceButton(
            price = material.price,
            available = material.canBuy,
            description = "${material.type.kor} 사기",
            onClick = onClick
        )
    }
}

/**
 * 화분 한 칸
 * @param onNameTextLayout 이름을 실제로 그린 배치 결과(줄인 크기 포함). 테스트에서만 넘긴다 (#985)
 */
@Composable
internal fun PotCell(
    pot: ShopPotUiState,
    reserveSaleEndLine: Boolean,
    onClick: () -> Unit,
    onNameTextLayout: ((TextLayoutResult) -> Unit)? = null
) {
    // 한정판은 칸 왼쪽 위 모서리에 대각선 띠, 이름 아래에 판매 마지막 날
    ShopTile {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = TILE_VERTICAL_PADDING),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PotGrowthImage(potType = pot.type, level = SHOP_POT_PREVIEW_LEVEL, size = 64)
            Spacer(modifier = Modifier.height(6.dp))
            // 글자를 키워 폭이 모자라면 줄여서 끝까지 보인다. 최소 크기에서도 넘치는 이름만 말줄임한다 (#985)
            FitOneLineText(
                text = pot.type.displayName,
                style = MaterialTheme.typography.titleSmall,
                minFontSize = POT_NAME_MIN_FONT_SIZE,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = onNameTextLayout
            )
            LimitedSaleEndText(
                saleEndsAtMillis = pot.type.saleEndsAtMillis.takeIf { pot.type.isLimited },
                reserveSpace = reserveSaleEndLine
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (pot.isOwned) {
                OwnedLabel(description = "${pot.type.displayName} 화분")
            } else {
                PriceButton(
                    price = pot.price,
                    available = pot.hasEnoughGold,
                    description = "${pot.type.displayName} 화분 사기",
                    onClick = onClick
                )
            }
        }
        // 한정판은 판매 기간에만 상점에 보인다 (ShopViewModel)
        if (pot.type.isLimited) {
            LimitedEditionRibbon(modifier = Modifier.align(Alignment.TopStart))
        }
    }
}

/** 가격 버튼. 살 수 없어도 눌러서 이유를 들을 수 있게 enabled는 그대로 두고 흐리게만 한다 */
@Composable
private fun PriceButton(price: Int, available: Boolean, description: String, onClick: () -> Unit) {
    // 최소 높이만 두면 M3 최소 터치 크기(48dp)만큼 자리를 차지해 칸이 커지므로 끈다 (칸 안 버튼이라 폭은 넓음)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier
                .padding(horizontal = PRICE_BUTTON_SIDE_INSET)
                .fillMaxWidth()
                .heightIn(min = PRICE_BUTTON_HEIGHT)
                .alpha(if (available) 1f else UNAVAILABLE_ALPHA)
                .semantics { contentDescription = "$description, ${formatGold(price)}골드" },
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_coin),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            // 글자를 키워 폭이 모자라면 줄여서라도 끝까지 보인다 (잘리면 다른 가격으로 읽힘)
            FitOneLineText(
                text = formatGold(price),
                style = MaterialTheme.typography.titleMedium,
                minFontSize = PRICE_MIN_FONT_SIZE
            )
        }
    }
}

/** 이미 가진 화분: 가격 버튼 자리에 회색 "보유 중" (누를 수 없음) */
@Composable
private fun OwnedLabel(description: String) {
    // 글자를 키우면 가격 버튼(titleMedium 한 줄, FitOneLineText)이 커지므로, 같은 줄 칸끼리 높이가 맞게 같은 높이를 최소로 둔다
    val priceTextHeight = rememberOneLineTextHeight(MaterialTheme.typography.titleMedium)
    Box(
        modifier = Modifier
            .padding(horizontal = PRICE_BUTTON_SIDE_INSET)
            .fillMaxWidth()
            .heightIn(min = maxOf(PRICE_BUTTON_HEIGHT, priceTextHeight))
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.outline)
            .semantics(mergeDescendants = true) { contentDescription = "$description, 보유 중" },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "보유 중",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/** 재료 수량 선택 창 */
@Composable
private fun MaterialPurchaseDialog(
    dialog: ShopPurchaseDialogUiState,
    product: ShopProduct.Material,
    quantity: Int,
    onQuantityChange: (Int) -> Unit,
    owned: Int,
    isPurchasing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val maxQuantity = dialog.maxQuantity

    // 열린 사이 골드·보유 수가 바뀌어 최대 수량이 줄면 고른 수량도 줄인다
    LaunchedEffect(maxQuantity) {
        if (quantity > maxQuantity) onQuantityChange(maxQuantity.coerceAtLeast(1))
    }

    AlertDialog(
        onDismissRequest = { if (!isPurchasing) onDismiss() },
        // 기본값 surfaceContainerHigh는 입력창 배경색이라 ConfirmDialog와 같은 primaryContainer로 지정 (#643)
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        title = { Text("${product.type.kor} 사기", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Image(
                    painter = painterResource(product.type.resId),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = "보유 ${formatGold(owned)}개",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { if (quantity > 1) onQuantityChange(quantity - 1) },
                        enabled = quantity > 1 && !isPurchasing,
                        modifier = Modifier.size(40.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("-", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(modifier = Modifier.width(20.dp))
                    // 강조 글자는 진한 초록(tertiary) (#643)
                    Text(
                        text = "${formatGold(quantity)}개",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(modifier = Modifier.width(20.dp))
                    OutlinedButton(
                        onClick = { if (quantity < maxQuantity) onQuantityChange(quantity + 1) },
                        enabled = quantity < maxQuantity && !isPurchasing,
                        modifier = Modifier.size(40.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("+", style = MaterialTheme.typography.titleMedium)
                    }
                }
                TextButton(
                    onClick = { onQuantityChange(maxQuantity) },
                    enabled = quantity < maxQuantity && !isPurchasing
                ) {
                    Text(
                        "최대 (${formatGold(maxQuantity)}개)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                Text(
                    text = "${formatGold(product.price * quantity)}골드",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isPurchasing,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(
                    if (isPurchasing) "구매 중..." else "구매",
                    style = MaterialTheme.typography.titleMedium,
                    // 다크에서 비활성일 때는 버튼 바탕이 어두워 검정 글자가 안 보이므로 보조 글자색을 쓴다 (#676)
                    color = if (LocalIsDarkTheme.current && isPurchasing) subtleTextColor() else MaterialTheme.colorScheme.onPrimary
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isPurchasing) {
                Text(
                    stringResource(R.string.common_cancel),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondary
                )
            }
        },
        shape = RoundedCornerShape(24.dp)
    )
}
