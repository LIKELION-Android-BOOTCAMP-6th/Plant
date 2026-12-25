package com.a32b.plant.domain.model

import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 상점 수량 상한·판매 상품 (#890) */
class ShopTest {

    @Test
    fun `max quantity is limited by gold`() {
        assertEquals(3, maxPurchasableQuantity(owned = 0, gold = 199, price = 50))
        assertEquals(0, maxPurchasableQuantity(owned = 0, gold = 49, price = 50))
    }

    @Test
    fun `max quantity never exceeds item count limit`() {
        assertEquals(2, maxPurchasableQuantity(owned = ITEM_COUNT_LIMIT - 2, gold = 1_000_000, price = 50))
        assertEquals(0, maxPurchasableQuantity(owned = ITEM_COUNT_LIMIT, gold = 1_000_000, price = 50))
        // 상한을 넘게 가진 예전 데이터도 음수가 되지 않는다
        assertEquals(0, maxPurchasableQuantity(owned = ITEM_COUNT_LIMIT + 5, gold = 1_000_000, price = 50))
    }

    @Test
    fun `negative gold or zero price cannot buy`() {
        assertEquals(0, maxPurchasableQuantity(owned = 0, gold = -100, price = 50))
        assertEquals(0, maxPurchasableQuantity(owned = 0, gold = 100, price = 0))
    }

    @Test
    fun `bonus box and gold are not sold`() {
        assertEquals(
            listOf(ItemType.HEART, ItemType.SUN, ItemType.WATER, ItemType.FERTILIZER, ItemType.NUTRIENT),
            ShopProduct.Material.SELLABLE
        )
        assertTrue(runCatching { ShopProduct.Material(ItemType.BOX) }.isFailure)
        assertTrue(runCatching { ShopProduct.Pot(PotType.DEFAULT) }.isFailure)
    }

    @Test
    fun `limited pot type is on sale until the last millisecond`() {
        val end = PotType.XMAS1.saleEndsAtMillis!!
        assertTrue(PotType.XMAS1.isOnSale(end))
        assertFalse(PotType.XMAS1.isOnSale(end + 1))
        assertTrue(PotType.CACTUS1.isOnSale(Long.MAX_VALUE))
        assertFalse(PotType.DEFAULT.isOnSale(0L))
    }

    @Test
    fun `daily gold claimed check uses KST date`() {
        // 2026-12-17T15:00:00Z = KST 12-18 00:00
        val kstMidnight = 1_797_519_600_000L
        assertTrue(isDailyGoldClaimedOn("2026-12-18", kstMidnight))
        assertFalse(isDailyGoldClaimedOn("2026-12-17", kstMidnight))
        // 1ms 전은 KST로 아직 12-17
        assertTrue(isDailyGoldClaimedOn("2026-12-17", kstMidnight - 1))
        assertFalse(isDailyGoldClaimedOn(null, kstMidnight))
    }
}
