package com.a32b.plant.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** 태그 대분류 (#893): 표시 순서, id로 찾기 */
class TagCategoryTest {

    @Test
    fun `대분류 10개가 정한 순서로 있다`() {
        assertEquals(
            listOf("중등", "고등·입시", "대학·대학원", "취업준비", "공무원·고시", "자격증", "어학", "자기계발", "취미", "기타"),
            TagCategory.ALL.map { it.name }
        )
        assertEquals((0..9).toList(), TagCategory.ALL.map { it.no })
    }

    @Test
    fun `대분류 id는 서로 다르고 parentId는 비어 있다`() {
        assertEquals(10, TagCategory.ALL.map { it.id }.toSet().size)
        TagCategory.ALL.forEach { assertEquals("", it.parentId) }
    }

    @Test
    fun `대분류 id는 그 대분류다`() {
        TagCategory.ALL.forEach { assertEquals(it, TagCategory.of(it.id)) }
    }

    @Test
    fun `이전되지 않은 예전 태그와 빈 값과 모르는 id는 기타다`() {
        // 예전 태그는 데이터를 직접 대분류로 옮긴다. 옮기다 빠뜨린 화분·글은 기타로 묶인다
        assertEquals(TagCategory.OTHERS, TagCategory.of("high_math").name)
        assertEquals(TagCategory.OTHERS, TagCategory.of("").name)
        assertEquals(TagCategory.OTHERS, TagCategory.of("unknown_tag").name)
    }
}
