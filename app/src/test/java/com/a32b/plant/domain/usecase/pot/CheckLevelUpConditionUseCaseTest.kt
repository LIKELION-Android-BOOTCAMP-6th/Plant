package com.a32b.plant.domain.usecase.pot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 누적 학습 시간으로 레벨업할 수 있는지 판정 (#619). 아이템 조건은 LevelUpPotUseCaseTest에서 확인한다 */
class CheckLevelUpConditionUseCaseTest {

    private val useCase = CheckLevelUpConditionUseCase()

    private val hour = 60 * 60 * 1000L

    // 기준 시간이 실수로 바뀌면 알 수 있게 PotLevelConditions를 읽지 않고 직접 적는다
    private val requiredHours = mapOf(0 to 1L, 1 to 5L, 2 to 15L, 3 to 30L, 4 to 70L, 5 to 150L)

    @Test
    fun `기준 시간과 딱 같거나 넘으면 레벨업할 수 있다`() {
        for ((level, hours) in requiredHours) {
            assertTrue("Lv.$level 기준 시간", useCase(level, hours * hour))
            assertTrue("Lv.$level 기준 시간 + 1ms", useCase(level, hours * hour + 1))
        }
    }

    @Test
    fun `기준 시간에 1초나 1ms라도 모자라면 레벨업할 수 없다`() {
        for ((level, hours) in requiredHours) {
            assertFalse("Lv.$level 1초 모자람", useCase(level, hours * hour - 1000))
            assertFalse("Lv.$level 1ms 모자람", useCase(level, hours * hour - 1))
        }
    }

    @Test
    fun `학습 시간이 0이면 모든 레벨에서 레벨업할 수 없다`() {
        assertEquals(emptyList<Int>(), (0..6).filter { useCase(it, 0L) })
    }

    @Test
    fun `최고 레벨과 조건이 없는 레벨은 시간이 아무리 많아도 레벨업할 수 없다`() {
        for (level in listOf(6, 7, -1)) {
            assertFalse("Lv.$level", useCase(level, Long.MAX_VALUE))
        }
    }
}
