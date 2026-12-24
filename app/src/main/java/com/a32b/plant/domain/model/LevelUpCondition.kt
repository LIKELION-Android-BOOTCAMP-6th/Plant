package com.a32b.plant.domain.model

import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotType

data class LevelUpCondition(
    val minHoursForLevelUp: Long,    // 레벨업 가능 최소 시간(누적) — 레벨업 버튼 활성화 기준, 홈 진행 바 100% 기준
    val requiredItems: Map<ItemType, Int>
)

/**
 * 레벨업 조건 표
 * - 누적 학습 시간은 모든 화분 종류가 같고, 재료 개수는 종류마다 다르다 (#1023)
 * - 레벨마다 재료를 골드로 환산한 합계(ItemType.price)는 모든 종류가 같다 (PotLevelConditionsTest가 확인)
 *
 * firestore.rules의 levelUpMinStudyMs·levelUpRequiredItems와 같아야 한다. 값을 바꾸면 두 곳을 함께 수정한다.
 * rules-test/test/potLevelUp.test.js가 이 파일의 MIN_HOURS와 `PotType.이름 -> listOf(items(...))`를 글자로 읽으므로,
 * 표의 모양을 바꾸면 그 테스트의 정규식도 함께 고친다
 */
object PotLevelConditions {
    // [현재 레벨] → 다음 레벨로 올리는 데 필요한 누적 학습 시간
    private val MIN_HOURS = listOf(1L, 5L, 15L, 30L, 70L, 150L)

    // [현재 레벨] → 다음 레벨로 올리는 데 필요한 재료
    // else를 두지 않는다 — 종류를 추가하고 표를 빠뜨리면 컴파일되지 않는다
    private fun requiredItemsOf(potType: PotType): List<Map<ItemType, Int>> = when (potType) {
        PotType.DEFAULT -> listOf(
            items(heart = 1),
            items(heart = 5, sun = 3, water = 1),
            items(heart = 22, sun = 15, water = 5),
            items(sun = 13, water = 4, fertilizer = 3),
            items(heart = 30, sun = 17, fertilizer = 10, nutrient = 1),
            items(heart = 50, sun = 30, water = 35, fertilizer = 10, nutrient = 5),
        )
        // 물을 적게, 햇빛을 많이
        PotType.CACTUS1 -> listOf(
            items(heart = 1),
            items(heart = 6, sun = 5),
            items(heart = 23, sun = 22, water = 2),
            items(sun = 18, water = 2, fertilizer = 3),
            items(heart = 30, sun = 26, fertilizer = 8, nutrient = 1),
            items(heart = 50, sun = 50, water = 27, fertilizer = 10, nutrient = 5),
        )
        // 햇빛을 많이, 정성을 적게
        PotType.SUNFLOWER1 -> listOf(
            items(heart = 1),
            items(heart = 3, sun = 4, water = 1),
            items(heart = 14, sun = 19, water = 5),
            items(sun = 15, water = 5, fertilizer = 2),
            items(heart = 16, sun = 24, fertilizer = 10, nutrient = 1),
            items(heart = 38, sun = 45, water = 35, fertilizer = 8, nutrient = 5),
        )
        // 물을 많이, 햇빛을 적게
        PotType.BAMBOO1 -> listOf(
            items(heart = 1),
            items(heart = 4, sun = 1, water = 2),
            items(heart = 22, sun = 10, water = 7),
            items(sun = 8, water = 6, fertilizer = 3),
            items(heart = 29, sun = 12, water = 4, fertilizer = 9, nutrient = 1),
            items(heart = 40, sun = 20, water = 41, fertilizer = 10, nutrient = 5),
        )
        // 정성을 많이, 비료를 적게
        PotType.XMAS1 -> listOf(
            items(heart = 1),
            items(heart = 7, sun = 2, water = 1),
            items(heart = 30, sun = 11, water = 5),
            items(heart = 9, sun = 13, water = 4, fertilizer = 2),
            items(heart = 48, sun = 17, fertilizer = 8, nutrient = 1),
            items(heart = 70, sun = 29, water = 35, fertilizer = 8, nutrient = 5),
        )
    }

    /** 필요 없는 재료(0개)는 담지 않는다 — 레벨업 창에 표시하거나 차감하지 않는다 */
    private fun items(
        heart: Int = 0,
        sun: Int = 0,
        water: Int = 0,
        fertilizer: Int = 0,
        nutrient: Int = 0
    ): Map<ItemType, Int> = mapOf(
        ItemType.HEART to heart,
        ItemType.SUN to sun,
        ItemType.WATER to water,
        ItemType.FERTILIZER to fertilizer,
        ItemType.NUTRIENT to nutrient
    ).filterValues { it > 0 }

    private val conditions: Map<PotType, List<LevelUpCondition>> = PotType.entries.associateWith { potType ->
        MIN_HOURS.zip(requiredItemsOf(potType)) { minHours, items -> LevelUpCondition(minHours, items) }
    }

    // 최고 레벨: 다음 레벨로 올리는 조건이 있는 마지막 레벨 + 1 (firestore.rules의 maxPotLevel()과 같은 기준)
    val MAX_LEVEL: Int = MIN_HOURS.size

    /** 그 종류의 화분을 다음 레벨로 올리는 조건. 최고 레벨이면 null */
    fun getCondition(potType: PotType, currentLevel: Int): LevelUpCondition? =
        conditions.getValue(potType).getOrNull(currentLevel)

    /** 레벨업 가능 최소 시간(누적). 화분 종류와 관계없이 같다. 최고 레벨이면 null */
    fun getMinHours(currentLevel: Int): Long? = MIN_HOURS.getOrNull(currentLevel)

    /**
     * 홈 진행 바 0% 기준 시간(누적) — 직전 레벨의 레벨업 가능 최소 시간 (#679)
     * - Lv.0은 직전 레벨이 없으므로 0시간
     * - 최고 레벨(조건 없음)은 진행 바 구간이 없으므로 null
     */
    fun getProgressStartHours(currentLevel: Int): Long? {
        if (getMinHours(currentLevel) == null) return null
        return getMinHours(currentLevel - 1) ?: 0L
    }
}
