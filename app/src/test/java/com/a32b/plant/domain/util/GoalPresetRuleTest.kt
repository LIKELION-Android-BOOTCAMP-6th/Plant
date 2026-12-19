package com.a32b.plant.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** 자주 쓰는 목표 걸러 내기 (#895) */
class GoalPresetRuleTest {

    @Test
    fun `빈 칸과 공백만 있는 칸을 걸러 낸다`() {
        assertEquals(listOf("목표"), GoalPresetRule.normalizeAll(listOf("", "  ", "\n", "\u3000", "목표")))
    }

    @Test
    fun `공백을 지운 뒤 같아지는 목표는 하나만 남긴다`() {
        assertEquals(listOf("목표", "다른 목표"), GoalPresetRule.normalizeAll(listOf("목표", "목표 ", "다른 목표", "\n목표")))
    }

    @Test
    fun `가운데 공백과 줄바꿈, 순서는 그대로 둔다`() {
        val goals = listOf("나 중", "첫 줄\n둘째 줄", "가")
        assertEquals(goals, GoalPresetRule.normalizeAll(goals))
    }
}
