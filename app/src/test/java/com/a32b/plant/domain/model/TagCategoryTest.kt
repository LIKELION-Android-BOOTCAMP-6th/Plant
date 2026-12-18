package com.a32b.plant.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** 태그 대분류 (#893): 표시 순서, 예전 세부 태그 → 대분류, 글 필터 값 */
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
    fun `대분류의 parentId는 자기 이름이고 id는 서로 다르다`() {
        TagCategory.ALL.forEach { assertEquals(it.name, it.parentId) }
        assertEquals(10, TagCategory.ALL.map { it.id }.toSet().size)
    }

    @Test
    fun `대분류 id는 그 대분류다`() {
        TagCategory.ALL.forEach { assertEquals(it, TagCategory.of(it.id)) }
    }

    @Test
    fun `이름이 그대로인 분류의 세부 태그는 같은 이름의 대분류로 간다`() {
        assertEquals("중등", TagCategory.of("mid_korean").name)
        assertEquals("중등", TagCategory.of("mid_others").name)
        assertEquals("취업준비", TagCategory.of("job_aptitude_test").name)
        assertEquals("자기계발", TagCategory.of("self_reading").name)
    }

    @Test
    fun `이름이 바뀐 분류의 세부 태그는 바뀐 대분류로 간다`() {
        // 고등 → 고등·입시 (내신·수능 대비도 고등 소속), 대학교 → 대학·대학원
        assertEquals("고등·입시", TagCategory.of("high_math").name)
        assertEquals("고등·입시", TagCategory.of("exam_prep").name)
        assertEquals("고등·입시", TagCategory.of("sat_prep").name)
        assertEquals("대학·대학원", TagCategory.of("univ_law_school").name)
    }

    @Test
    fun `세부 태그는 이름이 아니라 원래 분류를 따른다`() {
        // 세부 "자격증"·"언어"는 자기계발 소속이었다 — 새 대분류 "자격증"·"어학"으로 옮기지 않는다
        assertEquals("자기계발", TagCategory.of("self_certification").name)
        assertEquals("자기계발", TagCategory.of("self_language_test").name)
        // 세부 "기타"는 분류마다 있다 — 대분류 "기타"가 아니라 각자 분류로
        assertEquals("고등·입시", TagCategory.of("high_others").name)
        assertEquals("자기계발", TagCategory.of("self_others").name)
    }

    @Test
    fun `예전 세부 태그 32개가 모두 기타가 아닌 대분류로 간다`() {
        // 2026-12-18 개발 Tags 32개 id
        val legacyIds = listOf(
            "mid_korean", "mid_english", "mid_math", "mid_social", "mid_science", "mid_others",
            "high_korean", "high_english", "high_math", "high_social", "high_science", "exam_prep", "sat_prep", "high_others",
            "univ_humanities", "univ_engineering", "univ_arts_sports", "univ_natural_sciences", "univ_medicine", "univ_law_school", "univ_activities",
            "job_resume", "job_interview", "job_portfolio", "job_aptitude_test", "job_others",
            "self_certification", "self_language_test", "self_reading", "self_exercise", "self_investment", "self_others",
        )
        assertEquals(32, legacyIds.size)
        legacyIds.forEach { id ->
            val category = TagCategory.of(id)
            assertEquals("$id → ${category.name}", true, category.name in setOf("중등", "고등·입시", "대학·대학원", "취업준비", "자기계발"))
        }
    }

    @Test
    fun `찾지 못하는 태그와 빈 값은 기타다`() {
        assertEquals("기타", TagCategory.of("unknown_tag").name)
        assertEquals("기타", TagCategory.of("").name)
    }

    @Test
    fun `글 필터 값은 지금 이름과 그 분류로 바뀐 예전 이름이다`() {
        fun parentIds(name: String) = TagCategory.parentIdsOf(TagCategory.ALL.first { it.name == name })
        assertEquals(listOf("고등·입시", "고등"), parentIds("고등·입시"))
        assertEquals(listOf("대학·대학원", "대학교"), parentIds("대학·대학원"))
        assertEquals(listOf("중등"), parentIds("중등"))
        assertEquals(listOf("공무원·고시"), parentIds("공무원·고시"))
    }

    @Test
    fun `대분류를 모두 골라도 글 필터 값은 whereIn 한도 30개 안이다`() {
        val all = TagCategory.ALL.flatMap { TagCategory.parentIdsOf(it) }
        assertEquals(12, all.size)
        assertEquals(12, all.toSet().size)
    }
}
