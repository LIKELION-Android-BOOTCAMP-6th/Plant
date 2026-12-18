package com.a32b.plant.domain.model

import com.a32b.plant.core.util.KST_ZONE_ID
import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotType
import java.time.Instant

/**
 * 상점에서 파는 상품 (#890). 구매는 서버 함수 purchaseShopItem(functions/index.js)이 처리하고,
 * 가격·판매 기간은 서버 값(functions/shop.js, functions/potTypes.js)이 기준이다. 앱의 가격은 표시용이다
 */
sealed interface ShopProduct {
    /** 1개 가격 (골드) */
    val price: Int

    /** 성장 재료. 보너스 박스는 팔지 않는다 ([SELLABLE] 참고) */
    data class Material(val type: ItemType) : ShopProduct {
        init {
            require(type in SELLABLE) { "상점에서 팔지 않는 아이템: $type" }
        }

        override val price: Int get() = type.price

        companion object {
            /** 상점에서 파는 재료 (순서 = 화면 순서). 서버 SHOP_ITEMS(functions/shop.js)와 같아야 한다 */
            val SELLABLE: List<ItemType> = listOf(
                ItemType.HEART, ItemType.SUN, ItemType.WATER, ItemType.FERTILIZER, ItemType.NUTRIENT
            )
        }
    }

    /** 화분 종류 (#889). 기본 종류는 팔지 않는다 */
    data class Pot(val type: PotType) : ShopProduct {
        init {
            require(type.price != null) { "상점에서 팔지 않는 화분 종류: $type" }
        }

        override val price: Int get() = requireNotNull(type.price)
    }
}

/** 재료 보유 상한 (#886). 서버 ITEM_COUNT_LIMIT(functions/calculations.js)와 같아야 한다 */
const val ITEM_COUNT_LIMIT = 9999

/** 매일 받는 골드 (표시용). 서버 DAILY_GOLD_AMOUNT(functions/shop.js)와 같아야 한다 */
const val DAILY_GOLD_AMOUNT = 100

/**
 * 오늘(KST) 매일 골드를 이미 받았는지 (버튼 표시용)
 * 서버 claimDailyGold와 같은 날짜 키("yyyy-MM-dd")로 비교한다. 실제 판정은 서버 시각으로 하므로,
 * 기기 날짜가 틀리면 표시만 다를 수 있다 (그때 누르면 서버가 결과를 알려 준다)
 */
fun isDailyGoldClaimedOn(claimedDate: String?, nowMillis: Long): Boolean {
    if (claimedDate == null) return false
    val todayKey = Instant.ofEpochMilli(nowMillis).atZone(KST_ZONE_ID).toLocalDate().toString()
    return claimedDate == todayKey
}

/**
 * 재료를 한 번에 살 수 있는 최대 수량.
 * 사면 보유 상한을 넘는 수량과 골드가 모자란 수량은 고를 수 없다 (서버도 같은 기준으로 거절한다).
 * 0이면 살 수 없다 (상한 도달 또는 1개 살 골드도 없음)
 */
fun maxPurchasableQuantity(owned: Int, gold: Int, price: Int): Int {
    if (price <= 0) return 0
    val byLimit = ITEM_COUNT_LIMIT - owned.coerceAtLeast(0)
    val byGold = gold.coerceAtLeast(0) / price
    return minOf(byLimit, byGold).coerceAtLeast(0)
}

/** 매일 골드 받기 결과 */
sealed interface DailyGoldResult {
    data class Claimed(val amount: Int) : DailyGoldResult
    data object AlreadyClaimed : DailyGoldResult
}
