package com.a32b.plant.data.source.remote.shop

import com.a32b.plant.data.model.DailyGoldResultDto

interface ShopRemoteDataSource {
    /**
     * 상점 구매 함수(purchaseShopItem)를 부른다.
     * @param kind "item" 또는 "potType"
     * @param id 재료는 ItemType 이름(예: "HEART"), 화분 종류는 종류 id(예: "cactus1")
     */
    suspend fun purchase(kind: String, id: String, quantity: Int, requestId: String)

    suspend fun claimDailyGold(): DailyGoldResultDto
}
