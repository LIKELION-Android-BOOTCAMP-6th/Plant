package com.a32b.plant.domain.repository

import com.a32b.plant.domain.model.DailyGoldResult
import com.a32b.plant.domain.model.ShopProduct
import com.a32b.plant.domain.result.Result

/**
 * 상점 (#890). 사용자는 서버가 로그인 토큰으로 확인하므로 uid를 받지 않는다
 */
interface ShopRepository {
    /**
     * 상품을 산다. 골드 차감과 지급은 서버 함수가 한 트랜잭션에서 한다.
     * 같은 [requestId]는 서버에서 한 번만 처리된다 (응답을 받지 못한 뒤 재시도할 때 같은 값을 넘긴다)
     */
    suspend fun purchase(product: ShopProduct, quantity: Int, requestId: String): Result<Unit>

    /** 오늘(KST, 서버 시각 기준)의 골드를 받는다. 하루 한 번만 지급된다 */
    suspend fun claimDailyGold(): Result<DailyGoldResult>
}
