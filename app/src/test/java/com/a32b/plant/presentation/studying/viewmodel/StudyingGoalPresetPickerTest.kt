package com.a32b.plant.presentation.studying.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 불러온 목표를 학습 목표 칸에 넣는 기준 (#895) */
class StudyingGoalPresetPickerTest {

    @Test
    fun `지금 칸만 바꾸고 나머지 칸은 그대로 둔다`() {
        assertEquals(listOf("가", "새 목표", "다"), listOf("가", "나", "다").withLoadedPreset(1, "새 목표"))
        assertEquals(listOf("새 목표"), listOf("").withLoadedPreset(0, "새 목표"))
    }

    @Test
    fun `다른 칸에 같은 목표가 있으면 넣지 않는다`() {
        assertNull(listOf("가", "").withLoadedPreset(1, "가"))
        assertNull(listOf(" 가\n", "").withLoadedPreset(1, "가"))
    }

    @Test
    fun `지금 칸에 이미 있는 목표를 다시 골라도 막지 않는다`() {
        assertEquals(listOf("가", "나"), listOf("가", "나 ").withLoadedPreset(1, "나"))
    }

    @Test
    fun `빈 목록이나 범위를 벗어난 칸 번호도 안전하게 넣는다`() {
        assertEquals(listOf("가"), emptyList<String>().withLoadedPreset(0, "가"))
        assertEquals(listOf("가", "나"), listOf("가", "").withLoadedPreset(5, "나"))
    }
}
