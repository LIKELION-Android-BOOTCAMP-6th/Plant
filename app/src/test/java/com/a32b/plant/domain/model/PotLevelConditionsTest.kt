package com.a32b.plant.domain.model

import com.a32b.plant.domain.type.ItemType
import com.a32b.plant.domain.type.PotType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 화분 종류별 레벨업 조건 표 (#1023) */
class PotLevelConditionsTest {

    /** 정성 / 햇빛 / 물 / 비료 / 영양제 순서 (이슈 #1023의 표와 같은 순서) */
    private fun row(heart: Int, sun: Int, water: Int, fertilizer: Int, nutrient: Int): Map<ItemType, Int> = mapOf(
        ItemType.HEART to heart,
        ItemType.SUN to sun,
        ItemType.WATER to water,
        ItemType.FERTILIZER to fertilizer,
        ItemType.NUTRIENT to nutrient
    ).filterValues { it > 0 }

    // 개수가 실수로 바뀌면 알 수 있게 PotLevelConditions를 읽지 않고 직접 적는다
    private val expected: Map<PotType, List<Map<ItemType, Int>>> = mapOf(
        PotType.DEFAULT to listOf(
            row(1, 0, 0, 0, 0),
            row(5, 3, 1, 0, 0),
            row(22, 15, 5, 0, 0),
            row(0, 13, 4, 3, 0),
            row(30, 17, 0, 10, 1),
            row(50, 30, 35, 10, 5)
        ),
        PotType.CACTUS1 to listOf(
            row(1, 0, 0, 0, 0),
            row(6, 5, 0, 0, 0),
            row(23, 22, 2, 0, 0),
            row(0, 18, 2, 3, 0),
            row(30, 26, 0, 8, 1),
            row(50, 50, 27, 10, 5)
        ),
        PotType.SUNFLOWER1 to listOf(
            row(1, 0, 0, 0, 0),
            row(3, 4, 1, 0, 0),
            row(14, 19, 5, 0, 0),
            row(0, 15, 5, 2, 0),
            row(16, 24, 0, 10, 1),
            row(38, 45, 35, 8, 5)
        ),
        PotType.BAMBOO1 to listOf(
            row(1, 0, 0, 0, 0),
            row(4, 1, 2, 0, 0),
            row(22, 10, 7, 0, 0),
            row(0, 8, 6, 3, 0),
            row(29, 12, 4, 9, 1),
            row(40, 20, 41, 10, 5)
        ),
        PotType.XMAS1 to listOf(
            row(1, 0, 0, 0, 0),
            row(7, 2, 1, 0, 0),
            row(30, 11, 5, 0, 0),
            row(9, 13, 4, 2, 0),
            row(48, 17, 0, 8, 1),
            row(70, 29, 35, 8, 5)
        )
    )

    @Test
    fun `모든 종류의 레벨별 재료 개수가 정한 표와 같다`() {
        assertEquals(PotType.entries.toSet(), expected.keys)
        expected.forEach { (type, rows) ->
            assertEquals(PotLevelConditions.MAX_LEVEL, rows.size)
            rows.forEachIndexed { level, items ->
                assertEquals("$type Lv$level", items, PotLevelConditions.getCondition(type, level)!!.requiredItems)
            }
        }
    }

    @Test
    fun `재료를 골드로 환산한 합계와 학습 시간은 모든 종류가 같다`() {
        val expectedGold = listOf(50, 800, 3_850, 3_650, 8_650, 23_500)
        val expectedHours = listOf(1L, 5L, 15L, 30L, 70L, 150L)
        PotType.entries.forEach { type ->
            expectedGold.indices.forEach { level ->
                val condition = PotLevelConditions.getCondition(type, level)!!
                val gold = condition.requiredItems.entries.sumOf { (item, count) -> item.price * count }
                assertEquals("$type Lv$level 골드", expectedGold[level], gold)
                assertEquals("$type Lv$level 시간", expectedHours[level], condition.minHoursForLevelUp)
                assertEquals("Lv$level 공통 시간", expectedHours[level], PotLevelConditions.getMinHours(level))
            }
        }
    }

    @Test
    fun `최고 레벨과 범위를 벗어난 레벨은 조건이 없다`() {
        assertEquals(6, PotLevelConditions.MAX_LEVEL)
        listOf(-1, PotLevelConditions.MAX_LEVEL, PotLevelConditions.MAX_LEVEL + 1).forEach { level ->
            PotType.entries.forEach { assertNull(PotLevelConditions.getCondition(it, level)) }
            assertNull(PotLevelConditions.getMinHours(level))
        }
    }
}
