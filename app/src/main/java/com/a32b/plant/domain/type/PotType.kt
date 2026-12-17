package com.a32b.plant.domain.type

import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 화분 종류 (#889, docs/POT_TYPES.md)
 *
 * 서버 functions/potTypes.js의 POT_TYPES와 같은 id·값이어야 한다. 가격·판매 기간은 서버 값이 기준이다 (#890 구매 함수)
 * - [id]: Firestore에 저장하는 값. 기본 종류만 "default", 나머지는 소문자 이름 + 번호 (예: "cactus1")
 * - [price]: 골드. 기본 종류는 팔지 않으므로 null
 * - [saleEndsAtMillis]: 판매 마지막 시각. null이면 상시 판매
 *
 * 순서는 새 화분 만들기·프로필 고르기에서 보여 주는 순서다 (기본이 맨 앞)
 */
enum class PotType(
    val id: String,
    val displayName: String,
    val price: Int?,
    val isLimited: Boolean,
    val saleEndsAtMillis: Long?,
) {
    DEFAULT("default", "기본 화분", price = null, isLimited = false, saleEndsAtMillis = null),
    CACTUS1("cactus1", "선인장", price = 3000, isLimited = false, saleEndsAtMillis = null),
    SUNFLOWER1("sunflower1", "해바라기", price = 3000, isLimited = false, saleEndsAtMillis = null),
    BAMBOO1("bamboo1", "대나무", price = 3000, isLimited = false, saleEndsAtMillis = null),
    XMAS1(
        "xmas1", "크리스마스 트리", price = 5000, isLimited = true,
        // 2027-01-04(월) 23:59 KST까지
        saleEndsAtMillis = ZonedDateTime.of(2027, 1, 4, 23, 59, 59, 999_000_000, ZoneId.of("Asia/Seoul"))
            .toInstant().toEpochMilli(),
    );

    /**
     * 그 시각에 상점에서 파는 종류인지 (#890). 기본 종류는 팔지 않는다.
     * 서버 isPotTypeOnSale(functions/potTypes.js)과 같은 기준이다 (판매 마지막 시각까지 포함)
     */
    fun isOnSale(nowMillis: Long): Boolean =
        price != null && (saleEndsAtMillis == null || nowMillis <= saleEndsAtMillis)

    companion object {
        /** 기본 종류 id (DEFAULT.id와 같은 값). 이동 경로 인자 기본값처럼 상수가 필요한 곳에서 쓴다 */
        const val DEFAULT_ID = "default"

        /** 종류 id 형식: 소문자 이름 + 번호, 16자 이하 (firestore.rules isPotTypeId와 같은 기준) */
        private val ID_PATTERN = Regex("[a-z]+[0-9]+")
        private const val ID_MAX_LENGTH = 16

        fun isTypeId(value: String): Boolean = value.length <= ID_MAX_LENGTH && ID_PATTERN.matches(value)

        /**
         * 저장된 id로 종류를 찾는다.
         * 없음(옛 화분)·"default"·앱이 모르는 id(앱보다 새 종류)·잘못된 값은 모두 기본 종류로 그린다
         */
        fun fromId(id: String?): PotType = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
