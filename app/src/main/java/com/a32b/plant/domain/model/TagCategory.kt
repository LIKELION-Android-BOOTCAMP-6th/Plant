package com.a32b.plant.domain.model

/**
 * 태그 대분류 10개 (#893). 화분·글의 태그와 공부 중 목록은 대분류로 묶는다.
 *
 * - 화분 만들기·글쓰기·글 필터의 태그 목록은 Firestore `Tags`를 읽지 않고 [ALL]을 쓴다
 *   `Tags`의 대분류 문서는 업데이트하지 않은 앱이 고를 수 있게 두는 것이다 (docs/DATA_MODEL.md "Tags")
 * - 대분류 태그의 [Tag.parentId]는 자기 이름이다. 예전 세부 태그의 parentId도 소속 분류 이름이라,
 *   글 필터는 `tag.parentId`로 새 글과 예전 글을 함께 찾는다 ([parentIdsOf])
 * - 예전 세부 태그(32개, 2026-12-18 개발 `Tags` 기준)는 더 생기지 않으므로 id → 대분류를 [LEGACY_PARENT_BY_TAG_ID]에 고정해 둔다.
 *   화분 문서에는 tag_id·tag_name만 있어서, 공부 화면이 오프라인에서도 `Tags`를 읽지 않고 대분류를 알 수 있게 하기 위함
 */
object TagCategory {

    const val MIDDLE = "중등"
    const val HIGH = "고등·입시"
    const val UNIV = "대학·대학원"
    const val JOB = "취업준비"
    const val CIVIL = "공무원·고시"
    const val CERTIFICATE = "자격증"
    const val LANGUAGE = "어학"
    const val SELF = "자기계발"
    const val HOBBY = "취미"
    const val OTHERS = "기타"

    /** 대분류 10개, 표시 순서대로. id·no는 운영 `Tags`의 대분류 문서와 같다 */
    val ALL: List<Tag> = listOf(
        "category_middle" to MIDDLE,
        "category_high" to HIGH,
        "category_univ" to UNIV,
        "category_job" to JOB,
        "category_civil" to CIVIL,
        "category_certificate" to CERTIFICATE,
        "category_language" to LANGUAGE,
        "category_self" to SELF,
        "category_hobby" to HOBBY,
        "category_others" to OTHERS,
    ).mapIndexed { index, (id, name) -> Tag(id = id, name = name, parentId = name, no = index) }

    /** 이름이 바뀐 예전 분류 (예전 parentId → 지금 대분류 이름). 그대로인 분류(중등·취업준비·자기계발)는 넣지 않는다 */
    private val RENAMED_PARENTS = mapOf(
        "고등" to HIGH,
        "대학교" to UNIV,
    )

    /** 예전 세부 태그 id → 예전 parentId (2026-12-18 개발 `Tags` 32개를 REST로 읽어 옮김) */
    private val LEGACY_PARENT_BY_TAG_ID: Map<String, String> =
        listOf("mid_korean", "mid_english", "mid_math", "mid_social", "mid_science", "mid_others")
            .associateWith { "중등" } +
        listOf("high_korean", "high_english", "high_math", "high_social", "high_science", "exam_prep", "sat_prep", "high_others")
            .associateWith { "고등" } +
        listOf("univ_humanities", "univ_engineering", "univ_arts_sports", "univ_natural_sciences", "univ_medicine", "univ_law_school", "univ_activities")
            .associateWith { "대학교" } +
        listOf("job_resume", "job_interview", "job_portfolio", "job_aptitude_test", "job_others")
            .associateWith { "취업준비" } +
        listOf("self_certification", "self_language_test", "self_reading", "self_exercise", "self_investment", "self_others")
            .associateWith { "자기계발" }

    private val byId: Map<String, Tag> = ALL.associateBy { it.id }
    private val byName: Map<String, Tag> = ALL.associateBy { it.name }
    private val others: Tag = byName.getValue(OTHERS)

    /**
     * 태그 id로 대분류를 찾는다. 찾지 못하면(빈 값, 모르는 id) "기타"
     * - 대분류 id → 그 대분류
     * - 예전 세부 태그 id → 예전 parentId를 지금 이름으로 바꿔서 (고등 → 고등·입시 등)
     */
    fun of(tagId: String): Tag {
        byId[tagId]?.let { return it }
        val legacyParent = LEGACY_PARENT_BY_TAG_ID[tagId] ?: return others
        return byName[RENAMED_PARENTS[legacyParent] ?: legacyParent] ?: others
    }

    /**
     * 글 필터에서 [category]에 걸리는 `tag.parentId` 값들: 지금 이름 + 그 분류로 바뀐 예전 이름
     * 예) 고등·입시 → [고등·입시, 고등]. 대분류 10개를 모두 골라도 12개라 whereIn 한도(30개) 안이다
     */
    fun parentIdsOf(category: Tag): List<String> =
        listOf(category.name) + RENAMED_PARENTS.filterValues { it == category.name }.keys
}
