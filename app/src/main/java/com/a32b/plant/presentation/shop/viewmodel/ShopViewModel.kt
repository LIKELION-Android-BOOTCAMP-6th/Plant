package com.a32b.plant.presentation.shop.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.DailyGoldResult
import com.a32b.plant.domain.model.ITEM_COUNT_LIMIT
import com.a32b.plant.domain.model.ShopProduct
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.model.isDailyGoldClaimedOn
import com.a32b.plant.domain.model.maxPurchasableQuantity
import com.a32b.plant.domain.repository.ShopRepository
import com.a32b.plant.domain.repository.UserRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.result.onFailure
import com.a32b.plant.domain.result.onSuccess
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.shop.PurchaseShopProductUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

/** 재료 한 칸 */
data class ShopMaterialUiState(
    val type: ItemType,
    val owned: Int,
    val price: Int,
    // 지금 살 수 있는 최대 수량 (상한·골드 기준). 0이면 가격 버튼을 흐리게 보이고, 누르면 이유를 안내한다
    val maxQuantity: Int
) {
    val canBuy: Boolean get() = maxQuantity > 0
}

/** 화분 종류 한 칸 */
data class ShopPotUiState(
    val type: PotType,
    val price: Int,
    val isOwned: Boolean,
    // 골드가 가격 이상인지 (가진 종류는 보지 않음)
    val hasEnoughGold: Boolean
)

/** 구매 확인 창. 재료는 수량을 고르고, 화분은 1개만 산다 */
data class ShopPurchaseDialogUiState(
    val product: ShopProduct,
    val maxQuantity: Int
)

data class ShopUiState(
    val gold: Int = 0,
    val materials: List<ShopMaterialUiState> = emptyList(),
    val pots: List<ShopPotUiState> = emptyList(),
    val purchaseDialog: ShopPurchaseDialogUiState? = null,
    // 구매 처리 중: 창의 버튼·닫기를 막는다 (응답이 올 때까지 창을 열어 둔다)
    val isLoading: Boolean = false,
    // 매일 골드 받는 중: 버튼을 막는다
    val isClaimingGold: Boolean = false,
    // 오늘(KST) 이미 받았음: 버튼을 회색으로 막는다 (유저 문서의 받은 날 기준)
    // 화면을 연 채 자정이 지나면 유저 문서가 다시 바뀔 때까지 그대로다 (다시 들어오면 풀린다)
    val isDailyGoldClaimedToday: Boolean = false
)

sealed class ShopEvent {
    data class ShowToast(val message: String) : ShopEvent()
}

internal const val SHOP_NOT_ENOUGH_GOLD_MESSAGE = "골드가 부족해요."
internal val SHOP_ITEM_LIMIT_MESSAGE =
    "재료는 종류별로 ${formatGold(ITEM_COUNT_LIMIT)}개까지 가질 수 있어요."
internal const val SHOP_POT_OWNED_MESSAGE = "이미 가진 화분이에요."
internal const val DAILY_GOLD_ALREADY_CLAIMED_MESSAGE = "오늘은 이미 받았어요."
// 연결이 끊겨 응답을 받지 못함: 서버에서 처리됐을 수 있으므로 잔액을 확인하게 한다
internal const val SHOP_NETWORK_ERROR_MESSAGE = "결과를 받지 못했어요. 골드를 확인해주세요."

/** 골드·개수 표시 (예: 1,250) */
internal fun formatGold(value: Int): String = NumberFormat.getNumberInstance(Locale.KOREA).format(value)

/**
 * 상점 (#890)
 * - 골드·재료 보유량·가진 화분은 유저 문서 구독(currentUser)으로 그린다
 *   → 구매·매일 골드가 서버에서 반영되면 화면이 그 값으로 바뀐다 (결과를 따로 더하지 않음)
 * - 구매·매일 골드는 서버 함수만 처리한다 (온라인 전용)
 */
@HiltViewModel
class ShopViewModel @Inject constructor(
    private val userRepository: UserRepository,
    private val shopRepository: ShopRepository,
    private val purchaseShopProductUseCase: PurchaseShopProductUseCase,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShopUiState())
    val uiState = _uiState.asStateFlow()

    private val _event = Channel<ShopEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    // 결과를 알 수 없는(응답을 받지 못한) 구매 요청 (openBonusBoxes와 같은 방식)
    // 이 화면(ViewModel)이 살아 있는 동안 같은 상품·수량으로 다시 사면 같은 requestId를 보낸다
    // → 서버가 이미 처리했으면 다시 차감하지 않는다
    // 상품이나 수량을 바꾸거나, 화면을 나가거나 앱이 종료되면 새 요청으로 본다 (메모리에만 둔다)
    private var pendingPurchase: PendingPurchase? = null

    private data class PendingPurchase(val product: ShopProduct, val quantity: Int, val requestId: String)

    init {
        // 유저가 없으면 세션 만료 처리 (화면은 빈 상태로 남고 로그인 화면으로 이동한다)
        ensureCurrentUserUseCase()
        observeUser()
    }

    private fun observeUser() {
        viewModelScope.launch {
            userRepository.currentUser.collect { user ->
                if (user == null) return@collect
                _uiState.update { state -> state.withUser(user, System.currentTimeMillis()) }
            }
        }
    }

    private fun ShopUiState.withUser(user: User, nowMillis: Long): ShopUiState {
        val materials = ShopProduct.Material.SELLABLE.map { type ->
            val owned = user.item.countOf(type)
            ShopMaterialUiState(
                type = type,
                owned = owned,
                price = type.price,
                maxQuantity = maxPurchasableQuantity(owned, user.gold, type.price)
            )
        }
        // 한정판은 판매 기간에만 보인다 (가진 사람도 기간이 끝나면 상점에서는 보이지 않는다)
        val pots = PotType.entries
            .filter { it.isOnSale(nowMillis) }
            .map { type ->
                val price = requireNotNull(type.price)
                ShopPotUiState(
                    type = type,
                    price = price,
                    isOwned = type.id in user.ownedPotTypes,
                    hasEnoughGold = user.gold >= price
                )
            }
        // 열린 창의 최대 수량도 최신 값으로 (다른 기기 사용·보상 지급으로 보유량·골드가 바뀜)
        val dialog = purchaseDialog?.let { open ->
            val product = open.product
            if (product is ShopProduct.Material) {
                open.copy(maxQuantity = materials.first { it.type == product.type }.maxQuantity)
            } else {
                open
            }
        }
        return copy(
            gold = user.gold,
            materials = materials,
            pots = pots,
            purchaseDialog = dialog,
            isDailyGoldClaimedToday = isDailyGoldClaimedOn(user.dailyGoldClaimedDate, nowMillis)
        )
    }

    /** 재료 가격 버튼: 살 수 없으면 이유를 안내하고, 살 수 있으면 수량 선택 창을 연다 */
    fun onMaterialClick(type: ItemType) {
        if (_uiState.value.isLoading) return
        val material = _uiState.value.materials.firstOrNull { it.type == type } ?: return
        when {
            !material.canBuy -> sendToast(materialUnavailableMessage(material, quantity = 1))
            else -> _uiState.update {
                it.copy(purchaseDialog = ShopPurchaseDialogUiState(ShopProduct.Material(type), material.maxQuantity))
            }
        }
    }

    /** 화분 가격 버튼: 가진 종류·골드 부족이면 안내하고, 아니면 확인 창을 연다 */
    fun onPotClick(type: PotType) {
        if (_uiState.value.isLoading) return
        val pot = _uiState.value.pots.firstOrNull { it.type == type } ?: return
        when {
            pot.isOwned -> sendToast(SHOP_POT_OWNED_MESSAGE)
            !pot.hasEnoughGold -> sendToast(SHOP_NOT_ENOUGH_GOLD_MESSAGE)
            else -> _uiState.update {
                it.copy(purchaseDialog = ShopPurchaseDialogUiState(ShopProduct.Pot(type), maxQuantity = 1))
            }
        }
    }

    fun dismissPurchaseDialog() {
        if (_uiState.value.isLoading) return
        _uiState.update { it.copy(purchaseDialog = null) }
    }

    /** 구매 확인. 성공하면 창을 닫고, 실패하면 창을 그대로 두어 다시 시도할 수 있게 한다 */
    fun purchase(quantity: Int) {
        val dialog = _uiState.value.purchaseDialog ?: return
        if (_uiState.value.isLoading) return
        if (quantity < 1) return
        val product = dialog.product
        // 창이 열린 사이 골드가 줄거나 보유 수가 늘어 고른 수량을 살 수 없게 됨 → 이유를 안내한다 (요청은 보내지 않음)
        if (quantity > dialog.maxQuantity) {
            val material = (product as? ShopProduct.Material)
                ?.let { selected -> _uiState.value.materials.firstOrNull { it.type == selected.type } }
            sendToast(material?.let { materialUnavailableMessage(it, quantity) } ?: SHOP_NOT_ENOUGH_GOLD_MESSAGE)
            return
        }

        val requestId = pendingPurchase
            ?.takeIf { it.product == product && it.quantity == quantity }
            ?.requestId
            ?: UUID.randomUUID().toString()
        pendingPurchase = PendingPurchase(product, quantity, requestId)

        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            try {
                purchaseShopProductUseCase(product, quantity, requestId)
                    .onSuccess {
                        pendingPurchase = null
                        _uiState.update { it.copy(purchaseDialog = null) }
                        sendToast(purchaseSuccessMessage(product, quantity))
                    }
                    .onFailure { error ->
                        // 연결 끊김·서버 오류는 서버에서 처리됐을 수도 있으므로 다음 시도에 같은 requestId를 쓴다
                        // 골드 부족 등 서버가 거절한 경우는 처리되지 않았으므로 버린다
                        if (error !is AppError.Network && error !is AppError.Server) {
                            pendingPurchase = null
                        }
                        when (error) {
                            // PurchaseShopProductUseCase가 이미 ensureCurrentUserUseCase로 세션 만료를 알렸다
                            is AppError.UnknownUser -> Unit
                            // 앱 내부 수량 확인 실패: 사용자가 대처할 수 없어 안내하지 않는다 (위에서 수량을 먼저 걸러 실제로는 오지 않음)
                            is AppError.Debug -> Unit
                            is AppError.Network -> sendToast(SHOP_NETWORK_ERROR_MESSAGE)
                            else -> sendToast(error.message)
                        }
                    }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    /**
     * "눌러서 100골드 받기". 오늘 받았으면 버튼이 막혀 있다
     * 기기 날짜가 틀려 버튼이 열려 있어도 서버가 서버 날짜로 판정해 "이미 받음"을 알려 준다
     */
    fun claimDailyGold() {
        if (_uiState.value.isClaimingGold || _uiState.value.isDailyGoldClaimedToday) return
        if (ensureCurrentUserUseCase() is Result.Failure) return

        _uiState.update { it.copy(isClaimingGold = true) }
        viewModelScope.launch {
            try {
                shopRepository.claimDailyGold()
                    .onSuccess { result ->
                        // 유저 문서 변경이 도착하기 전에 다시 누르지 않게 바로 막는다 (도착하면 같은 값으로 다시 계산된다)
                        _uiState.update { it.copy(isDailyGoldClaimedToday = true) }
                        when (result) {
                            is DailyGoldResult.Claimed -> sendToast("${formatGold(result.amount)}골드를 받았어요.")
                            DailyGoldResult.AlreadyClaimed -> sendToast(DAILY_GOLD_ALREADY_CLAIMED_MESSAGE)
                        }
                    }
                    .onFailure { error ->
                        when (error) {
                            is AppError.Network -> sendToast(SHOP_NETWORK_ERROR_MESSAGE)
                            else -> sendToast(error.message)
                        }
                    }
            } finally {
                _uiState.update { it.copy(isClaimingGold = false) }
            }
        }
    }

    /** 재료를 [quantity]개 살 수 없는 이유: 상한을 넘으면 상한 안내, 아니면 골드 부족 */
    private fun materialUnavailableMessage(material: ShopMaterialUiState, quantity: Int): String =
        if (material.owned + quantity > ITEM_COUNT_LIMIT) SHOP_ITEM_LIMIT_MESSAGE else SHOP_NOT_ENOUGH_GOLD_MESSAGE

    private fun purchaseSuccessMessage(product: ShopProduct, quantity: Int): String = when (product) {
        is ShopProduct.Material -> "${product.type.kor} ${formatGold(quantity)}개를 샀어요."
        is ShopProduct.Pot -> "${product.type.displayName} 화분을 샀어요. 새 화분을 만들 때 고를 수 있어요."
    }

    private fun sendToast(message: String) {
        viewModelScope.launch { _event.send(ShopEvent.ShowToast(message)) }
    }
}
