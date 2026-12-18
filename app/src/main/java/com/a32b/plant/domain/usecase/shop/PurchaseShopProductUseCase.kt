package com.a32b.plant.domain.usecase.shop

import com.a32b.plant.domain.error.AppError
import com.a32b.plant.domain.model.ITEM_COUNT_LIMIT
import com.a32b.plant.domain.model.ShopProduct
import com.a32b.plant.domain.repository.ShopRepository
import com.a32b.plant.domain.result.Result
import com.a32b.plant.domain.usecase.session.EnsureCurrentUserUseCase
import javax.inject.Inject

/**
 * 상점 구매 (#890). 잔액·상한·보유 확인과 지급은 서버 함수가 하고(온라인 전용), 여기서는 요청 값과 세션만 먼저 확인한다.
 *
 * @param quantity 재료는 1~[ITEM_COUNT_LIMIT], 화분 종류는 1
 * @param requestId 같은 요청을 다시 보낼 때(응답을 받지 못한 뒤 재시도) 같은 값을 넘긴다.
 *   서버가 이미 처리한 요청이면 다시 차감하지 않는다
 */
class PurchaseShopProductUseCase @Inject constructor(
    private val repository: ShopRepository,
    private val ensureCurrentUserUseCase: EnsureCurrentUserUseCase
) {
    suspend operator fun invoke(product: ShopProduct, quantity: Int, requestId: String): Result<Unit> {
        val validRange = when (product) {
            is ShopProduct.Material -> 1..ITEM_COUNT_LIMIT
            is ShopProduct.Pot -> 1..1
        }
        if (quantity !in validRange) return Result.Failure(AppError.Debug("상점 구매 수량 오류: $product, $quantity"))

        // 사용자는 서버가 로그인 토큰으로 확인한다. 여기서는 세션 만료만 먼저 확인한다
        val sessionCheck = ensureCurrentUserUseCase()
        if (sessionCheck is Result.Failure) return Result.Failure(sessionCheck.error)

        return repository.purchase(product, quantity, requestId)
    }
}
