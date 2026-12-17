package com.a32b.plant.data.model

/**
 * 매일 골드 함수(functions/index.js claimDailyGold)의 응답 (#890)
 * status: "SUCCESS" 또는 "ALREADY_CLAIMED", amount: 이번에 받은 골드 (이미 받았으면 0)
 */
data class DailyGoldResultDto(
    var status: String = "",
    var amount: Int = 0
)
