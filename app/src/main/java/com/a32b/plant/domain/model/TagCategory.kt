package com.a32b.plant.domain.model

/**
 * 태그 대분류 10개 (#893). 화분·글의 태그와 공부 중 목록은 대분류로 묶는다.
 *
 * - 화분 만들기·글쓰기·글 필터의 태그 목록은 Firestore `Tags`를 읽지 않고 [ALL]을 쓴다
 * - 예전 세부 태그(32개)를 가진 화분·글은 Firestore 콘솔에서 직접 대분류로 옮긴다 (대응은 docs/DATA_MODEL.md "Tags").
 *   그래서 앱은 예전 태그를 대분류로 바꾸는 대응표를 두지 않는다
 * - id·이름·no는 Firestore `Tags`의 대분류 문서와 같아야 한다 (문서에는 parentId를 넣지 않는다)
 */
object TagCategory {

    const val OTHERS = "기타"

    /**
     * 대분류 10개, 표시 순서대로. `Tags`의 대분류 문서와 id·name·no가 같다
     * parentId는 빈 값: 상위 분류가 없다. 업데이트하지 않은 앱의 태그 시트는 parentId로 묶어 제목을 붙이는데,
     * 모두 빈 값이면 한 묶음이 되어 no 순서대로 한 줄에 나온다 (이름을 넣으면 분류마다 제목·칩 한 줄씩, 순서도 섞임)
     */
    val ALL: List<Tag> = listOf(
        "category_middle" to "중등",
        "category_high" to "고등·입시",
        "category_univ" to "대학·대학원",
        "category_job" to "취업준비",
        "category_civil" to "공무원·고시",
        "category_certificate" to "자격증",
        "category_language" to "어학",
        "category_self" to "자기계발",
        "category_hobby" to "취미",
        "category_others" to OTHERS,
    ).mapIndexed { index, (id, name) -> Tag(id = id, name = name, parentId = "", no = index) }

    private val byId: Map<String, Tag> = ALL.associateBy { it.id }
    private val others: Tag = ALL.first { it.name == OTHERS }

    /**
     * 태그 id로 대분류를 찾는다. 찾지 못하면(빈 값, 이전되지 않은 예전 태그 등) "기타"
     * 예전 태그는 데이터를 직접 옮기므로, 남아 있다면 옮기다 빠뜨린 것이다
     */
    fun of(tagId: String): Tag = byId[tagId] ?: others
}
