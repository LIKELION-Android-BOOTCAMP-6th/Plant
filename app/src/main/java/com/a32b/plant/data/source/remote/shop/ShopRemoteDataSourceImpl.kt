package com.a32b.plant.data.source.remote.shop

import com.a32b.plant.data.model.DailyGoldResultDto
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ShopRemoteDataSourceImpl @Inject constructor(
    private val functions: FirebaseFunctions
) : ShopRemoteDataSource {

    override suspend fun purchase(kind: String, id: String, quantity: Int, requestId: String) {
        functions.getHttpsCallable("purchaseShopItem")
            .call(
                mapOf(
                    "kind" to kind,
                    "id" to id,
                    "quantity" to quantity,
                    "requestId" to requestId
                )
            )
            .await()
    }

    override suspend fun claimDailyGold(): DailyGoldResultDto {
        val result = functions.getHttpsCallable("claimDailyGold").call().await()
        val data = result.getData() as? Map<*, *>
        return DailyGoldResultDto(
            status = data?.get("status") as? String ?: "",
            amount = (data?.get("amount") as? Number)?.toInt() ?: 0
        )
    }
}
