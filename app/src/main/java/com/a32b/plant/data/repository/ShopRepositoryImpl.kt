package com.a32b.plant.data.repository

import android.util.Log
import com.a32b.plant.core.util.safeRunCatching
import com.a32b.plant.data.error.toFunctionsAppError
import com.a32b.plant.data.mapper.requestKind
import com.a32b.plant.data.mapper.requestProductId
import com.a32b.plant.data.mapper.toDomain
import com.a32b.plant.data.source.remote.shop.ShopRemoteDataSource
import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.DailyGoldResult
import com.a32b.plant.domain.model.ShopProduct
import com.a32b.plant.domain.repository.ShopRepository
import com.a32b.plant.domain.result.Result
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ShopRepositoryImpl @Inject constructor(
    private val shopRemoteDataSource: ShopRemoteDataSource
) : ShopRepository {

    override suspend fun purchase(product: ShopProduct, quantity: Int, requestId: String): Result<Unit> = safeRunCatching {
        shopRemoteDataSource.purchase(product.requestKind, product.requestProductId, quantity, requestId)
    }.fold(
        onSuccess = { Result.Success(Unit) },
        onFailure = { e ->
            Log.e("ShopRepository", "상점 구매 함수 호출 실패: ${e.message}", e)
            // 골드 부족 등 서버가 보낸 안내 문구는 AppError.Custom으로, 오프라인은 AppError.Network로 바뀐다
            Result.Failure(e.toFunctionsAppError())
        }
    )

    override suspend fun claimDailyGold(): Result<DailyGoldResult> = safeRunCatching {
        shopRemoteDataSource.claimDailyGold()
    }.fold(
        onSuccess = { dto ->
            dto.toDomain()?.let { Result.Success(it) } ?: run {
                Log.e("ShopRepository", "매일 골드 함수 응답을 해석할 수 없음: $dto")
                Result.Failure(AppError.Server())
            }
        },
        onFailure = { e ->
            Log.e("ShopRepository", "매일 골드 함수 호출 실패: ${e.message}", e)
            Result.Failure(e.toFunctionsAppError())
        }
    )
}
