package com.a32b.plant.presentation.shop.viewmodel

import com.a32b.plant.core.util.KST_ZONE_ID
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.DailyGoldResult
import com.a32b.plant.domain.model.ITEM_COUNT_LIMIT
import com.a32b.plant.domain.model.Item
import com.a32b.plant.domain.model.ShopProduct
import com.a32b.plant.domain.model.User
import com.a32b.plant.domain.repository.ShopRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.session.SessionExpiredNotifier
import com.a32b.plant.domain.session.SessionExpiredReason
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotType
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import com.a32b.plant.domain.usecase.shop.PurchaseShopProductUseCase
import com.a32b.plant.fake.FakeUserRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** 상점 화면 상태·구매 요청 (#890) */
@OptIn(ExperimentalCoroutinesApi::class)
class ShopViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class FakeShopRepository : ShopRepository {
        val purchases = mutableListOf<Triple<ShopProduct, Int, String>>()
        var purchaseResult: Result<Unit> = Result.Success(Unit)
        var purchaseGate: CompletableDeferred<Unit>? = null
        var dailyGoldResult: Result<DailyGoldResult> = Result.Success(DailyGoldResult.Claimed(100))
        var dailyGoldCalls = 0

        override suspend fun purchase(product: ShopProduct, quantity: Int, requestId: String): Result<Unit> {
            purchases += Triple(product, quantity, requestId)
            purchaseGate?.await()
            return purchaseResult
        }

        override suspend fun claimDailyGold(): Result<DailyGoldResult> {
            dailyGoldCalls++
            return dailyGoldResult
        }
    }

    private fun user(gold: Int, item: Item = Item(0, 0, 0, 0, 0, 0), ownedPotTypes: List<String> = emptyList()) =
        User.create().copy(uid = "uid", gold = gold, item = item, ownedPotTypes = ownedPotTypes)

    private fun runShopTest(
        initialUser: User?,
        block: suspend TestScope.(FakeUserRepository, FakeShopRepository, ShopViewModel, List<ShopEvent>) -> Unit
    ) = runTest(dispatcher) {
        val users = FakeUserRepository(initialUser)
        val shop = FakeShopRepository()
        val ensure = EnsureCurrentUserUseCase(users, object : SessionExpiredNotifier {
            override fun notifySessionExpired(reason: SessionExpiredReason) = Unit
        })
        val viewModel = ShopViewModel(users, shop, PurchaseShopProductUseCase(shop, ensure), ensure)
        val events = mutableListOf<ShopEvent>()
        val job = launch { viewModel.event.toList(events) }
        block(users, shop, viewModel, events)
        job.cancel()
    }

    private fun List<ShopEvent>.toasts() = filterIsInstance<ShopEvent.ShowToast>().map { it.message }

    @Test
    fun `state shows gold, owned items and max quantity`() = runShopTest(
        user(gold = 300, item = Item(heart = ITEM_COUNT_LIMIT - 1, sun = 2, water = 0, fertilizer = 0, nutrient = 0, box = 0))
    ) { _, _, viewModel, _ ->
        val state = viewModel.uiState.value
        assertEquals(300, state.gold)
        val heart = state.materials.first { it.type == ItemType.HEART }
        // 골드로는 6개지만 상한까지 1개
        assertEquals(1, heart.maxQuantity)
        val sun = state.materials.first { it.type == ItemType.SUN }
        assertEquals(2, sun.owned)
        assertEquals(3, sun.maxQuantity)
        assertEquals(0, state.materials.first { it.type == ItemType.NUTRIENT }.maxQuantity)
        assertFalse(state.materials.any { it.type == ItemType.BOX })
    }

    @Test
    fun `state follows user document updates`() = runShopTest(user(gold = 0)) { users, _, viewModel, _ ->
        users.currentUser.value = user(gold = 1250, ownedPotTypes = listOf("cactus1"))

        val state = viewModel.uiState.value
        assertEquals(1250, state.gold)
        assertTrue(state.pots.first { it.type == PotType.CACTUS1 }.isOwned)
        assertFalse(state.pots.any { it.type == PotType.DEFAULT })
    }

    @Test
    fun `not enough gold shows toast instead of dialog`() = runShopTest(user(gold = 49)) { _, shop, viewModel, events ->
        viewModel.onMaterialClick(ItemType.HEART)
        viewModel.onPotClick(PotType.CACTUS1)
        runCurrent()

        assertNull(viewModel.uiState.value.purchaseDialog)
        assertEquals(listOf(SHOP_NOT_ENOUGH_GOLD_MESSAGE, SHOP_NOT_ENOUGH_GOLD_MESSAGE), events.toasts())
        assertTrue(shop.purchases.isEmpty())
    }

    @Test
    fun `item at limit shows limit toast`() = runShopTest(
        user(gold = 100_000, item = Item(ITEM_COUNT_LIMIT, 0, 0, 0, 0, 0))
    ) { _, _, viewModel, events ->
        viewModel.onMaterialClick(ItemType.HEART)
        runCurrent()

        assertNull(viewModel.uiState.value.purchaseDialog)
        assertEquals(listOf(SHOP_ITEM_LIMIT_MESSAGE), events.toasts())
    }

    @Test
    fun `owned pot shows owned toast`() = runShopTest(
        user(gold = 10_000, ownedPotTypes = listOf("cactus1"))
    ) { _, _, viewModel, events ->
        viewModel.onPotClick(PotType.CACTUS1)
        runCurrent()

        assertNull(viewModel.uiState.value.purchaseDialog)
        assertEquals(listOf(SHOP_POT_OWNED_MESSAGE), events.toasts())
    }

    @Test
    fun `successful purchase closes dialog`() = runShopTest(user(gold = 1000)) { _, shop, viewModel, events ->
        viewModel.onMaterialClick(ItemType.SUN)
        assertEquals(10, viewModel.uiState.value.purchaseDialog?.maxQuantity)

        viewModel.purchase(3)
        runCurrent()

        assertEquals(ShopProduct.Material(ItemType.SUN) to 3, shop.purchases.single().let { it.first to it.second })
        assertNull(viewModel.uiState.value.purchaseDialog)
        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(listOf("햇빛 3개를 샀어요."), events.toasts())
    }

    @Test
    fun `quantity above max shows reason without request`() = runShopTest(user(gold = 100)) { _, shop, viewModel, events ->
        viewModel.onMaterialClick(ItemType.HEART)
        viewModel.purchase(3)
        runCurrent()

        assertTrue(shop.purchases.isEmpty())
        assertEquals(listOf(SHOP_NOT_ENOUGH_GOLD_MESSAGE), events.toasts())
    }

    @Test
    fun `gold drops to zero while dialog is open shows not enough gold`() = runShopTest(user(gold = 100)) { users, shop, viewModel, events ->
        viewModel.onMaterialClick(ItemType.HEART)
        // 응답을 받지 못한 구매가 서버에서는 처리됐거나, 다른 기기에서 골드를 씀 → 구독으로 골드가 0이 된다
        users.currentUser.value = user(gold = 0)
        runCurrent()
        assertEquals(0, viewModel.uiState.value.purchaseDialog?.maxQuantity)

        // 화면은 수량을 1로 두고 구매 버튼도 눌린다
        viewModel.purchase(1)
        runCurrent()

        assertTrue(shop.purchases.isEmpty())
        assertEquals(listOf(SHOP_NOT_ENOUGH_GOLD_MESSAGE), events.toasts())
        // 창은 그대로 둔다 (닫기는 사용자가)
        assertTrue(viewModel.uiState.value.purchaseDialog != null)
    }

    @Test
    fun `item reaches limit while dialog is open shows limit message`() = runShopTest(
        user(gold = 1000, item = Item(heart = ITEM_COUNT_LIMIT - 1, sun = 0, water = 0, fertilizer = 0, nutrient = 0, box = 0))
    ) { users, shop, viewModel, events ->
        viewModel.onMaterialClick(ItemType.HEART)
        users.currentUser.value =
            user(gold = 1000, item = Item(heart = ITEM_COUNT_LIMIT, sun = 0, water = 0, fertilizer = 0, nutrient = 0, box = 0))
        runCurrent()

        viewModel.purchase(1)
        runCurrent()

        assertTrue(shop.purchases.isEmpty())
        assertEquals(listOf(SHOP_ITEM_LIMIT_MESSAGE), events.toasts())
    }

    @Test
    fun `internal debug error is not shown`() = runShopTest(user(gold = 1000)) { _, shop, viewModel, events ->
        shop.purchaseResult = Result.Failure(AppError.Debug("상점 구매 수량 오류"))
        viewModel.onMaterialClick(ItemType.HEART)
        viewModel.purchase(1)
        runCurrent()

        assertTrue(events.toasts().isEmpty())
    }

    @Test
    fun `double tap sends one request while purchasing`() = runShopTest(user(gold = 1000)) { _, shop, viewModel, _ ->
        shop.purchaseGate = CompletableDeferred()
        viewModel.onMaterialClick(ItemType.HEART)

        viewModel.purchase(1)
        viewModel.purchase(1)
        viewModel.dismissPurchaseDialog()
        runCurrent()

        assertEquals(1, shop.purchases.size)
        assertTrue(viewModel.uiState.value.isLoading)
        assertNotNull(viewModel.uiState.value.purchaseDialog)
        shop.purchaseGate!!.complete(Unit)
        runCurrent()
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `network failure retries with same request id and keeps dialog`() = runShopTest(user(gold = 1000)) { _, shop, viewModel, events ->
        shop.purchaseResult = Result.Failure(AppError.Network())
        viewModel.onMaterialClick(ItemType.HEART)
        viewModel.purchase(2)
        runCurrent()

        assertNotNull(viewModel.uiState.value.purchaseDialog)
        assertEquals(listOf(SHOP_NETWORK_ERROR_MESSAGE), events.toasts())

        shop.purchaseResult = Result.Success(Unit)
        viewModel.purchase(2)
        runCurrent()

        assertEquals(2, shop.purchases.size)
        assertEquals(shop.purchases[0].third, shop.purchases[1].third)
    }

    @Test
    fun `rejected purchase uses new request id next time`() = runShopTest(user(gold = 1000)) { _, shop, viewModel, events ->
        shop.purchaseResult = Result.Failure(AppError.Custom("골드가 부족해요."))
        viewModel.onMaterialClick(ItemType.HEART)
        viewModel.purchase(2)
        runCurrent()
        viewModel.purchase(2)
        runCurrent()

        assertEquals(listOf("골드가 부족해요.", "골드가 부족해요."), events.toasts())
        assertTrue(shop.purchases[0].third != shop.purchases[1].third)
    }

    @Test
    fun `changing quantity after network failure uses new request id`() = runShopTest(user(gold = 1000)) { _, shop, viewModel, _ ->
        shop.purchaseResult = Result.Failure(AppError.Network())
        viewModel.onMaterialClick(ItemType.HEART)
        viewModel.purchase(2)
        runCurrent()
        viewModel.purchase(3)
        runCurrent()

        assertTrue(shop.purchases[0].third != shop.purchases[1].third)
    }

    @Test
    fun `daily gold already claimed shows message`() = runShopTest(user(gold = 0)) { _, shop, viewModel, events ->
        shop.dailyGoldResult = Result.Success(DailyGoldResult.AlreadyClaimed)
        viewModel.claimDailyGold()
        runCurrent()

        assertEquals(listOf(DAILY_GOLD_ALREADY_CLAIMED_MESSAGE), events.toasts())
        assertFalse(viewModel.uiState.value.isClaimingGold)
    }

    @Test
    fun `daily gold success shows amount`() = runShopTest(user(gold = 0)) { _, shop, viewModel, events ->
        viewModel.claimDailyGold()
        runCurrent()

        assertEquals(1, shop.dailyGoldCalls)
        assertEquals(listOf("100골드를 받았어요."), events.toasts())
    }

    @Test
    fun `no user does not call server`() = runShopTest(null) { _, shop, viewModel, _ ->
        viewModel.claimDailyGold()
        runCurrent()

        assertEquals(0, shop.dailyGoldCalls)
    }

    @Test
    fun `daily gold claimed today disables button and skips server`() = runShopTest(
        User.create().copy(uid = "uid", dailyGoldClaimedDate = LocalDate.now(KST_ZONE_ID).toString())
    ) { _, shop, viewModel, _ ->
        assertTrue(viewModel.uiState.value.isDailyGoldClaimedToday)

        viewModel.claimDailyGold()
        runCurrent()

        assertEquals(0, shop.dailyGoldCalls)
    }

    @Test
    fun `daily gold claimed on another day keeps button enabled`() = runShopTest(
        User.create().copy(uid = "uid", dailyGoldClaimedDate = "2000-01-01")
    ) { _, _, viewModel, _ ->
        assertFalse(viewModel.uiState.value.isDailyGoldClaimedToday)
    }

    @Test
    fun `daily gold success disables button before user document arrives`() = runShopTest(user(gold = 0)) { _, _, viewModel, _ ->
        viewModel.claimDailyGold()
        runCurrent()

        assertTrue(viewModel.uiState.value.isDailyGoldClaimedToday)
    }
}
