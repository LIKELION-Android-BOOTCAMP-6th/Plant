package com.a32b.plant.data.mapper

import com.a32b.plant.data.model.DailyGoldResultDto
import com.a32b.plant.domain.model.DailyGoldResult
import com.a32b.plant.domain.model.ShopProduct

/** 서버 purchaseShopItem 요청의 kind (functions/shop.js SHOP_KIND) */
internal val ShopProduct.requestKind: String
    get() = when (this) {
        is ShopProduct.Material -> "item"
        is ShopProduct.Pot -> "potType"
    }

/** 서버 purchaseShopItem 요청의 id: 재료는 ItemType 이름, 화분은 종류 id */
internal val ShopProduct.requestProductId: String
    get() = when (this) {
        is ShopProduct.Material -> type.name
        is ShopProduct.Pot -> type.id
    }

/** 알 수 없는 status면 null (서버와 앱 버전이 맞지 않음) */
fun DailyGoldResultDto.toDomain(): DailyGoldResult? = when (status) {
    "SUCCESS" -> DailyGoldResult.Claimed(amount)
    "ALREADY_CLAIMED" -> DailyGoldResult.AlreadyClaimed
    else -> null
}
