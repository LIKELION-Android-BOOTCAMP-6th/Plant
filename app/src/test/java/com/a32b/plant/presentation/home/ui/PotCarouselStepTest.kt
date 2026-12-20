package com.a32b.plant.presentation.home.ui

import com.a32b.plant.domain.model.Pot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 홈 카드의 이전·다음 화분 계산과 밀기 방향 판단 (#956) */
class PotCarouselStepTest {

    private fun pots(count: Int) = List(count) { Pot.EMPTY.copy(id = "pot-$it") }

    private fun idAt(count: Int, center: Int, step: Int): String? = potAtStep(pots(count), center, step)?.id

    @Test
    fun 화분이_없으면_이전_다음도_없다() {
        assertNull(idAt(count = 0, center = -1, step = -1))
        assertNull(idAt(count = 0, center = 0, step = 1))
    }

    @Test
    fun 대표_화분이_목록에_없으면_이전_다음도_없다() {
        assertNull(idAt(count = 3, center = -1, step = -1))
        assertNull(idAt(count = 3, center = -1, step = 1))
    }

    @Test
    fun 화분이_1개면_이전_다음이_없다() {
        assertNull(idAt(count = 1, center = 0, step = -1))
        assertNull(idAt(count = 1, center = 0, step = 1))
    }

    @Test
    fun 화분이_2개면_한쪽에만_있다() {
        assertNull(idAt(count = 2, center = 0, step = -1))
        assertEquals("pot-1", idAt(count = 2, center = 0, step = 1))
        assertEquals("pot-0", idAt(count = 2, center = 1, step = -1))
        assertNull(idAt(count = 2, center = 1, step = 1))
    }

    @Test
    fun 화분이_3개_이상이면_끝에서_반대쪽_끝으로_이어진다() {
        assertEquals("pot-2", idAt(count = 3, center = 0, step = -1))
        assertEquals("pot-1", idAt(count = 3, center = 0, step = 1))
        assertEquals("pot-1", idAt(count = 3, center = 2, step = -1))
        assertEquals("pot-0", idAt(count = 3, center = 2, step = 1))
        assertEquals("pot-4", idAt(count = 6, center = 0, step = -2))
    }

    @Test
    fun 그림_칸_폭의_4분의_1부터_넘어간다() {
        assertEquals(0, swipeStep(dragX = -99f, areaWidth = 400, spacing = 200f))
        assertEquals(1, swipeStep(dragX = -100f, areaWidth = 400, spacing = 200f))
        assertEquals(0, swipeStep(dragX = 99f, areaWidth = 400, spacing = 200f))
        assertEquals(-1, swipeStep(dragX = 100f, areaWidth = 400, spacing = 200f))
    }

    @Test
    fun 화분_사이가_좁으면_그_거리의_85퍼센트부터_넘어간다() {
        assertEquals(0, swipeStep(dragX = -42f, areaWidth = 400, spacing = 50f))
        assertEquals(1, swipeStep(dragX = -43f, areaWidth = 400, spacing = 50f))
        assertEquals(0, swipeStep(dragX = 42f, areaWidth = 400, spacing = 50f))
        assertEquals(-1, swipeStep(dragX = 43f, areaWidth = 400, spacing = 50f))
    }

    @Test
    fun 폭이나_화분_사이_거리가_0이면_넘어가지_않는다() {
        assertEquals(0, swipeStep(dragX = -10f, areaWidth = 0, spacing = 50f))
        assertEquals(0, swipeStep(dragX = -10f, areaWidth = 400, spacing = 0f))
    }
}
